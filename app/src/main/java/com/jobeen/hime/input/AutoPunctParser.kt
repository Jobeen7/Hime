// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

/**
 * 自动标点（E06）的纯本地判定：只回答一个问题——光标前这段文字要不要交给标点模型。
 *
 * 这里不碰 InputConnection、不碰协程，便于单独推理与单测。
 *
 * 判定口径：
 * - 只看「光标前、上一个段界之后」那一段，前面的文字一概不动；
 * - 尾部的右引号／右括号先剥出来，模型返回后原样接回；
 * - 用户手打的句末标点只用来判断「这句打完了」，不送模型；
 * - 命中条件是「光标前正好结束了一句（手打了段界字符）」，否则只有
 *   「攒够 fallbackHanzi 个汉字还没打过标点」才兜底补一次；
 * - 汉字占非空白字符一半以上才处理，避免整段英文／数字被送模型。
 */
object AutoPunctParser {
    /** 句子被替换掉的那一段。 */
    data class Segment(
        /** 只把这块交给模型：已去掉首尾空白，也去掉了用户手打的句末标点。 */
        val text: String,
        /** 用户手打的尾部右引号／右括号，模型返回后原样接回去。 */
        val closers: String,
        /** 用户手打的最后一个句末标点（模型漏标点时用来兜底），可能为空。 */
        val lastEnder: String,
        /** 真正要被替换掉的原文（text + 手打标点 + closers），用于改写前回读校验。 */
        val raw: String,
        /** raw 的码点数，用于 deleteSurroundingText 与回退记账。 */
        val codePoints: Int,
        /** 这次是「没打标点、攒够 N 个字」的兜底触发（调用方据此节流）。 */
        val fallback: Boolean = false,
    )

    private val CLOSING =
        charArrayOf(
            '”', '’', '〞', '"', '」', '』', '】', '》', '〉',
            '）', ')', '］', ']', '｝', '}',
        )

    /** 句末标点：模型漏标点时用来兜底，避免整段没有收尾。 */
    private val TERMINAL =
        charArrayOf('。', '？', '！', '?', '!', '…', '～', '~', '；', ';', '：', ':', '\n')

    fun isHanzi(codePoint: Int): Boolean =
        codePoint in 0x3400..0x4DBF ||
            codePoint in 0x4E00..0x9FFF ||
            codePoint in 0xF900..0xFAFF ||
            codePoint in 0x20000..0x3FFFF

    fun isTerminalPunct(c: Char): Boolean = c in TERMINAL

    fun hanziCount(text: CharSequence): Int {
        var i = 0
        var n = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isHanzi(cp)) n++
            i += Character.charCount(cp)
        }
        return n
    }

    /**
     * @param before 光标前的文本（调用方已限制长度）
     * @param justCommitted 本次刚上屏的文本
     * @return 需要处理的一段；null 表示这次不归我们管
     */
    fun findSegment(
        before: String,
        justCommitted: String,
        enders: Set<String>,
        minHanzi: Int,
        maxHanzi: Int,
        fallbackHanzi: Int,
    ): Segment? {
        if (before.isEmpty()) return null
        val marks = enders.filter { it.isNotEmpty() }
        if (marks.isEmpty()) return null
        val single = marks.filter { it.length == 1 }.map { it[0] }

        var end = before.length
        while (end > 0 && before[end - 1].isWhitespace()) end--
        if (end <= 0) return null

        // 1) 先把尾部的右引号／右括号剥出来，它们要原样接回模型输出后面。
        var tailEnd = end
        while (tailEnd > 0 && before[tailEnd - 1] in CLOSING) tailEnd--
        val closers = before.substring(tailEnd, end)

        // 2) 再剥掉用户手打的句末标点——它们只用来判断「这句打完了」，不送模型。
        var bodyEnd = tailEnd
        while (bodyEnd > 0 && before[bodyEnd - 1] in single) bodyEnd--
        val lastEnder =
            if (bodyEnd < tailEnd) before.substring(bodyEnd, tailEnd).takeLast(1) else ""

        // 3) 从正文末尾往前找上一个段界，它之后就是这一段的开头。
        var start = 0
        var i = bodyEnd - 1
        while (i >= 0) {
            if (before[i] in single) {
                start = i + 1
                break
            }
            i--
        }
        while (start < bodyEnd && before[start].isWhitespace()) start++
        if (start >= bodyEnd) return null

        // 超长段只取尾部 maxHanzi 个汉字送模型：start 随之一起前移，
        // raw 只覆盖被改写的尾部——头部的字原样保留，绝不能随整段替换
        // 丢掉（只截 text 不动 raw 会把头部的字删掉且不写回，是丢字）。
        var body = before.substring(start, bodyEnd)
        if (hanziCount(body) > maxHanzi) {
            start = startOfTailByHanzi(before, bodyEnd, maxHanzi)
            body = before.substring(start, bodyEnd)
        }

        val hanzi = hanziCount(body)
        if (hanzi < minHanzi) return null
        if (!mostlyHanzi(body)) return null

        // 命中条件：光标前正好结束了一句（手打了段界字符）；
        // 否则只有「攒够 fallbackHanzi 个汉字还没打过标点」才兜底补一次。
        val hitByEnder =
            lastEnder.isNotEmpty() ||
                (justCommitted.isNotEmpty() && justCommitted.any { it in single })
        if (!hitByEnder) {
            if (fallbackHanzi <= 0 || hanzi < fallbackHanzi) return null
        }

        val raw = before.substring(start, end)
        return Segment(
            text = body,
            closers = closers,
            lastEnder = lastEnder,
            raw = raw,
            codePoints = raw.codePointCount(0, raw.length),
            fallback = !hitByEnder,
        )
    }

    /**
     * 从 [end] 往前数第 [max] 个汉字起点：超长段截尾时新段的开头。
     * 段内汉字不足 [max] 个时返回 0（调用方只在超长时调，不会命中）。
     */
    private fun startOfTailByHanzi(text: String, end: Int, max: Int): Int {
        var i = end
        var n = 0
        while (i > 0) {
            val cp = Character.codePointBefore(text, i)
            val w = Character.charCount(cp)
            if (isHanzi(cp)) {
                n++
                if (n >= max) return i - w
            }
            i -= w
        }
        return 0
    }

    /** 汉字占「非空白字符」的一半以上才处理，避免整段英文／数字被送模型。 */
    private fun mostlyHanzi(text: String): Boolean {
        var total = 0
        var hanzi = 0
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (!Character.isWhitespace(cp)) {
                total++
                if (isHanzi(cp)) hanzi++
            }
            i += Character.charCount(cp)
        }
        return total > 0 && hanzi * 2 >= total
    }
}
