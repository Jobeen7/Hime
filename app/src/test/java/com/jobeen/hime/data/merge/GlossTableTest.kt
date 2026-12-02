// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class GlossTableTest {
    @Test fun lookupExactOnly() {
        val table = GlossTable.fromTsv("你好\tnei5 hou2 · hello\n唔该\tm4 goi1 · thank you\n")
        assertEquals("nei5 hou2 · hello", table.lookup("你好")?.text)
        assertEquals("m4 goi1 · thank you", table.lookup("唔该")?.text)
        assertNull(table.lookup("你好吗"))
        assertNull(table.lookup("你"))
        assertNull(table.lookup(""))
        assertNull(table.lookup("  "))
        assertEquals("nei5 hou2 · hello", table.lookup("  你好  ")?.text)
    }
    @Test fun parseSkipsMalformedAndComments() {
        val table = GlossTable.fromTsv("# comment\n\nnontabline\n\tno-term\nterm\t\nok\tfine\nok\tsecond\n")
        assertEquals(1, table.size)
        assertEquals("fine", table.lookup("ok")?.text)
    }
    @Test fun prefixMarkers() {
        val approx = GlossTable.fromTsv("会\t~meet\n")
        assertEquals("meet", approx.lookup("会")?.text)
        assertTrue(approx.lookup("会")?.approximate == true)
        assertFalse(approx.lookup("会")?.phrase == true)
        val phrase = GlossTable.fromTsv("很有道理\t+that makes sense\n")
        assertEquals("that makes sense", phrase.lookup("很有道理")?.text)
        assertTrue(phrase.lookup("很有道理")?.phrase == true)
    }
    @Test fun seedTableCoversCommonWords() {
        val table = JyutpingGlossSeed.table
        assertTrue(table.size >= 20)
        assertEquals("nei5 hou2 · hello", JyutpingGlossSeed.lookup("你好")?.text)
        assertEquals("m4 goi1 · thank you; excuse me", JyutpingGlossSeed.lookup("唔该")?.text)
        assertEquals("sik6 faan6 · eat a meal", JyutpingGlossSeed.lookup("食饭")?.text)
        assertNull(JyutpingGlossSeed.lookup("不存在的词"))
    }
}
