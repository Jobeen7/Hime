// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipKind
import com.jobeen.hime.data.clipboard.sync.ClipSyncItem

/**
 * F13 同步过滤规则（纯函数）：最大体积、禁用后缀、文本长度上下限、
 * 分组排除、敏感内容。
 *
 * 在拉取入库与推送出库两侧同一口径执行：被拒条目直接丢弃（不静默截断、
 * 不写库、不上传），调用方按返回的 [FilterOutcome.rejected] 计日志/提示。
 * 体积按 UTF-8 字节计（文本）或声明的字节数计（文件/图片）；
 * 后缀取 localUri 最后一段扩展名（不含点号、小写），无扩展名＝不受后缀规则约束。
 *
 * 敏感规则（只在推送出库时开，见 [rejectReason] 的 checkSensitive）：
 * 入库口已有敏感标记拦截（敏感来源不进历史），推送侧再查一次文本——
 * 带值的账号口令标注（中／英文）、银行卡号段、PEM 私钥头——命中即拒传，
 * 本地历史不受影响。只认“标注＋值”的显式形态，不猜正文语义。
 */
object ClipSyncFilter {

    data class FilterOutcome(
        val accepted: List<ClipSyncItem>,
        val rejected: List<Rejected>,
    )

    data class Rejected(val id: String, val reason: String)

    /** 带值的账号口令标注：`密码：xxx` / `password=xxx` / `api-key: xxx` 等。 */
    private val labeledCredentialPattern = Regex(
        """(?i)(密码|口令|密钥|私钥|api[-_ ]?key|access[-_ ]?token|secret|passwd|password|pwd)\s*[:：=]\s*\S+""",
    )
    /** 银行卡号段：16–19 位连续数字（允许空格／短横分隔），验证码 4–6 位不在此列。 */
    private val bankCardPattern = Regex("""\b(?:\d[ -]?){15,18}\d\b""")
    private const val PEM_PRIVATE_KEY_HEADER = "-----BEGIN "

    /** 敏感文本判定（纯函数）：标注口令／卡号／PEM 私钥头任一命中即敏感。 */
    fun isSensitiveText(text: String): Boolean {
        if (text.isBlank()) return false
        if (PEM_PRIVATE_KEY_HEADER in text && "PRIVATE KEY-----" in text) return true
        if (labeledCredentialPattern.containsMatchIn(text)) return true
        // 卡号段：只看匹配到的那一段，去分隔后须为 16–19 位纯数字
        // （排除订单号等混合串；验证码 4–6 位不在此列）。
        val cardHit = bankCardPattern.find(text)?.value
        if (cardHit != null) {
            val digits = cardHit.filter { it.isDigit() }
            if (digits.length in 16..19) return true
        }
        return false
    }

    fun suffixOf(localUri: String): String {
        val name = localUri.substringAfterLast('/').substringAfterLast('\\')
        val suffix = name.substringAfterLast('.', "")
        return if (suffix == name) "" else suffix.lowercase()
    }

    /**
     * 单条判定：null＝通过，理由串＝拒绝。
     * [checkSensitive] 只在推送出库时为 true（拉取是用户自己的数据回家，
     * 不以敏感规则拦截）；分组排除与体积／后缀／长度在两侧同一口径。
     */
    fun rejectReason(item: ClipSyncItem, rules: ClipSyncFilterRules, checkSensitive: Boolean = false): String? {
        if (item.id.isBlank()) return "blank_id"
        if (item.groupId != 0L && item.groupId in rules.excludedGroupIds) return "excluded_group:${item.groupId}"
        if (checkSensitive && (item.kind == ClipKind.TEXT || item.kind == ClipKind.LINK) && isSensitiveText(item.text)) {
            return "sensitive"
        }
        if (item.kind == ClipKind.FILE || item.kind == ClipKind.IMAGE) {
            val suffix = suffixOf(item.localUri)
            if (suffix.isNotEmpty() && suffix in rules.blockedExtensions) {
                return "blocked_extension:$suffix"
            }
        }
        val byteSize = if (item.kind == ClipKind.TEXT || item.kind == ClipKind.LINK) {
            item.text.toByteArray(Charsets.UTF_8).size.toLong()
        } else {
            // 文件/图片：text 只是显示名，不承载体积；按调用方填的声明字节数算，
            // 未声明（0）时跳过体积判定，不拿显示名冒充体积。真正的体积硬拦在
            // 推送侧 staging 与下载侧声明 size（见 ClipSyncCoordinator）。
            item.sizeBytes
        }
        val maxBytes = rules.maxFileSizeBytes
        if (maxBytes != null && byteSize > maxBytes) return "over_size:$byteSize"
        if (item.kind == ClipKind.TEXT || item.kind == ClipKind.LINK) {
            val len = item.text.length
            val min = rules.minTextChars
            if (min != null && len < min) return "too_short:$len"
            val max = rules.maxTextChars
            if (max != null && len > max) return "too_long:$len"
        }
        return null
    }

    fun applyRules(
        items: List<ClipSyncItem>,
        rules: ClipSyncFilterRules,
        checkSensitive: Boolean = false,
    ): FilterOutcome {
        val accepted = mutableListOf<ClipSyncItem>()
        val rejected = mutableListOf<Rejected>()
        for (item in items) {
            val reason = rejectReason(item, rules, checkSensitive)
            if (reason == null) accepted.add(item) else rejected.add(Rejected(item.id, reason))
        }
        return FilterOutcome(accepted, rejected)
    }
}
