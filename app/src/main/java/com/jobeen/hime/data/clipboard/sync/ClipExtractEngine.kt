// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

/**
 * F13 剪贴板提取引擎（纯函数，内置提取）：
 *
 * - 地址解析：中文地址（省／自治区／直辖市＋市／区／县＋路／街／号等）
 *   与英文门牌地址各一式，取文本中最长的一处；
 * - 链接与邮箱各一式内置提取。
 *
 * 输入截断到 [MAX_SCAN_LENGTH]；调用方（面板长按）再以
 * [MAX_EXTRACT_TOTAL_MILLIS] 做整批超时兜底。
 * 引擎只读内存文本、不联网、不写库。
 */
data class ClipExtractMatch(
    val kind: String,
    val text: String,
    val start: Int,
)

object ClipExtractEngine {

    /** 单次提取扫描的输入上限（超长剪贴文本先截断再跑正则）。 */
    const val MAX_SCAN_LENGTH = 20_000

    /** 长按提取整批超时兜底（毫秒；调用方用 withTimeoutOrNull 包住整批提取）。 */
    const val MAX_EXTRACT_TOTAL_MILLIS = 500L

    const val KIND_ADDRESS = "address"
    const val KIND_LINK = "link"
    const val KIND_EMAIL = "email"

    // 各段长度封顶：无界量词相邻可选组在后缀密集文本上组合回溯，
    // 整批超时打不断阻塞中的正则匹配。
    // 中文地址：省/自治区/直辖市起，市/区/县/镇/乡/村/路/街/巷/号/栋/单元/室收尾。
    private val chineseAddressPattern = Regex(
        """(?:[\u4e00-\u9fa5]{2,12}(?:省|自治区|直辖市|特别行政区))?""" +
            """(?:[\u4e00-\u9fa5]{1,12}(?:市|自治州|地区|盟))?""" +
            """(?:[\u4e00-\u9fa5]{1,12}(?:区|县|自治县|旗|市))?""" +
            """(?:[\u4e00-\u9fa5]{1,12}(?:镇|乡|街道|村|社区))?""" +
            """[\u4e00-\u9fa5A-Za-z0-9]{1,16}(?:路|街|巷|胡同|大道|弄|道|号|栋|幢|单元|室|层|座|号楼)""" +
            """(?:[\u4e00-\u9fa5A-Za-z0-9\-# ]{0,12})?""",
    )
    private val englishAddressPattern = Regex(
        """\b\d{1,6}\s+(?:[A-Za-z]+\s+){0,4}""" +
            """(?:Street|St|Avenue|Ave|Road|Rd|Boulevard|Blvd|Lane|Ln|Drive|Dr|Court|Ct)\b""" +
            """(?:\s*,?\s*[A-Za-z ]+){0,2}""",
    )
    private val linkPattern = Regex("""https?://[^\s'"<>]+""")
    private val emailPattern = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,12}""")

    /** 内置提取（地址取最长一处，链接／邮箱各取全部去重后结果）。 */
    fun extractBuiltin(text: String): List<ClipExtractMatch> {
        if (text.isBlank()) return emptyList()
        // 公开 API 本身有界：截断扫描长度，不靠入库上限兜底。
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
}
