// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class CandidateDictTest {
    @Test fun detailUnicode() {
        val d = CandidateDict.detailFor("汉", listOf("han4"), "氵", 5, "icwg")!!
        assertEquals("U+6C49", d.unicodeHex)
        assertEquals(listOf("han4"), d.readings)
        assertNull(CandidateDict.detailFor("  "))
        assertTrue(CandidateDict.emojiCollapsed(true))
        assertFalse(CandidateDict.emojiCollapsed(false))
    }
    @Test fun parseAndRollback() {
        val ok = CandidateDict.parse("你好 100\n世界 50", CandidateDict.Source.PLAIN)!!
        assertEquals(2, ok.size)
        assertEquals(1, CandidateDict.parse("你好", CandidateDict.Source.COMPACT)!![0].weight)
        // 止血：坏行跳过计数，不再整批 null
        val withBad = CandidateDict.parseWithSkipped("你好 100\n坏行 abc", CandidateDict.Source.PLAIN)
        assertEquals(1, withBad.entries.size)
        assertEquals(1, withBad.skipped)
        assertEquals(1, CandidateDict.parse("你好 100\n词三个字多 10 20", CandidateDict.Source.STRICT)?.size)
    }
    @Test fun serializeRoundTrip() {
        val text = CandidateDict.serialize(listOf(CandidateDict.Entry("世界", 5), CandidateDict.Entry("你好", 99), CandidateDict.Entry("你好", 10), CandidateDict.Entry("  ", 1)))
        // 同词取最大权重、词典序、空词丢弃
        assertEquals("世界 5\n你好 99", text)
        // 写盘文本可被 PLAIN 解析往返
        val back = CandidateDict.parse(text, CandidateDict.Source.PLAIN)!!
        assertEquals(2, back.size)
        assertEquals(99, back.first { it.word == "你好" }.weight)
    }
    @Test fun mergeDedupMax() {
        val merged = CandidateDict.importTransactional(listOf(CandidateDict.Entry("你好", 10)), listOf(CandidateDict.Entry("你好", 99), CandidateDict.Entry("世界", 5)))
        assertEquals(2, merged.size)
        assertEquals(99, merged.first { it.word == "你好" }.weight)
    }
}
