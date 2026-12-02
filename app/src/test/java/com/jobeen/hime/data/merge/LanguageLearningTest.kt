// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** LanguageLearning（学习条目模型）单测：窗口／只显示命中项／长度上限／大小写回落。 */
class LanguageLearningTest {

    private val dict = mapOf(
        "hello" to listOf(GlossaryPack.Sense("你好", 0, 0, 0)),
        "world" to listOf(GlossaryPack.Sense("世界", 1, 0, 0)),
        "study" to listOf(
            GlossaryPack.Sense("学习", 2, 0, 0),
            GlossaryPack.Sense("研究", 2, 0, 0),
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
            listOf("hello", "world", "study", "hello", "world", "study", "hello", "world"),
            2, true, lookup,
        )
        // 从高亮（下标 2）往后 6 个位置，最多 4 行。
        assertEquals(listOf("study", "hello", "world", "study"), got.map { it.word })
        assertEquals(listOf(2, 3, 4, 5), got.map { it.candidateIndex })
        assertTrue(got[0].highlighted)
        assertFalse(got[1].highlighted)
    }

    @Test
    fun entries_highlightOutOfRangeStartsAtZero() {
        val got = LanguageLearning.entries(listOf("hello", "world"), 9, true, lookup)
        assertEquals(listOf("hello", "world"), got.map { it.word })
        assertFalse(got[0].highlighted)
    }

    @Test
    fun entries_hitsOnlySkipsUnmatched() {
        val got = LanguageLearning.entries(
            listOf("hello", "nomatchword", "world"), 0, true, lookup,
        )
        assertEquals(listOf("hello", "world"), got.map { it.word })
        assertEquals(listOf(0, 2), got.map { it.candidateIndex })
    }

    @Test
    fun entries_alwaysModeKeepsUnmatchedRow() {
        val got = LanguageLearning.entries(
            listOf("hello", "nomatchword", "world"), 0, false, lookup,
        )
        assertEquals(3, got.size)
        assertEquals("nomatchword", got[1].word)
        assertEquals(null, got[1].definition)
        assertTrue(got[1].unmatched)
        assertFalse(got[0].unmatched)
    }

    @Test
    fun entries_definitionFormatted() {
        val got = LanguageLearning.entries(listOf("study"), 0, true, lookup)
        assertEquals("v. 学习 ｜ v. 研究", got.single().definition)
    }

    @Test
    fun entries_longCandidateSkipped() {
        // 超过 8 字的候选不查（诗词整句之类），不占行。
        val got = LanguageLearning.entries(
            listOf("hello", "averylongword", "world"), 0, true, lookup,
        )
        assertEquals(listOf("hello", "world"), got.map { it.word })
    }

    @Test
    fun entries_emptyWordSkipped() {
        val got = LanguageLearning.entries(listOf("", "hello"), 0, true, lookup)
        assertEquals(listOf("hello"), got.map { it.word })
        assertEquals(1, got.single().candidateIndex)
    }

    @Test
    fun entries_maxFourRows() {
        val cands = List(6) { "hello" }
        val got = LanguageLearning.entries(cands, 0, true, lookup)
        assertEquals(4, got.size)
    }

    @Test
    fun lookupExactOrLower_capitalizedFallsBack() {
        val got = LanguageLearning.lookupExactOrLower("Hello", lookup)
        assertEquals(1, got.size)
        assertEquals("你好", got.single().text)
    }

    @Test
    fun lookupExactOrLower_missStaysMiss() {
        assertTrue(LanguageLearning.lookupExactOrLower("NoSuchWord", lookup).isEmpty())
    }

    @Test
    fun entries_senseCountLimits() {
        val got = LanguageLearning.entries(listOf("study"), 0, true, 1, lookup)
        assertEquals("v. 学习", got.single().definition)
    }
}
