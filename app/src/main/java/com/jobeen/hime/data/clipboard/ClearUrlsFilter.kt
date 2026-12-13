// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * F13b 剪贴板链接清洗（纯规则过滤器）：
 *
 * 规则格式与 ClearUrls 数据集一致：`{providers: {<名>:
 * {urlPattern, rules, referralMarketing, rawRules, exceptions,
 * redirections}}}`，其中 rules 是“参数名命中即删”的正则，
 * rawRules 是直接作用于整串的替换正则，redirections 是
 * “取第 1 捕获组作跳转目标”的正则，exceptions 是跳过该提供商的匹配。
 * referralMarketing（ref/referrer/tag/form 等推荐归因参数）不洗：
 * 这类参数站内也作正经用途（回跳、版本引用、归因），删掉会打开
 * 错的页面；只洗 rules 里的追踪参数。另有一张功能参数守卫表
 * （见 [FUNCTIONAL_PARAMS]）：身份/类型/活动/搜索/令牌等参数
 * 即使被某家 rules 命中也保留。
 *
 * 规则来源优先级：用户已更新文件（`files/clearurls/rules.json`）
 * ＞ 随应用内置资产（`assets/clearurls/data.min.json`，206 家提供商，
 * 来源与校验见同目录 NOTICE.md / source.json）＞ 内置精简默认规则。
 * 规则可更新：设置页从文件导入新规则 JSON（解析出 ≥1 家提供商才
 * 落盘），也可一键恢复内置规则。
 *
 * 清洗只在文本本身就是一条链接（以 http(s):// 开头且 ≤64 KiB）时
 * 进行；跳转展开最多 8 跳，出现循环或超预算时原样返回原文，永不
 * 输出半成品改写。清洗发生在剪贴板入库前（见 ClipboardManager），
 * 已入库内容不动。只处理内存中的单条文本，不联网、不记日志。
 *
 * 本文件只用 kotlinx.serialization 做 JSON 解析（JVM 单测可跑，
 * 不碰 android.net.Uri / org.json）；百分号解码手写，只解 %XX、
 * 不动 '+'（URLDecoder 会把 '+' 解成空格，跳转目标里的加号会被改坏）。
 */
object ClearUrlsFilter {

    private const val PREFS_NAME = "clipboard_settings"
    private const val KEY_ENABLED = "clipboard.clear_urls"
    private const val MAX_URL_CHARS = 64 * 1024
    private const val MAX_REDIRECTS = 8
    // 导入规则上限：内置资产 206 家，封顶留足余量；超限规则不落盘、
    // 不编译，避免导入文件在每次复制链接时跑无界正则表。
    private const val MAX_RULES_CHARS = 8 * 1024 * 1024
    private const val MAX_PROVIDERS = 1024
    private const val MAX_RULES_PER_LIST = 1024
    private const val MAX_PATTERN_CHARS = 2048
    private const val MAX_CLEAN_MILLIS = 50L
    private const val ASSET_PATH = "clearurls/data.min.json"
    private const val UPDATED_DIR = "clearurls"
    private const val UPDATED_FILE = "rules.json"

    /** 规则来源：用户已更新文件 / 随应用内置资产 / 内置精简默认规则。 */
    enum class RuleSource { UPDATED_FILE, BUNDLED_ASSET, BUILTIN }

    /** 当前规则集摘要（设置页展示用）。 */
    data class RuleInfo(
        val source: RuleSource,
        val providerCount: Int,
        /** 用户更新文件的最后修改时刻（毫秒），非用户文件时为 null。 */
        val updatedAtMillis: Long?,
    )

    /** 单条清洗结果：原文与清洗后对照（设置页“清洗前后”查看用）。 */
    data class CleanResult(
        val original: String,
        val cleaned: String,
        val changed: Boolean,
        /** 本次删掉的查询/片段参数名（按出现顺序）。 */
        val removedParams: List<String>,
        /** 是否经过跳转展开。 */
        val unwrapped: Boolean,
    )

    data class Provider(
        val urlPattern: Regex,
        val rules: List<Regex> = emptyList(),
        val rawRules: List<Regex> = emptyList(),
        val exceptions: List<Regex> = emptyList(),
        val redirections: List<Regex> = emptyList(),
    )

