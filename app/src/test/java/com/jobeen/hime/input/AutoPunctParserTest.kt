// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 自动标点（E06）：段界命中／兜底触发／汉字门／超长截尾保头／拼装兜底。 */
class AutoPunctParserTest {

    private val enders = AutoPunctPrefs.DEFAULT_ENDERS
    private val minHanzi = AutoPunctPrefs.DEFAULT_MIN_HANZI
    private val maxHanzi = AutoPunctPrefs.DEFAULT_MAX_HANZI
    private val fallbackHanzi = AutoPunctPrefs.DEFAULT_FALLBACK_HANZI

    private fun find(before: String, justCommitted: String) =
        AutoPunctParser.findSegment(before, justCommitted, enders, minHanzi, maxHanzi, fallbackHanzi)

    @Test
    fun enderHit_simpleSentence() {
        val seg = find("你好世界。", "。")
        assertEquals("你好世界", seg?.text)
        assertEquals("", seg?.closers)
        assertEquals("。", seg?.lastEnder)
        assertEquals("你好世界。", seg?.raw)
        assertEquals(5, seg?.codePoints)
        assertFalse(seg?.fallback == true)
    }

    @Test
    fun enderHit_closersKeptAside() {
        val seg = find("你好世界。」", "」")
        assertEquals("你好世界", seg?.text)
        assertEquals("」", seg?.closers)
        assertEquals("。", seg?.lastEnder)
        assertEquals("你好世界。」", seg?.raw)
        assertEquals(6, seg?.codePoints)
        assertFalse(seg?.fallback == true)
    }

    @Test
    fun enderHit_onlyAfterPreviousBoundary() {
        val seg = find("今天天气很好。你好世界。", "。")
        assertEquals("你好世界", seg?.text)
        assertEquals("你好世界。", seg?.raw)
    }

    @Test
    fun enderHit_questionMarkEnder() {
        val seg = find("你吃饭了吗？", "？")
        assertEquals("你吃饭了吗", seg?.text)
        assertEquals("？", seg?.lastEnder)
    }

    @Test
    fun noEnder_shortReturnsNull() {
        assertNull(find("你好世界", "界"))
        assertNull(find("", "。"))
    }

    @Test
    fun tooShort_returnsNull() {
        assertNull(find("你。", "。"))
    }

    @Test
    fun mostlyEnglish_returnsNull() {
        assertNull(find("Hello world。", "。"))
    }

    @Test
    fun fallback_longNoPunctTriggers() {
        val before = "你".repeat(60)
        val seg = find(before, "你")
        assertTrue(seg?.fallback == true)
        assertEquals(before, seg?.text)
        assertEquals(before, seg?.raw)
    }

    @Test
    fun fallback_belowThresholdReturnsNull() {
        assertNull(find("你".repeat(59), "你"))
    }

    @Test
    fun maxHanzi_truncatesTailAndKeepsHeadOutOfRaw() {
        // 250 字超长句：只取尾部 200 字送模型，raw 只覆盖这 200 字 +
        // 句末标点，头部的 50 个「甲」不在 raw 里——改写删不掉它们。
        val before = "甲".repeat(50) + "你".repeat(200) + "。"
        val seg = find(before, "。")
        assertEquals("你".repeat(200), seg?.text)
        assertEquals("你".repeat(200) + "。", seg?.raw)
        assertEquals(201, seg?.codePoints)
    }

    @Test
    fun hanziCount_countsAstralPlane() {
        // U+20000（𠀀）在汉字区内，计 1；emoji 不计。
        assertEquals(1, AutoPunctParser.hanziCount("𠀀"))
        assertEquals(0, AutoPunctParser.hanziCount("😀"))
        assertEquals(3, AutoPunctParser.hanziCount("a你b好c世"))
    }

    @Test
    fun isTerminalPunct_coversFullAndHalfWidth() {
        assertTrue(AutoPunctParser.isTerminalPunct('。'))
        assertTrue(AutoPunctParser.isTerminalPunct('？'))
        assertTrue(AutoPunctParser.isTerminalPunct('!'))
        assertTrue(AutoPunctParser.isTerminalPunct('\n'))
        assertFalse(AutoPunctParser.isTerminalPunct('，'))
        assertFalse(AutoPunctParser.isTerminalPunct('a'))
    }

    private fun segment(lastEnder: String = "。", closers: String = "") =
        AutoPunctParser.Segment(
            text = "你好世界",
            closers = closers,
            lastEnder = lastEnder,
            raw = "你好世界。",
            codePoints = 5,
        )

    @Test
    fun assemble_appendsLastEnderWhenModelOmitsTerminal() {
        assertEquals("你好，世界。", AutoPunct.assemble(segment(), "你好，世界"))
    }

    @Test
    fun assemble_keepsModelTerminal() {
        assertEquals("你好，世界。", AutoPunct.assemble(segment(), "你好，世界。"))
    }

    @Test
    fun assemble_reappendsClosers() {
        assertEquals("你好，世界。」", AutoPunct.assemble(segment(closers = "」"), "你好，世界"))
    }

    @Test
    fun assemble_noLastEnderDefaultsToFullStop() {
        assertEquals("你好，世界。", AutoPunct.assemble(segment(lastEnder = ""), "你好，世界"))
    }

    @Test
    fun assemble_blankModelOutputReturnsNull() {
        assertNull(AutoPunct.assemble(segment(), "   "))
    }
}
