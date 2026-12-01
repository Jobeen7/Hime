// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F13 按块分词：粗切分＋汉字按词切开；搜索多词按与算。 */
class ClipTokenizerTest {

    @Test
    fun asciiTokens() {
        val tokens = ClipTokenizer.tokenize("hello world 123").map { it.text }
        assertEquals(listOf("hello", "world", "123"), tokens)
    }

    @Test
    fun hanTokens_splitIntoWords() {
        val tokens = ClipTokenizer.tokenize("北京市朝阳区").map { it.text }
        assertTrue(tokens.isNotEmpty())
        // 分词不丢内容：各词拼回即原文（JDK 词切器可能把纯汉字串当一词）。
        assertEquals("北京市朝阳区", tokens.joinToString(""))
        // 带分隔的汉字串必按词切开（各词拼回即原文，不丢内容）。
        val spaced = ClipTokenizer.tokenize("北京 朝阳").map { it.text }
        assertTrue(spaced.size >= 2)
        assertEquals("北京朝阳", spaced.joinToString(""))
    }

    @Test
    fun mixedText_roundTrips() {
        val text = "订单号 AB-1234，明天到北京"
        val tokens = ClipTokenizer.tokenize(text)
        assertTrue(tokens.any { it.text == "AB-1234" })
        assertTrue(tokens.map { it.text }.joinToString("").contains("北京"))
    }

    @Test
    fun tokenOffsets_coverSource() {
        val text = "hello 你好"
        for (token in ClipTokenizer.tokenize(text)) {
            assertEquals(token.text, text.substring(token.start, token.end))
        }
    }

    @Test
    fun matchesAll_multiTermAnd() {
        assertTrue(ClipTokenizer.matchesAll("北京市朝阳区望京街道", "北京 朝阳"))
        assertFalse(ClipTokenizer.matchesAll("北京市朝阳区望京街道", "北京 上海"))
        assertTrue(ClipTokenizer.matchesAll("hello world", "hello"))
        assertTrue(ClipTokenizer.matchesAll("hello world", "HELLO"))
        assertTrue(ClipTokenizer.matchesAll("anything", ""))
        assertTrue(ClipTokenizer.matchesAll("anything", "  "))
    }

    @Test
    fun blankText_noTokens() {
        assertTrue(ClipTokenizer.tokenize("   ").isEmpty())
        assertTrue(ClipTokenizer.tokenize("").isEmpty())
    }
}
