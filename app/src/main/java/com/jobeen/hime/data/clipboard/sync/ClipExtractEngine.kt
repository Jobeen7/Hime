// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import androidx.core.content.edit
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray
import timber.log.Timber

/**
 * F13 剪贴板提取引擎（纯函数＋偏好）：
 *
 * - 地址解析：中文地址（省／自治区／直辖市＋市／区／县＋路／街／号等）
 *   与英文门牌地址各一式，取文本中最长的一处；
 * - 自定义正则：用户自填匿名规则（每行一条正则，最多 20 条，单条
 *   正则超 256 字或编译失败时该条静默跳过，不影响其余规则与内置
 *   提取）；规则没有名字字段——匿名行天然无重名问题，旧版带名
 *   规则读入时丢弃名字段（只留正则）；
 * - 链接与邮箱各一式内置提取。
 *
 * 正则防护（保存时样本试跑＋运行时兜底）：新规则保存／导入时
 * [probePattern] 在样本文本上实跑一次并计时，超 [MAX_PROBE_MILLIS]
 * 判为过慢而拒绝；长按提取时每条规则另有
 * [MAX_EXTRACT_MILLIS_PER_RULE] 单条时限与单条命中上限，输入截断
 * 到 [MAX_SCAN_LENGTH]，调用方（面板长按）再以
 * [MAX_EXTRACT_TOTAL_MILLIS] 做整批超时兜底。
 *
 * 引擎只读内存文本、不联网、不写库；规则只存本机偏好。
 */
data class ClipExtractRule(
    val pattern: String,
) {
    /** 编译失败返回 null（调用方跳过该条）。 */
    fun compiled(): Regex? = runCatching { Regex(pattern) }.getOrNull()
}

data class ClipExtractMatch(
    val kind: String,
    val text: String,
    val start: Int,
)

/** 保存时样本试跑的结果（调用方按结果决定放行或拒绝并给出原因）。 */
sealed interface PatternProbe {
    data class Ok(val elapsedMillis: Long, val matchCount: Int) : PatternProbe
    data object TooLong : PatternProbe
    data class Invalid(val reason: String) : PatternProbe
    data class TooSlow(val elapsedMillis: Long) : PatternProbe
}

object ClipExtractEngine {

    const val MAX_RULES = 20

    /** 单条正则上限 256 字（与镜像规则同一口径：超长正则先拦住）。 */
    const val MAX_PATTERN_CHARS = 256

    /** 单次提取扫描的输入上限（超长剪贴文本先截断再跑正则）。 */
    const val MAX_SCAN_LENGTH = 20_000

    /** 每条规则单次提取的命中上限（防 `.*` 类规则刷出海量命中）。 */
    const val MAX_MATCHES_PER_RULE = 100

    /** 长按提取时每条规则的单条时限（毫秒；超时即停该条，不影响其余条）。 */
    const val MAX_EXTRACT_MILLIS_PER_RULE = 100L

    /** 长按提取整批超时兜底（毫秒；调用方用 withTimeoutOrNull 包住整批提取）。 */
    const val MAX_EXTRACT_TOTAL_MILLIS = 500L

    /** 保存时样本试跑的单条时限（毫秒；超时判为过慢而拒绝保存）。 */
    const val MAX_PROBE_MILLIS = 250L

    const val KIND_ADDRESS = "address"
    const val KIND_LINK = "link"
    const val KIND_EMAIL = "email"

    /** 自定义匿名规则的命中种类（规则无名，种类不再取规则名）。 */
    const val KIND_CUSTOM = "custom"

    /**
     * 样本试跑用的固定样本文本：含订单号／链接／邮箱／中文地址与一串
     * 重复字符——既能验证规则是否命中，也能让 `(a+)+$` 类嵌套量词
     * 在试跑里就暴露回溯爆炸，而不是等用户长按时才卡住。
     *
     * 重复串须够长：实测本机 JVM 上 `(a+)+$` 对 30 个 a 只要 1ms
     * （单字符嵌套量词的回溯随串长超线性增长，30 个 a 根本测不出来），
     * 8000 个 a 约 0.8–1.2 秒，远超 [MAX_PROBE_MILLIS] 才判得住；
     * 正常规则在该样本上仍是毫秒级（见测试），不误伤。
     */
    val SAMPLE_TEXT =
        "订单号：AB123456，快递 SF1234567890123 已发出；" +
            "官网 https://example.com/a?x=1 联系 a@b.com；" +
            "请寄到北京市朝阳区望京街道阜通东大街 6 号；" +
            "a".repeat(8000) + "!"

