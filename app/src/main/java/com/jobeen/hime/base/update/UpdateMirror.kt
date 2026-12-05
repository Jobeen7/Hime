// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.util.UUID

/**
 * 更新镜像（C14）：用户自配的方案/数据更新镜像规则。
 *
 * 更新镜像实现（规则模型 + 存储 + 应用 + 保存前校验），Hime
 * 原生命名；与 D07（应用自身版本自更新）分工：
 * 本项只管方案/数据更新地址，应用版本更新不在此。
 * D13：同一套规则同时改写模型下载地址——语音/标点/编目模型与语法
 * 模型在各自下载 URL 生成处过一遍选中规则（见 [selectedRuleForApp]
 * 与各下载器的接线），未选规则时模型下载走原默认地址。
 *
 * 与既有硬编码 fallback（[com.jobeen.hime.base.util.mirrorDownloadUrl]，
 * 仅 gh-proxy.com 一家、只在主 URL 失败后对语法模型下载生效）
 * 的区别：本规则由用户在方案更新页自配、可多条、可切换，选中
 * 规则直接改写全部方案更新出站地址（方案包、语法模型、版本检查
 * API）与模型下载地址，而不是失败后才试一家写死的代理。
 *
 * 存储与万象更新偏好同文件（[WanxiangUpdateManager.PREFS_NAME]），
 * 与版本/指纹记录同进退；编解码为纯函数，供单测钉住。
 */
@Serializable
data class MirrorRule(
    val id: String,
    val name: String,
    val pattern: String,
    val replacement: String,
)

object UpdateMirror {

    internal const val KEY_MIRROR_RULES = "update_mirror_rules_v1"
    internal const val KEY_SELECTED_MIRROR = "update_selected_mirror_v1"

    /** 镜像 pattern 长度上限：限制灾难性回溯的爆炸面。 */
    const val MAX_MIRROR_PATTERN_LENGTH = 256

    /** 保存前试跑规则用的代表性地址。 */
    const val MIRROR_VALIDATION_SAMPLE_URL =
        "https://github.com/owner/repo/releases/download/v1.2.3/app-arm64-v8a-release.apk"

    /** 保存前试跑规则用的版本检查 API 代表性地址：规则绝不能改写它。 */
    const val MIRROR_VALIDATION_API_SAMPLE_URL =
        "https://api.github.com/repos/owner/repo/releases"