    /**
     * 功能参数守卫表（小写精确名）：这些参数承载内容身份、页面
     * 类型、活动/店铺、搜索条件、回跳或访问令牌，删掉就打开
     * 错的页面或让链接失效。数据集里确有 rules 命中其中多项
     * （如搜索 type、活动 activity_id、作者 mid、邮件令牌
     * email_token），命中也保留；追踪参数（utm_、fbclid、spm、
     * share_*、si 等）不在表内，照常洗。来源类参数（from/
     * source/s/t 等站内分享归因）不入表，仍按各家 rules 洗。
     */
    private val FUNCTIONAL_PARAMS = setOf(
        // 通用：身份/分页/搜索/排序/视图/语言/回跳/令牌
        "id", "type", "page", "p", "q", "query", "keyword", "keywords",
        "search", "v", "list", "index", "code", "token", "state",
        "next", "redirect", "redirect_uri", "return_url", "callback",
        "lang", "language", "locale", "sort", "order", "tab", "view",
        "mode", "category", "format", "filter", "offset", "limit",
        "version", "name", "title",
        // 内容/店铺/活动身份
        "activity_id", "item_id", "sku_id", "skuid", "mid", "up_id",
        "user_number_id", "weibo_id", "pageid", "room_id", "video_id",
        "note_id", "shop_id", "seller_id", "product_id", "goods_id",
        "order_id", "smid", "colid", "coliid", "short_name",
        // 场景/应用/价格/站点限定/编码/会话/校验
        "scene", "app", "price", "site", "ie", "hash", "session_id",
        "email_token", "xsec_token", "xsec_source", "is_story_h5",
        "broadcast_type", "verifyuuid", "verifytype", "verifybiz",
    )

    // ── 规则解析（纯函数） ──

    private val json = JsonUtil.lenient