    /**
     * 样本试跑：在 [SAMPLE_TEXT]（或调用方给的样本）上把 [pattern]
     * 实跑一次并计时。超长／不可编译／超时都返回对应的拒绝结果，
     * 只有 [PatternProbe.Ok] 才能保存。试跑本身跑在守护线程上并以
     * [MAX_PROBE_MILLIS] 硬性等待——单次 `find()` 内的回溯爆炸
     * 无法被循环内计时拦住，超时即判 [PatternProbe.TooSlow]，
     * 守护线程由线程池回收，不阻塞调用线程。
     */
    fun probePattern(pattern: String, sampleText: String = SAMPLE_TEXT): PatternProbe {
        if (pattern.length > MAX_PATTERN_CHARS) return PatternProbe.TooLong
        val attempted = runCatching { Regex(pattern) }
        val regex = attempted.getOrNull()
            ?: return PatternProbe.Invalid(
                attempted.exceptionOrNull()?.message
                    ?: attempted.exceptionOrNull()?.javaClass?.simpleName.orEmpty(),
            )
        val haystack = sampleText.take(MAX_SCAN_LENGTH)
        val started = System.nanoTime()
        val future = probeExecutor.submit<Int> {
            var count = 0
            for (match in regex.findAll(haystack)) {
                if (match.value.isNotEmpty()) count++
                if (count >= MAX_MATCHES_PER_RULE) break
            }
            count
        }
        return try {
            val count = future.get(MAX_PROBE_MILLIS, TimeUnit.MILLISECONDS)
            val elapsed = (System.nanoTime() - started) / 1_000_000L
            PatternProbe.Ok(elapsed, count)
        } catch (e: TimeoutException) {
            future.cancel(true)
            PatternProbe.TooSlow((System.nanoTime() - started) / 1_000_000L)
        } catch (e: Exception) {
            future.cancel(true)
            PatternProbe.Invalid(e.message ?: e.javaClass.simpleName)
        }
    }

    // 试跑专用守护线程池（调用方超时后线程可被丢弃，不占主线程与
    // Default 池；CachedThreadPool 空闲线程 60 秒后回收）。
    private val probeExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "clip-probe").apply { isDaemon = true }
    }

    // 中文地址：省/自治区/直辖市起，市/区/县/镇/乡/村/路/街/巷/号/栋/单元/室收尾。
    private val chineseAddressPattern = Regex(
        """(?:[\u4e00-\u9fa5]{2,}(?:省|自治区|直辖市|特别行政区))?""" +
            """(?:[\u4e00-\u9fa5]{1,}(?:市|自治州|地区|盟))?""" +
            """(?:[\u4e00-\u9fa5]{1,}(?:区|县|自治县|旗|市))?""" +
            """(?:[\u4e00-\u9fa5]{1,}(?:镇|乡|街道|村|社区))?""" +
            """[\u4e00-\u9fa5A-Za-z0-9]{1,}(?:路|街|巷|胡同|大道|弄|道|号|栋|幢|单元|室|层|座|号楼)""" +
            """(?:[\u4e00-\u9fa5A-Za-z0-9\-# ]{0,12})?""",
    )
    private val englishAddressPattern = Regex(
        """\b\d{1,6}\s+(?:[A-Za-z]+\s+){0,4}""" +
            """(?:Street|St|Avenue|Ave|Road|Rd|Boulevard|Blvd|Lane|Ln|Drive|Dr|Court|Ct)\b""" +
            """(?:\s*,?\s*[A-Za-z ]+){0,2}""",
    )
    private val linkPattern = Regex("""https?://[^\s'"<>]+""")
    private val emailPattern = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")

    /** 内置提取（地址取最长一处，链接／邮箱各取全部去重后结果）。 */
    fun extractBuiltin(text: String): List<ClipExtractMatch> {
        if (text.isBlank()) return emptyList()
        // 与 extractWithRules/previewMatches 同口径截断扫描长度，
        // 公开 API 本身有界，不靠入库上限兜底。
        val haystack = text.take(MAX_SCAN_LENGTH)
        val out = mutableListOf<ClipExtractMatch>()
        val address = (chineseAddressPattern.findAll(haystack) + englishAddressPattern.findAll(haystack))
            .maxByOrNull { it.value.length }
        if (address != null) {
            out += ClipExtractMatch(KIND_ADDRESS, address.value, address.range.first)
        }
        linkPattern.findAll(haystack).map { it.value }.distinct().forEach { link ->
            val at = haystack.indexOf(link)
            out += ClipExtractMatch(KIND_LINK, link, at)
        }
        emailPattern.findAll(haystack).map { it.value }.distinct().forEach { mail ->
            val at = haystack.indexOf(mail)
            out += ClipExtractMatch(KIND_EMAIL, mail, at)
        }
        return out.sortedBy { it.start }
    }

    /**
     * 自定义规则提取：每条规则取全部去重后的匹配；非法正则整条跳过。
     * 每条规则有单条时限与命中上限（超时即停该条，不影响其余条）；
     * 超时只在两次命中之间检查——单次 `find()` 内的回溯爆炸由
     * 调用方的整批超时兜底（面板长按）与保存时试跑（[probePattern]）拦。
     */
    fun extractWithRules(
        text: String,
        rules: List<ClipExtractRule>,
        perRuleTimeoutMillis: Long = MAX_EXTRACT_MILLIS_PER_RULE,
    ): List<ClipExtractMatch> {
        if (text.isBlank() || rules.isEmpty()) return emptyList()
        val haystack = text.take(MAX_SCAN_LENGTH)
        val out = mutableListOf<ClipExtractMatch>()
        for (rule in rules.take(MAX_RULES)) {
            if (rule.pattern.isBlank()) continue
            if (rule.pattern.length > MAX_PATTERN_CHARS) continue
            val regex = rule.compiled() ?: continue
            val started = System.nanoTime()
            val hits = ArrayList<ClipExtractMatch>()
            val seen = HashSet<String>()
            for (match in regex.findAll(haystack)) {
                if (match.value.isEmpty()) continue
                if (seen.add(match.value)) {
                    hits += ClipExtractMatch(KIND_CUSTOM, match.value, match.range.first)
                }
                if (hits.size >= MAX_MATCHES_PER_RULE) break
                if ((System.nanoTime() - started) / 1_000_000L > perRuleTimeoutMillis) break
            }
            out += hits
        }
        return out.sortedBy { it.start }
    }

    /** 内置＋自定义的全部提取（按位置排序、文本去重）。 */
    fun extractAll(text: String, rules: List<ClipExtractRule>): List<ClipExtractMatch> {
        val seen = HashSet<String>()
        return (extractBuiltin(text) + extractWithRules(text, rules))
            .sortedBy { it.start }
            .filter { seen.add(it.text) }
    }

    /**
     * 对话框试提取预览：对 [text] 跑 [pattern]，最多取 [maxMatches] 条。
     * 正则不可用（空／超长／不可编译）返回 null（调用方显示“无匹配”）；
     * 超时返回已跑出的部分命中，不抛异常、不阻塞调用线程过久。
     * 调用方应在后台线程调（对话框用 LaunchedEffect + Default 线程）。
     */
    fun previewMatches(
        pattern: String,
        text: String,
        maxMatches: Int = 3,
        timeoutMillis: Long = MAX_EXTRACT_MILLIS_PER_RULE,
    ): List<String>? {
        if (pattern.isBlank() || pattern.length > MAX_PATTERN_CHARS) return null
        val regex = runCatching { Regex(pattern) }.getOrNull() ?: return null
        val haystack = text.take(MAX_SCAN_LENGTH)
        val started = System.nanoTime()
        val out = ArrayList<String>()
        for (match in regex.findAll(haystack)) {
            if (match.value.isNotEmpty() && match.value !in out) out += match.value
            if (out.size >= maxMatches) break
            if ((System.nanoTime() - started) / 1_000_000L > timeoutMillis) break
        }
        return out
    }
}