    /** 用户自配规则为空时，方案更新页展示的默认示例（仅展示，不落盘）。 */
    const val SAMPLE_MIRROR_NAME = "镜像示例"
    const val SAMPLE_MIRROR_PATTERN = "github\\.com"
    const val SAMPLE_MIRROR_REPLACEMENT = "mirror.example"

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 编译后正则缓存：applyMirror 在每次下载/检查时都调，不再现编译。 */
    private const val MAX_CACHED_PATTERNS = 32
    private val regexCache: MutableMap<String, Regex> =
        object : LinkedHashMap<String, Regex>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Regex>): Boolean =
                size > MAX_CACHED_PATTERNS
        }

    /** 取编译后正则；pattern 非法返回 null（调用方按“不改写”处理）。 */
    @Synchronized
    internal fun compiledRegex(pattern: String): Regex? =
        try {
            regexCache.getOrPut(pattern) { Regex(pattern) }
        } catch (_: Throwable) {
            null
        }

    /**
     * [rawUrl] 里 host 在串中的位置（不含 scheme、userinfo 与端口）。
     * 取不到时返回 null，调用方按不改写处理。
     */
    internal fun hostSpan(rawUrl: String): IntRange? {
        val schemeEnd = rawUrl.indexOf("://")
        if (schemeEnd < 0) return null
        var start = schemeEnd + 3
        val authEnd = rawUrl.indexOfAny(charArrayOf('/', '?', '#'), start)
            .let { if (it < 0) rawUrl.length else it }
        val at = rawUrl.indexOf('@', start)
        if (at >= 0 && at < authEnd) start = at + 1
        if (start >= authEnd) return null
        // IPv6 字面量含冒号：只认方括号内的 host。
        if (rawUrl[start] == '[') {
            val close = rawUrl.indexOf(']', start)
            if (close < 0 || close >= authEnd) return null
            return start..close
        }
        val colon = rawUrl.indexOf(':', start)
        val end = if (colon >= 0 && colon < authEnd) colon else authEnd
        if (start >= end) return null
        return start until end
    }

    /** 用户自配镜像规则校验结果：只编 pattern 不够，replacement 的组引用在替换时才求值。 */
    enum class MirrorRuleValidation { VALID, PATTERN_INVALID, REPLACEMENT_INVALID }

    internal fun encodeRules(rules: List<MirrorRule>): String = json.encodeToString(rules)

    internal fun decodeRules(raw: String): List<MirrorRule> {
        if (raw.isBlank()) return emptyList()
        return try {
            json.decodeFromString<List<MirrorRule>>(raw)
        } catch (t: Throwable) {
            Timber.w(t, "Failed to parse mirror rules preference")
            emptyList()
        }
    }

    fun loadRules(prefs: SharedPreferences): MutableList<MirrorRule> =
        decodeRules(prefs.getString(KEY_MIRROR_RULES, null).orEmpty()).toMutableList()

    fun saveRules(prefs: SharedPreferences, rules: List<MirrorRule>) {
        prefs.edit { putString(KEY_MIRROR_RULES, encodeRules(rules)) }
    }

    fun newRule(name: String, pattern: String, replacement: String): MirrorRule =
        MirrorRule(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            pattern = pattern.trim(),
            replacement = replacement.trim(),
        )

    fun loadSelectedId(prefs: SharedPreferences): String? =
        prefs.getString(KEY_SELECTED_MIRROR, null)

    fun saveSelectedId(prefs: SharedPreferences, id: String?) {
        prefs.edit { putString(KEY_SELECTED_MIRROR, id) }
    }

    /** 当前选中的镜像规则；未选或规则已被删时返回 null（直连）。 */
    fun selectedRule(prefs: SharedPreferences): MirrorRule? {
        val id = loadSelectedId(prefs) ?: return null
        return loadRules(prefs).firstOrNull { it.id == id }
    }

    /**
     * 镜像规则偏好文件名：与方案更新偏好同文件，见
     * [WanxiangUpdateManager.PREFS_NAME]；两处须同值（单测钉住），
     * 否则模型下载器读不到用户在方案更新页选中的规则。
     */
    const val MIRROR_PREFS_NAME = "wanxiang_update"

    /** 应用级入口：从共享偏好读当前选中的镜像规则（供模型下载器复用；未选即 null）。 */
    fun selectedRuleForApp(context: Context): MirrorRule? {
        val prefs = context.getSharedPreferences(MIRROR_PREFS_NAME, Context.MODE_PRIVATE)
        return selectedRule(prefs)
    }

    /** 应用级入口：对 [rawUrl] 应用当前选中的镜像规则（供模型下载器复用；未选即原样）。 */
    fun applySelectedMirrorForApp(context: Context, rawUrl: String): String =
        applyMirror(rawUrl, selectedRuleForApp(context))

    /**
     * https 原地址被改写成 http 即降级：应用时拒收、保存前判非法。
     * 只看 scheme：http 原地址改写成 http 镜像不是降级，不拦。
     */
    private fun isHttpsDowngrade(rawUrl: String, rewritten: String): Boolean =
        rawUrl.startsWith("https://") && rewritten.startsWith("http://")

    /**
     * 对出站地址应用一条镜像规则；无规则时原样返回；会降级的改写直接拒收、返回原地址。
     * pattern 只锚定 host：首个匹配须起于 host 起点之前（可含 scheme，
     * 如 `https://github\.com`），host 内部或路径里的子串命中不改写——
     * 否则 `github\.com` 会把版本检查 API 的 `api.github.com` 一并改写。
     * 只替换首个匹配；空匹配、pattern 非法或地址取不到 host 时原样返回。
     * JVM 的 Regex 没有超时接口：回溯面由 pattern 长度上限（256）与
     * 单次短地址输入收敛，见 [MAX_MIRROR_PATTERN_LENGTH]。
     */
    fun applyMirror(rawUrl: String, rule: MirrorRule?): String {
        if (rule == null) return rawUrl
        val regex = compiledRegex(rule.pattern) ?: return rawUrl
        val span = hostSpan(rawUrl) ?: return rawUrl
        val match = regex.find(rawUrl) ?: return rawUrl
        if (match.value.isEmpty() || match.range.first > span.first) return rawUrl
        val rewritten = regex.replaceFirst(rawUrl, rule.replacement)
        if (isHttpsDowngrade(rawUrl, rewritten)) return rawUrl
        return rewritten
    }

    /** 对出站地址应用当前选中的镜像规则；未选时原样返回。 */
    fun applySelectedMirror(rawUrl: String, prefs: SharedPreferences): String =
        applyMirror(rawUrl, selectedRule(prefs))

    /**
     * 保存前校验一条用户输入的规则。只编译 pattern 不够：
     * [Regex.replace] 在替换时才解析 replacement 里的组引用，
     * 非法引用（无捕获组的 `$1`）或末尾反斜杠只在下载时才以
     * IndexOutOfBoundsException / IllegalArgumentException 爆出来，
     * 下载路径的 catch 拦不住——必须在保存前用示例地址实跑一次。
     * 会把示例 https 地址降级成 http 的规则同样判非法（应用时
     * [applyMirror] 也会拒收，见 [isHttpsDowngrade]）。
     * 示例地址之外，版本检查 API 地址同样跑一遍：改写了 API 域名
     * 的规则判非法，否则示例镜像一下版本检查直接失败。
     */
    fun validateMirrorRule(
        pattern: String,
        replacement: String,
        sampleUrl: String = MIRROR_VALIDATION_SAMPLE_URL,
    ): MirrorRuleValidation {
        if (pattern.length > MAX_MIRROR_PATTERN_LENGTH) return MirrorRuleValidation.PATTERN_INVALID
        val regex = compiledRegex(pattern) ?: return MirrorRuleValidation.PATTERN_INVALID
        val rule = MirrorRule(id = "", name = "", pattern = pattern, replacement = replacement)
        return try {
            // 示例地址用裸 replace 试跑：applyMirror 会把降级改写直接吞回
            // 原地址，降级检查在这里看不到——降级与非法组引用必须在这一步暴露。
            val rewritten = regex.replace(sampleUrl, replacement)
            if (isHttpsDowngrade(sampleUrl, rewritten)) {
                MirrorRuleValidation.REPLACEMENT_INVALID
            } else if (applyMirror(MIRROR_VALIDATION_API_SAMPLE_URL, rule) !=
                MIRROR_VALIDATION_API_SAMPLE_URL
            ) {
                MirrorRuleValidation.REPLACEMENT_INVALID
            } else {
                MirrorRuleValidation.VALID
            }
        } catch (_: Throwable) {
            MirrorRuleValidation.REPLACEMENT_INVALID
        }
    }

    /** [url] 是否为语法正确的绝对 http(s) 地址（供 Hosts 源地址校验复用）。 */
    fun isValidHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false
        return runCatching { java.net.URL(trimmed).host.isNotBlank() }.getOrDefault(false)
    }
}
