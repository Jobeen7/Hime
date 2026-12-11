// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import com.jobeen.hime.testsupport.FakePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-1 词库自学习：开关与阈值（SmartLearningSettings）测试。
 * 先写失败测试（RED）再写实现；测试未在本地跑过，待 CI 验证。
 */
class SmartLearningSettingsTest {

    @Test
    fun defaults_learningOff_newWordOn_thresholdFive() {
        val s = SmartLearningSettings(FakePrefs())
        assertFalse(s.learningEnabled)
        assertFalse(s.corpusEnabled)
        // 新词自动入库默认开，但只在总开关开时才生效（易误读点）
        assertTrue(s.newWordEnabled)
        assertEquals(5, s.newWordThreshold)
        assertEquals(0L, s.lastLearningTime)
        assertEquals(0, s.lastImportedCount)
        assertEquals("", s.lastLearningDetail)
        assertEquals(0, s.learnedWordCount)
    }

    @Test
    fun toggles_roundTrip() {
        val prefs = FakePrefs()
        val s = SmartLearningSettings(prefs)
        s.learningEnabled = true
        s.corpusEnabled = true
        s.newWordEnabled = false
        val reread = SmartLearningSettings(prefs)
        assertTrue(reread.learningEnabled)
        assertTrue(reread.corpusEnabled)
        assertFalse(reread.newWordEnabled)
    }

    @Test
    fun noDeadPredictionKey_allSettingsToggled_writesNoWordPredictionKey() {
        // DUP-1 回归：死键 word_prediction_enabled 不得再被写入；
        // 生效的预测开关是 CandidateManager 的 prediction_enabled 键。
        val prefs = FakePrefs()
        val s = SmartLearningSettings(prefs)
        s.learningEnabled = true
        s.corpusEnabled = true
        s.newWordEnabled = false
        s.newWordThreshold = 10
        s.lastLearningTime = 1L
        s.lastImportedCount = 1
        s.lastLearningDetail = "x"
        s.learnedWordCount = 1
        assertFalse("word_prediction_enabled" in prefs.all)
    }

    @Test
    fun threshold_optionsRoundTrip_invalidFallsBackToFive() {
        val prefs = FakePrefs()
        val s = SmartLearningSettings(prefs)
        for (option in listOf(3, 5, 10, 20)) {
            s.newWordThreshold = option
            assertEquals(option, SmartLearningSettings(prefs).newWordThreshold)
        }
        s.newWordThreshold = 7
        assertEquals(5, s.newWordThreshold)
        s.newWordThreshold = 0
        assertEquals(5, s.newWordThreshold)
    }

    @Test
    fun statusFields_roundTrip() {
        val prefs = FakePrefs()
        val s = SmartLearningSettings(prefs)
        s.lastLearningTime = 1_700_000_000_000L
        s.lastImportedCount = 12
        s.lastLearningDetail = "聚合 30 条，导入 2 条"
        s.learnedWordCount = 2
        val reread = SmartLearningSettings(prefs)
        assertEquals(1_700_000_000_000L, reread.lastLearningTime)
        assertEquals(12, reread.lastImportedCount)
        assertEquals("聚合 30 条，导入 2 条", reread.lastLearningDetail)
        assertEquals(2, reread.learnedWordCount)
    }
}