    /**
     * 从 ClearUrls 数据集 JSON 解析提供商表；文档损坏、顶层无 providers、
     * 或全部提供商都解析失败时返回空表（调用方据此回落下一级规则源）。
     * 单个提供商的 urlPattern 非法、或某条规则正则非法时只跳过该项，
     * 不让一条坏规则拖垮整表。
     */
    fun parseProviders(rawRules: String): List<Provider> {
        if (rawRules.length > MAX_RULES_CHARS) return emptyList()
        val providers = runCatching {
            json.parseToJsonElement(rawRules).jsonObject["providers"]?.jsonObject
        }.getOrNull() ?: return emptyList()
        val out = ArrayList<Provider>(minOf(providers.size, MAX_PROVIDERS))
        for ((_, value) in providers) {
            if (out.size >= MAX_PROVIDERS) break
            val obj = value as? JsonObject ?: continue
            val pattern = obj.stringOrNull("urlPattern")
                ?.takeIf { it.isNotEmpty() && it.length <= MAX_PATTERN_CHARS } ?: continue
            val urlPattern = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()
                ?: continue
            out += Provider(
                urlPattern = urlPattern,
                // referralMarketing 不并入：推荐归因参数保留（见类头）。
                rules = obj.regexList("rules"),
                rawRules = obj.regexList("rawRules"),
                exceptions = obj.regexList("exceptions"),
                redirections = obj.regexList("redirections"),
            )
        }
        return out
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.regexList(key: String): List<Regex> {
        val array = (get(key) as? JsonArray) ?: return emptyList()
        return buildList(minOf(array.size, MAX_RULES_PER_LIST)) {
            for (item in array) {
                if (size >= MAX_RULES_PER_LIST) break
                val raw = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?.takeIf { it.isNotEmpty() && it.length <= MAX_PATTERN_CHARS } ?: continue
                runCatching { Regex(raw, RegexOption.IGNORE_CASE) }.getOrNull()?.let { add(it) }
            }
        }
    }

    /**
     * 内置精简默认规则（仅当内置资产缺失或损坏时用）：通用追踪参数
     * ＋ 常见跳转包装展开。刻意保守：只列各家一致的广告/追踪参数，
     * 不碰 `ref` 这类站内也作正经用途的参数名。
     */
    fun defaultProviders(): List<Provider> {
        val tracking = listOf(
            "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
            "utm_id", "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
            "fbclid", "fb_action_ids", "fb_action_types", "fb_source",
            "gclid", "gclsrc", "dclid", "wbraid", "gbraid",
            "msclkid", "mc_cid", "mc_eid",
            "igshid", "twclid", "yclid", "vero_id", "vero_conv",
            "_ga", "_gl", "_gac",
        ).map { Regex("^" + Regex.escape(it) + "$", RegexOption.IGNORE_CASE) }
        val anyUrl = Regex("^https?://", RegexOption.IGNORE_CASE)
        return listOf(
            Provider(urlPattern = anyUrl, rules = tracking),
            Provider(
                urlPattern = Regex(
                    "^https?://(www\\.)?google\\.[a-z.]+/url\\?",
                    RegexOption.IGNORE_CASE,
                ),
                redirections = listOf(
                    Regex("[?&]url=([^&]+)", RegexOption.IGNORE_CASE),
                    Regex("[?&]q=([^&]+)", RegexOption.IGNORE_CASE),
                ),
            ),
            Provider(
                urlPattern = Regex(
                    "^https?://(www\\.)?youtube\\.com/redirect\\?",
                    RegexOption.IGNORE_CASE,
                ),
                redirections = listOf(Regex("[?&]q=([^&]+)", RegexOption.IGNORE_CASE)),
            ),
            Provider(
                urlPattern = Regex(
                    "^https?://(www\\.)?bing\\.com/ck/a\\?",
                    RegexOption.IGNORE_CASE,
                ),
                redirections = listOf(Regex("[?&]u=([^&]+)", RegexOption.IGNORE_CASE)),
            ),
        )
    }

    fun defaultEngine(): Engine = Engine(defaultProviders(), RuleSource.BUILTIN)

    // ── 引擎（纯函数，JVM 单测可跑） ──

    class Engine(val providers: List<Provider>, val source: RuleSource) {

        fun clean(text: String): String = cleanDetailed(text).cleaned

        fun cleanDetailed(text: String): CleanResult {
            val empty = CleanResult(text, text, false, emptyList(), false)
            if (text.length > MAX_URL_CHARS) return empty
            if (!text.startsWith("http://", ignoreCase = true) &&
                !text.startsWith("https://", ignoreCase = true)
            ) {
                return empty
            }
            val seen = hashSetOf(text)
            var result = text
            var removed = emptyList<String>()
            var unwrapped = false
            repeat(MAX_REDIRECTS) {
                val next = cleanOnce(result)
                if (next.cleaned == result) {
                    return CleanResult(text, result, result != text, removed, unwrapped)
                }
                if (!seen.add(next.cleaned)) return empty
                removed = removed + next.removedParams
                unwrapped = unwrapped || next.unwrapped
                result = next.cleaned
            }
            // 超预算：宁可原样返回，也不输出半成品改写。
            return empty
        }

        private data class StepResult(
            val cleaned: String,
            val removedParams: List<String>,
            val unwrapped: Boolean,
        )

        private fun cleanOnce(text: String): StepResult {
            var result = text
            val removed = mutableListOf<String>()
            var unwrapped = false
            val deadline = System.nanoTime() + MAX_CLEAN_MILLIS * 1_000_000L
            for (provider in providers) {
                // 总清洗预算：超预算原样返回，不输出半成品改写。
                if (System.nanoTime() > deadline) return StepResult(text, emptyList(), false)
                // urlPattern 须从串首匹配：提供商域名只出现在查询值
                // 里时，不许拿它的规则洗外层链接。
                if (provider.urlPattern.find(result)?.range?.first != 0) continue
                if (provider.exceptions.any { it.containsMatchIn(result) }) continue
                for (redirection in provider.redirections) {
                    val target = redirection.find(result)?.groupValues?.getOrNull(1)
                        ?.let { decodeTarget(it) }
                        ?.takeIf { it != result }
                    if (target != null) return StepResult(target, removed, true)
                }
                for (rawRule in provider.rawRules) {
                    result = rawRule.replace(result, "")
                }
                val stripped = stripParams(result, provider.rules)
                result = stripped.cleaned
                removed += stripped.removedParams
            }
            return StepResult(result, removed, unwrapped)
        }

        /** 去掉查询串与片段中命中规则的参数；其余部分逐字节原样保留。 */
        private fun stripParams(url: String, rules: List<Regex>): StepResult {
            if (rules.isEmpty()) return StepResult(url, emptyList(), false)
            val queryStart = url.indexOf('?')
            val fragmentStart = url.indexOf('#')
            if (queryStart < 0 && fragmentStart < 0) return StepResult(url, emptyList(), false)
            val removed = mutableListOf<String>()
            val head = when {
                queryStart >= 0 && (fragmentStart < 0 || queryStart < fragmentStart) ->
                    url.substring(0, queryStart)
                fragmentStart >= 0 -> url.substring(0, fragmentStart)
                else -> url
            }
            // '?' 只有在 '#' 之前（或无 '#'）时才是查询串分隔符；'#'
            // 在 '?' 之前时 '?' 后是片段的一部分，不按查询串处理。
            val query = when {
                queryStart < 0 -> null
                fragmentStart >= 0 && fragmentStart < queryStart -> null
                fragmentStart > queryStart -> url.substring(queryStart + 1, fragmentStart)
                else -> url.substring(queryStart + 1)
            }
            val fragment = if (fragmentStart >= 0) url.substring(fragmentStart + 1) else null
            val keptQuery = query?.let { filterParams(it, rules, removed) }
            // 纯锚点片段（无 '='）不是参数表：#ref/#type 是页面
            // 锚点，删掉就跳不到目标位置，原样保留。
            val keptFragment = fragment?.let {
                if ('=' in it) filterParams(it, rules, removed) else it
            }
            val rebuilt = buildString {
                append(head)
                if (keptQuery != null) append('?').append(keptQuery)
                if (fragment != null && keptFragment != null) append('#').append(keptFragment)
            }
            return StepResult(rebuilt, removed, false)
        }

        private fun filterParams(params: String, rules: List<Regex>, removed: MutableList<String>): String? {
            if (params.isEmpty()) return params
            val kept = params.split('&').filter { part ->
                val rawName = part.substringBefore('=')
                val name = percentDecode(rawName)
                if (name.lowercase() in FUNCTIONAL_PARAMS) {
                    true
                } else if (rules.any { it.matches(name) }) {
                    removed += name
                    false
                } else {
                    true
                }
            }
            return if (kept.isEmpty()) null else kept.joinToString("&")
        }

        /**
         * 反复解码跳转目标，直到解出一条 http(s) 链接；再解下去会把
         * 目标查询值里编码过的 '&' 解成真的分隔符，改坏目标。
         */
        private fun decodeTarget(str: String): String? {
            var result = str
            repeat(MAX_REDIRECTS) {
                if (result.startsWith("http://", ignoreCase = true) ||
                    result.startsWith("https://", ignoreCase = true)
                ) {
                    return result
                }
                val next = percentDecode(result)
                if (next == result) return null
                result = next
            }
            return result.takeIf {
                it.startsWith("http://", ignoreCase = true) ||
                    it.startsWith("https://", ignoreCase = true)
            }
        }
    }

    /** 只解 %XX（% 后不足两位十六进制时原样保留），不动 '+'；按 UTF-8 解码。 */
    fun percentDecode(raw: String): String {
        if ('%' !in raw) return raw
        val bytes = ArrayList<Byte>(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '%' && i + 2 < raw.length) {
                val hi = raw[i + 1].digitToIntOrNull(16)
                val lo = raw[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    bytes += (hi * 16 + lo).toByte()
                    i += 3
                    continue
                }
            }
            // 非 %XX 的字符按 UTF-8 原样进字节流（与 %XX 解出的字节同批解码）。
            val encoded = c.toString().toByteArray(Charsets.UTF_8)
            for (b in encoded) bytes += b
            i++
        }
        return runCatching {
            String(bytes.toByteArray(), Charsets.UTF_8)
        }.getOrElse { raw }
    }

