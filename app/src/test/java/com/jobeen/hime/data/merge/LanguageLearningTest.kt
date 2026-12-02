// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/**
 * LanguageLearning（学习条目模型）单测：窗口／只显示命中项／长度上限。
 * 测试词表按真实数据形态：中文词 → 英文义项（CC-CEDICT 的 key 是中文词）。
 */
class LanguageLearningTest {

    private val dict = mapOf(
        "你好" to listOf(GlossaryPack.Sense("hello; hi", 0, 0, 0)),
        "世界" to listOf(GlossaryPack.Sense("world", 0, 0, 0)),
        "学习" to listOf(
            GlossaryPack.Sense("learn; to study", 2, 0, 0),
            GlossaryPack.Sense("to research", 2, 0, 0),
        ),
    )

    private val lookup: (String) -> List<GlossaryPack.Sense> = { dict[it] ?: emptyList() }

    @Test
    fun entries_emptyCandidates() {
        assertTrue(LanguageLearning.entries(emptyList(), 0, true, lookup).isEmpty())
    }

    @Test
    fun entries_windowStartsAtHighlight() {
        val got = LanguageLearning.entries(
            listOf("你好", "世界", "学习", "你好", "世界", "学习", "你好", "世界"),
            2, true, lookup,
        )
        // 从高亮（下标 2）往后 6 个位置，最多 4 行。
        assertEquals(listOf("学习", "你好", "世界", "学习"), got.map { it.word })
        assertEquals(listOf(2, 3, 4, 5), got.map { it.candidateIndex })
        assertTrue(got[0].highlighted)
        assertFalse(got[1].highlighted)
    }

    @Test
    fun entries_highlightOutOfRangeStartsAtZero() {
        val got = LanguageLearning.entries(listOf("你好", "世界"), 9, true, lookup)
        assertEquals(listOf("你好", "世界"), got.map { it.word })
        assertFalse(got[0].highlighted)
    }

    @Test
    fun entries_hitsOnlySkipsUnmatched() {
        val got = LanguageLearning.entries(
            listOf("你好", "无匹配词", "世界"), 0, true, lookup,
        )
        assertEquals(listOf("你好", "世界"), got.map { it.word })
        assertEquals(listOf(0, 2), got.map { it.candidateIndex })
    }

    @Test
    fun entries_alwaysModeKeepsUnmatchedRow() {
        val got = LanguageLearning.entries(
            listOf("你好", "无匹配词", "世界"), 0, false, lookup,
        )
        assertEquals(3, got.size)
        assertEquals("无匹配词", got[1].word)
        assertEquals(null, got[1].definition)
        assertTrue(got[1].unmatched)
        assertFalse(got[0].unmatched)
    }

    @Test
    fun entries_definitionFormatted() {
        val got = LanguageLearning.entries(listOf("学习"), 0, true, lookup)
        assertEquals("v. learn; to study ｜ v. to research", got.single().definition)
    }

    @Test
    fun entries_longCandidateSkipped() {
        // 超过 8 字的候选不查（诗词整句之类），不占行。
        val got = LanguageLearning.entries(
            listOf("你好", "这是一个很长的候选词", "世界"), 0, true, lookup,
        )
        assertEquals(listOf("你好", "世界"), got.map { it.word })
    }

    @Test
    fun entries_emptyWordSkipped() {
        val got = LanguageLearning.entries(listOf("", "你好"), 0, true, lookup)
        assertEquals(listOf("你好"), got.map { it.word })
        assertEquals(1, got.single().candidateIndex)
    }

    @Test
    fun entries_maxFourRows() {
        val cands = List(6) { "你好" }
        val got = LanguageLearning.entries(cands, 0, true, lookup)
        assertEquals(4, got.size)
    }

    @Test
    fun entries_exactMatchOnly() {
        // 精确匹配：前缀/子串不命中，不虚构释义。
        val got = LanguageLearning.entries(listOf("你好吗"), 0, true, lookup)
        assertTrue(got.isEmpty())
        val got2 = LanguageLearning.entries(listOf("你好"), 0, true, lookup)
        assertEquals(1, got2.size)
    }

    @Test
    fun entries_senseCountLimits() {
        val got = LanguageLearning.entries(listOf("学习"), 0, true, 1, lookup)
        assertEquals("v. learn; to study", got.single().definition)
    }
}
