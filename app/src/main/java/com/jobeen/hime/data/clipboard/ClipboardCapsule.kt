// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard

import com.jobeen.hime.data.manager.ClipboardPromptState

/**
 * 候选条剪贴板胶囊（§3.1-17，纯函数）：
 *
 * 观察器驱动的候选条建议——剪贴板监听到新内容后，组字／预测态
 * 的候选条首位显示一枚胶囊，点按即把建议全文上屏。显示口径与
 * 复制提示条（State.Copy）一致：提示条开关、F13d 建议超时、
 * 密码框内禁用、验证码优先显示。
 *
 * 胶囊只显示前 [MAX_DISPLAY_CHARS] 字（超长剪贴内容不撑满候选
 * 条），点按提交的仍是 [Resolved.commitText] 全文——显示截断
 * 绝不截断提交内容。
 */
object ClipboardCapsule {

    /** 胶囊显示文本上限（字符）：超出截断并缀 "…"，提交仍用全文。 */
    const val MAX_DISPLAY_CHARS = 32

    /** 一枚可显示的胶囊：显示文本（已截断）与点按提交的全文。 */
    data class Resolved(val displayText: String, val commitText: String)

    /**
     * 按提示态与 F13d 超时判定当前是否显示胶囊。
     *
     * @param promptState 提示态（验证码优先的显示文本来源）
     * @param copiedAt 复制时刻（与提示条同一时钟：最后一次复制时间戳）
     * @param now 当前时刻
     * @param timeoutSeconds F13d 建议超时（秒；0 = 不显示，负数 = 永不超时）
     * @param promptEnabled 提示条开关
     * @param suppressCopyBanner 密码框内为 true（粘贴提示禁用）
     */
    fun resolve(
        promptState: ClipboardPromptState,
        copiedAt: Long,
        now: Long,
        timeoutSeconds: Int,
        promptEnabled: Boolean,
        suppressCopyBanner: Boolean,
    ): Resolved? {
        if (!promptEnabled || suppressCopyBanner) return null
        val commitText = promptState.displayText ?: return null
        if (commitText.isBlank()) return null
        if (!ClipboardSuggestionTimeout.isSuggestionFresh(copiedAt, now, timeoutSeconds)) return null
        val displayText = if (commitText.length > MAX_DISPLAY_CHARS) {
            commitText.take(MAX_DISPLAY_CHARS) + "…"
        } else {
            commitText
        }
        return Resolved(displayText, commitText)
    }
}
