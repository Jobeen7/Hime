// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SentenceLearnerTest {

    private val dayMs = 24L * 60 * 60 * 1000
    private val t0 = 1_700_000_000_000L

    @Test fun suggestsAfterThreeTimesInSevenDays() {
        val learner = SentenceLearner()
        assertTrue(learner.record("你好世界", t0, false, true))
        learner.record("你好世界", t0 + dayMs, false, true)
        assertTrue(learner.suggestions(t0 + dayMs).isEmpty())
        learner.record("你好世界", t0 + 2 * dayMs, false, true)
        assertEquals(listOf("你好世界"), learner.suggestions(t0 + 2 * dayMs))
    }

    @Test fun disabledOrPasswordNeverRecords() {
        val learner = SentenceLearner()
        assertFalse(learner.record("你好", t0, false, false))
        assertFalse(learner.record("你好", t0, true, true))
        assertFalse(learner.record("   ", t0, false, true))
        assertTrue(learner.suggestions(t0).isEmpty())
    }

    @Test fun expiredRecordsDoNotCount() {
        val learner = SentenceLearner()
        learner.record("你好", t0, false, true)
        learner.record("你好", t0 + dayMs, false, true)
        // 两次旧记录过期（第 1 次距第 8 天已满 7 天），再记 1 次仍不满 3 次。
        learner.record("你好", t0 + 8 * dayMs, false, true)
        assertTrue(learner.suggestions(t0 + 8 * dayMs).isEmpty())
        assertEquals(1, learner.countInWindow("你好", t0 + 8 * dayMs))
    }

    @Test fun suggestionsOrderByCountThenRecency() {
        val learner = SentenceLearner()
        repeat(3) { learner.record("甲", t0 + it * 1000, false, true) }
        repeat(4) { learner.record("乙", t0 + it * 1000, false, true) }
        assertEquals(listOf("乙", "甲"), learner.suggestions(t0 + 10_000))
    }

    @Test fun snapshotRestoreRoundTrip() {
        val learner = SentenceLearner()
        repeat(3) { learner.record("你好世界", t0 + it * 1000, false, true) }
        val encoded = SentenceLearnStore.encode(learner.snapshot())
        val restored = SentenceLearner()
        restored.restore(SentenceLearnStore.decode(encoded))
        assertEquals(listOf("你好世界"), restored.suggestions(t0 + 10_000))
    }

    @Test fun storeEscapesSentence() {
        val entries = mapOf("a,b=c\\d" to listOf(t0, t0 + 1, t0 + 2))
        assertEquals(entries, SentenceLearnStore.decode(SentenceLearnStore.encode(entries)))
        assertTrue(SentenceLearnStore.decode("坏,=1,差=x").isEmpty())
    }
}