    // ── 规则加载与更新（Context 层，引擎进程内缓存） ──

    @Volatile
    private var cachedEngine: Engine? = null

    @Volatile
    private var cachedFingerprint: String? = null

    /** 当前生效引擎：用户更新文件优先，其次内置资产，最后内置默认规则。 */
    fun engine(context: Context): Engine {
        val app = context.applicationContext
        val updated = updatedRulesFile(app)
        val fingerprint = if (updated.exists()) {
            "file:${updated.length()}:${updated.lastModified()}"
        } else {
            "asset"
        }
        val cached = cachedEngine
        if (cached != null && fingerprint == cachedFingerprint) return cached
        val loaded = loadEngine(app)
        cachedEngine = loaded
        cachedFingerprint = fingerprint
        return loaded
    }

    /** 当前规则集摘要（设置页展示用；加载失败时回落默认规则并如实标注）。 */
    fun ruleInfo(context: Context): RuleInfo {
        val eng = engine(context)
        val updated = updatedRulesFile(context.applicationContext)
        return RuleInfo(
            source = eng.source,
            providerCount = eng.providers.size,
            updatedAtMillis = if (eng.source == RuleSource.UPDATED_FILE) {
                updated.lastModified().takeIf { it > 0 }
            } else {
                null
            },
        )
    }

