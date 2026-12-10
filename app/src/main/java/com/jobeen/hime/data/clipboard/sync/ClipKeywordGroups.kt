// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

/**
 * §3.1-5 剪贴板关键词分组库（纯函数）：
 *
 * 把剪贴文本按关键词分成五组：Number（数字）／Phone（手机号）／
 * Ip（IPv4）／Url（链接）／Email（邮箱）。提取引擎已有，只补分组：
 * Url 与 Email 复用 [ClipExtractEngine.extractBuiltin] 的内置命中
 * （不另写一份链接／邮箱正则），Phone／Ip／Number 是本库新增规则。
 *
 * 优先级（重叠 span 只留一组）：Url／Email ＞ Phone ＞ Ip ＞ Number。
 * 手机号与 IP 都是数字串，不设优先级会被 Number 再拆一份；Url／Email
 * 排最前——链接路径里的一串数字（如手机号、IP）是链接的一部分，
 * 不能反过来把链接切碎。
 * 输入截断与引擎同一口径 [ClipExtractEngine.MAX_SCAN_LENGTH]。
 *
 * 未定口径（见测试与报告）：只做中国大陆手机号（11 位，1[3-9] 开头，
 * 可带 +86）；座机未定；Ip 只做 IPv4，IPv6 未定；裸域名不算 Url。
 */
enum class ClipKeywordGroup {
    NUMBER,
    PHONE,
    IP,
    URL,
    EMAIL,
}

data class ClipKeywordMatch(
    val group: ClipKeywordGroup,
    val text: String,
    val start: Int,
)

object ClipKeywordGroups {

    /** 中国大陆手机号：11 位，1[3-9] 开头，可带 +86（带或不带空格）。 */
    private val phonePattern = Regex("""(?<!\d)(?:\+?86[- ]?)?1[3-9]\d{9}(?!\d)""")

    /** IPv4 粗筛：每段 1–3 位数字；0–255 由 [isValidIpv4] 再判。 */
    private val ipPattern = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")

    /**
     * 数字：整数／小数／千分位。整数段末位须是数字（不吞句中逗号），
     * 前面不能紧贴词字符／数字／点／减号（不从日期、版本号、IP 里切段）。
     * 版本号前缀（"1.2" 后面还跟 ".3"）由 [isVersionPrefix] 拦。
     */
    private val numberPattern = Regex("""(?<![\w.\d-])-?\d(?:[\d,]*\d)?(?:\.\d+)?""")

    /** 优先级：数字越小越先占 span。 */
    private val priority = mapOf(
        ClipKeywordGroup.URL to 0,
        ClipKeywordGroup.EMAIL to 1,
        ClipKeywordGroup.PHONE to 2,
        ClipKeywordGroup.IP to 3,
        ClipKeywordGroup.NUMBER to 4,
    )

    private fun isValidIpv4(text: String): Boolean =
        text.split('.').all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }

    /** 版本号前缀：命中串后面紧跟 "." + 数字，说明它只是 "1.2.3" 的一段。 */
    private fun isVersionPrefix(text: String, end: Int): Boolean =
        end + 1 < text.length && text[end] == '.' && text[end + 1].isDigit()

    /** 全文分组：按原文位置排序；空／空白文本返回空列表。 */
    fun classify(text: String): List<ClipKeywordMatch> {
        if (text.isBlank()) return emptyList()
        val haystack = text.take(ClipExtractEngine.MAX_SCAN_LENGTH)
        val candidates = ArrayList<ClipKeywordMatch>()
        phonePattern.findAll(haystack).forEach { match ->
            candidates += ClipKeywordMatch(ClipKeywordGroup.PHONE, match.value, match.range.first)
        }
        ipPattern.findAll(haystack).forEach { match ->
            if (isValidIpv4(match.value)) {
                candidates += ClipKeywordMatch(ClipKeywordGroup.IP, match.value, match.range.first)
            }
        }
        // Url／Email 复用提取引擎内置命中，不另写正则。
        ClipExtractEngine.extractBuiltin(haystack).forEach { hit ->
            when (hit.kind) {
                ClipExtractEngine.KIND_LINK ->
                    candidates += ClipKeywordMatch(ClipKeywordGroup.URL, hit.text, hit.start)
                ClipExtractEngine.KIND_EMAIL ->
                    candidates += ClipKeywordMatch(ClipKeywordGroup.EMAIL, hit.text, hit.start)
            }
        }
        numberPattern.findAll(haystack).forEach { match ->
            if (!isVersionPrefix(haystack, match.range.last + 1)) {
                candidates += ClipKeywordMatch(ClipKeywordGroup.NUMBER, match.value, match.range.first)
            }
        }
        // 优先级 → 位置排序；重叠 span 只留优先级高的一组。
        val accepted = ArrayList<ClipKeywordMatch>()
        candidates
            .sortedWith(compareBy({ priority.getValue(it.group) }, { it.start }))
            .forEach { candidate ->
                val end = candidate.start + candidate.text.length
                if (accepted.none { it.start < end && candidate.start < it.start + it.text.length }) {
                    accepted += candidate
                }
            }
        return accepted.sortedBy { it.start }
    }

    /** 浏览器网址建议入口用：第一条 Url 组命中，无网址返回 null。 */
    fun firstUrl(text: String): String? =
        classify(text).firstOrNull { it.group == ClipKeywordGroup.URL }?.text
}
