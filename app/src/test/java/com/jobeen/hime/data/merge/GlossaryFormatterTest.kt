// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

/** GlossaryFormatter 单测：词性／标签／量词注／多义项分隔／截断。 */
class GlossaryFormatterTest {

    private fun sense(text: String, pos: Int = 0, l1: Int = 0, l2: Int = 0) =
        GlossaryPack.Sense(text, pos, l1, l2)

    @Test
    fun format_emptyReturnsNull() {
        assertNull(GlossaryFormatter.format(emptyList(), 2, 9999))
    }

    @Test
    fun format_posPrefix() {
        val out = GlossaryFormatter.format(listOf(sense("apple", 1)), 2, 9999)
        assertEquals("n. apple", out)
    }

    @Test
    fun format_noPosWhenZero() {
        val out = GlossaryFormatter.format(listOf(sense("hello", 0)), 2, 9999)
        assertEquals("hello", out)
    }

    @Test
    fun format_multipleSensesJoined() {
        val out = GlossaryFormatter.format(
            listOf(sense("hello", 0), sense("hi", 9)),
            2, 9999,
        )
        assertEquals("hello ｜ interj. hi", out)
    }

    @Test
    fun format_maxSensesLimits() {
        val out = GlossaryFormatter.format(
            listOf(sense("一", 0), sense("二", 0), sense("三", 0)),
            1, 9999,
        )
        assertEquals("一", out)
    }

    @Test
    fun format_styleLabelShown() {
        // label id 2 = 口语（语体），缺省显示。
        val out = GlossaryFormatter.format(listOf(sense("chap", 1, 2)), 2, 9999)
        assertEquals("n. （口语）chap", out)
    }

    @Test
    fun format_domainLabelHiddenByDefault() {
        // label id 16 = 计算机（领域），缺省不显示。
        val out = GlossaryFormatter.format(listOf(sense("cache", 1, 16)), 2, 9999)
        assertEquals("n. cache", out)
        val shown = GlossaryFormatter.format(
            listOf(sense("cache", 1, 16)), 2, 9999,
            GlossaryFormatter.Options(showDomain = true),
        )
        assertEquals("n. （计算机）cache", shown)
    }

    @Test
    fun format_classifierNoteStrippedWhenDisabled() {
        val out = GlossaryFormatter.format(
            listOf(sense("一个〔CL: 个〕", 0)), 2, 9999,
            GlossaryFormatter.Options(showCl = false),
        )
        assertEquals("一个", out)
        val kept = GlossaryFormatter.format(listOf(sense("一个〔CL: 个〕", 0)), 2, 9999)
        assertEquals("一个〔CL: 个〕", kept)
    }

    @Test
    fun format_truncatesWithEllipsis() {
        val out = GlossaryFormatter.format(listOf(sense("abcdefghij", 0)), 1, 5)
        assertEquals("abcd…", out)
    }

    @Test
    fun format_collapsesSpaces() {
        val out = GlossaryFormatter.format(listOf(sense("a  b   c", 0)), 1, 9999)
        assertEquals("a b c", out)
    }

    @Test
    fun format_furiganaPassthroughForEnglish() {
        // 英文释义不含 `|`：原样直通。
        val out = GlossaryFormatter.format(listOf(sense("to study", 2)), 1, 9999)
        assertEquals("v. to study", out)
    }

    @Test
    fun format_furiganaRendersKanjiReading() {
        // `|` 分支是日语格式，英文包不触发；钉住行为以防回归。
        val out = GlossaryFormatter.format(listOf(sense("開発する|かいはつする", 2)), 1, 9999)
        assertEquals("v. 開発(かいはつ)する", out)
    }

    @Test
    fun format_posHiddenWhenDisabled() {
        val out = GlossaryFormatter.format(
            listOf(sense("apple", 1)), 2, 9999,
            GlossaryFormatter.Options(showPos = false),
        )
        assertEquals("apple", out)
    }
}