    private fun loadEngine(context: Context): Engine {
        val updated = updatedRulesFile(context)
        if (updated.exists()) {
            val text = runCatching {
                if (updated.length() > MAX_RULES_CHARS) null else updated.readText()
            }.getOrNull()
            val providers = text?.let { parseProviders(it) }?.takeIf { it.isNotEmpty() }
            if (providers != null) return Engine(providers, RuleSource.UPDATED_FILE)
        }
        val asset = runCatching {
            context.assets.open(ASSET_PATH).bufferedReader().use { it.readText() }
        }.getOrNull()
        val providers = asset?.let { parseProviders(it) }?.takeIf { it.isNotEmpty() }
        if (providers != null) return Engine(providers, RuleSource.BUNDLED_ASSET)
        return defaultEngine()
    }

    /**
     * 从文件导入新规则：先解析，解析出 ≥1 家提供商才落盘（原子写：先写
     * 临时文件再改名），无效文件不碰现有规则。成功后缓存失效，下次
     * 入库即用新规则。
     */
    fun updateRules(context: Context, jsonText: String): Boolean {
        if (jsonText.length > MAX_RULES_CHARS) return false
        val providers = parseProviders(jsonText)
        if (providers.isEmpty()) return false
        val app = context.applicationContext
        val dir = File(app.filesDir, UPDATED_DIR).apply { mkdirs() }
        val tmp = File(dir, "$UPDATED_FILE.tmp")
        val target = File(dir, UPDATED_FILE)
        return runCatching {
            tmp.writeText(jsonText)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
            cachedEngine = null
            cachedFingerprint = null
            true
        }.getOrElse {
            runCatching { tmp.delete() }
            false
        }
    }

    /** 删掉用户已更新文件，恢复内置资产规则；无用户文件时返回 false。 */
    fun resetRules(context: Context): Boolean {
        val file = updatedRulesFile(context.applicationContext)
        if (!file.exists()) return false
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) {
            cachedEngine = null
            cachedFingerprint = null
        }
        return deleted
    }

    private fun updatedRulesFile(context: Context): File =
        File(File(context.filesDir, UPDATED_DIR), UPDATED_FILE)

    // ── 开关与入库入口 ──

    /** 链接清洗开关（默认开）：关 = 入库时不清洗，历史原样保留。 */
    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_ENABLED, enabled)
        }
    }

    /**
     * S26 加法模型：清洗结果另存一行，原文不动。返回按插入顺序排列
     * 的入库文本：清洗未改写时只存原文；改写时先存原文、再存清洗后
     * 文本（清洗行在后、即最新，粘贴默认仍取清洗后文本）。
     */
    fun planInsertTexts(original: String, cleaned: String): List<String> =
        if (cleaned == original) listOf(original) else listOf(original, cleaned)

    /**
     * 入库前清洗：开关关、非链接、超长、或引擎加载失败时原样返回；
     * 任何异常都不让入库失败——最坏情况只是本次不清洗。
     */
    fun cleanForStorage(context: Context, text: String): String {
        if (!isEnabled(context)) return text
        return runCatching { engine(context).clean(text) }.getOrElse { text }
    }

    /** 设置页“清洗前后”预览：原文与清洗后对照（开关关时不清洗）。 */
    fun preview(context: Context, text: String): CleanResult {
        if (!isEnabled(context)) return CleanResult(text, text, false, emptyList(), false)
        return runCatching { engine(context).cleanDetailed(text) }
            .getOrElse { CleanResult(text, text, false, emptyList(), false) }
    }
}
