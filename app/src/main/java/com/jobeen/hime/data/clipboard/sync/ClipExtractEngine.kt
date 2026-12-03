// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.jsonArray

/**
 * F13 剪贴板提取引擎（纯函数＋偏好）：
 *
 * - 地址解析：中文地址（省／自治区／直辖市＋市／区／县＋路／街／号等）
 *   与英文门牌地址各一式，取文本中最长的一处；
 * - 自定义正则：用户自填“名＝正则”规则（最多 20 条，单条正则超
 *   2000 字或编译失败时该条静默跳过，不影响其余规则与内置提取）；
 * - 链接与邮箱各一式内置提取。
 *
 * 引擎只读内存文本、不联网、不写库；规则只存本机偏好。
 */
data class ClipExtractRule(
    val name: String,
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

object ClipExtractEngine {

    const val MAX_RULES = 20
    const val MAX_PATTERN_CHARS = 2000

    const val KIND_ADDRESS = "address"
    const val KIND_LINK = "link"
    const val KIND_EMAIL = "email"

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
        val out = mutableListOf<ClipExtractMatch>()
        val address = (chineseAddressPattern.findAll(text) + englishAddressPattern.findAll(text))
            .maxByOrNull { it.value.length }
        if (address != null) {
            out += ClipExtractMatch(KIND_ADDRESS, address.value, address.range.first)
        }
        linkPattern.findAll(text).map { it.value }.distinct().forEach { link ->
            val at = text.indexOf(link)
            out += ClipExtractMatch(KIND_LINK, link, at)
        }
        emailPattern.findAll(text).map { it.value }.distinct().forEach { mail ->
            val at = text.indexOf(mail)
            out += ClipExtractMatch(KIND_EMAIL, mail, at)
        }
        return out.sortedBy { it.start }
    }

    /** 自定义规则提取：每条规则取全部去重后的匹配；非法正则整条跳过。 */
    fun extractWithRules(text: String, rules: List<ClipExtractRule>): List<ClipExtractMatch> {
        if (text.isBlank() || rules.isEmpty()) return emptyList()
        val out = mutableListOf<ClipExtractMatch>()
        for (rule in rules.take(MAX_RULES)) {
            if (rule.name.isBlank() || rule.pattern.isBlank()) continue
            if (rule.pattern.length > MAX_PATTERN_CHARS) continue
            val regex = rule.compiled() ?: continue
            regex.findAll(text).map { it.value }.filter { it.isNotEmpty() }.distinct()
                .forEach { hit ->
                    out += ClipExtractMatch(rule.name, hit, text.indexOf(hit))
                }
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
}

/** G02：自定义提取规则 JSON 文件往返（纯函数，供管理页导入/导出与偏好读写共用）。 */
object ClipExtractRulesJson {
    /** 编码：只取前 [ClipExtractEngine.MAX_RULES] 条，跳过名/正则为空的条。 */
    fun encode(rules: List<ClipExtractRule>): String {
        val arr = buildJsonArray {
            for (rule in rules.take(ClipExtractEngine.MAX_RULES)) {
                if (rule.name.isBlank() || rule.pattern.isBlank()) continue
                addJsonObject {
                    put("name", JsonPrimitive(rule.name))
                    put("pattern", JsonPrimitive(rule.pattern))
                }
            }
        }
        return Json.encodeToString(arr)
    }

    /**
     * 解码：顶层非数组或 JSON 损坏返回 null；单条名/正则为空时跳过
     * 该条（不影响其余条）；最多取 [ClipExtractEngine.MAX_RULES] 条。
     * 正则是否可编译不在此判（调用方按需过滤，与旧 loadRules 口径一致）。
     *
     * 用 kotlinx-serialization 而不用 org.json：后者在纯 JVM 单测里
     * 是未 mock 的桩（JSONObject.put 直接抛异常），前者可测；写盘
     * 格式仍是 `[{"name": ..., "pattern": ...}]`，与旧版存储互通。
     */
    fun decode(text: String): List<ClipExtractRule>? {
        return runCatching {
            val arr = Json.parseToJsonElement(text).jsonArray
            buildList {
                for (el in arr.take(ClipExtractEngine.MAX_RULES)) {
                    val obj = el as? JsonObject ?: continue
                    val name = (obj["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
                    val pattern = (obj["pattern"] as? JsonPrimitive)?.content.orEmpty()
                    if (name.isEmpty() || pattern.isEmpty()) continue
                    add(ClipExtractRule(name, pattern))
                }
            }
        }.getOrNull()
    }
}

/** 自定义提取规则的本机偏好（JSON 数组 `[{name, pattern}]`，只存本机）。 */
object ClipExtractPrefs {
    private const val PREFS_NAME = "clipboard_extract"
    private const val KEY_RULES = "custom_rules"

    fun loadRules(context: Context): List<ClipExtractRule> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_RULES, null) ?: return emptyList()
        return ClipExtractRulesJson.decode(raw) ?: emptyList()
    }

    fun saveRules(context: Context, rules: List<ClipExtractRule>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_RULES, ClipExtractRulesJson.encode(rules))
        }
    }
}