/** G02：自定义提取规则 JSON 文件往返（纯函数，供管理页导入/导出与偏好读写共用）。 */
object ClipExtractRulesJson {
    /** 编码：只取前 [ClipExtractEngine.MAX_RULES] 条，跳过正则为空的条；只写 pattern。 */
    fun encode(rules: List<ClipExtractRule>): String {
        val arr = buildJsonArray {
            for (rule in rules.take(ClipExtractEngine.MAX_RULES)) {
                if (rule.pattern.isBlank()) continue
                addJsonObject {
                    put("pattern", JsonPrimitive(rule.pattern))
                }
            }
        }
        return Json.encodeToString(arr)
    }

    /**
     * 解码：顶层非数组或 JSON 损坏返回 null；单条正则为空时跳过
     * 该条（不影响其余条）；最多取 [ClipExtractEngine.MAX_RULES] 条。
     * 旧版带 `name` 的条目只读 `pattern`、丢弃名字段（匿名化迁移，
     * 不改文件、不丢规则）；正则是否可编译不在此判（调用方按需过滤，
     * 与旧 loadRules 口径一致）。
     *
     * 用 kotlinx-serialization 而不用 org.json：后者在纯 JVM 单测里
     * 是未 mock 的桩（JSONObject.put 直接抛异常），前者可测；写盘
     * 格式是 `[{"pattern": ...}]`，读旧版 `[{"name": ..., "pattern": ...}]`
     * 互通。
     */
    fun decode(text: String): List<ClipExtractRule>? {
        return runCatching {
            val arr = Json.parseToJsonElement(text).jsonArray
            buildList {
                for (el in arr.take(ClipExtractEngine.MAX_RULES)) {
                    val obj = el as? JsonObject ?: continue
                    val pattern = (obj["pattern"] as? JsonPrimitive)?.content.orEmpty()
                    if (pattern.isEmpty()) continue
                    add(ClipExtractRule(pattern))
                }
            }
        }.getOrNull()
    }
}

/** 自定义提取规则的本机偏好（JSON 数组 `[{"pattern"}]`，只存本机）。 */
object ClipExtractPrefs {
    private const val PREFS_NAME = "clipboard_extract"
    private const val KEY_RULES = "custom_rules"

    fun loadRules(context: Context): List<ClipExtractRule> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RULES, null) ?: return emptyList()
        // 损坏 JSON 回落空规则但记日志，不静默吞掉用户规则丢失。
        return ClipExtractRulesJson.decode(raw) ?: run {
            Timber.w("clip extract rules corrupt, falling back to empty")
            emptyList()
        }
    }

    fun saveRules(context: Context, rules: List<ClipExtractRule>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_RULES, ClipExtractRulesJson.encode(rules))
        }
    }
}
