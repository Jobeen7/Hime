// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

/**
 * 输入行为策略（纯函数，可单测）：外部皮肤「输入行为」页里的
 * - 双击空格输入句号
 * - 中文与数字间添加空格
 * - 中文与英文间添加空格
 * 在提交落屏前对文本做一次判定：是否需要删除前一个空格、
 * 是否在本次提交前补一个空格。调用方（MessageHandler）只在
 * 开关开启、非密码框时读前一个字符传入。
 */
internal object InputBehaviorPolicy {

    data class Decision(
        val text: String,
        val deletePrevSpace: Boolean,
        /** 本次提交触发了双击空格句号（调用方可用于跳过后续记账口径）。 */
        val doubleSpacePeriod: Boolean,
    )

    private fun isCjk(c: Char): Boolean =
        Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN

    private fun isLatin(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

    private fun isDigit(c: Char): Boolean = c in '0'..'9'

    /** 是否属于需要判定空格的字符（汉字／拉丁字母／数字）。 */
    fun isBoundaryChar(c: Char): Boolean = isCjk(c) || isLatin(c) || isDigit(c)

    fun decide(
        text: String,
        beforeCursor: String?,
        doubleSpacePeriod: Boolean,
        spaceCjkDigit: Boolean,
        spaceCjkLatin: Boolean,
        periodText: String,
    ): Decision {
        if (text.isEmpty()) return Decision(text, false, false)
        val prev = beforeCursor?.lastOrNull()
        // 双击空格：前一个字符已是空格，本次再提交空格时把前空格换成句号。
        if (text == " " && doubleSpacePeriod && prev == ' ') {
            return Decision(periodText, deletePrevSpace = true, doubleSpacePeriod = true)
        }
        if (prev == null || prev == ' ' || prev.isWhitespace()) {
            return Decision(text, false, false)
        }
        val first = text.first()
        val needSpace =
            (spaceCjkDigit && ((isCjk(prev) && isDigit(first)) || (isDigit(prev) && isCjk(first)))) ||
                (spaceCjkLatin && ((isCjk(prev) && isLatin(first)) || (isLatin(prev) && isCjk(first))))
        return Decision(if (needSpace) " $text" else text, false, false)
    }
}
