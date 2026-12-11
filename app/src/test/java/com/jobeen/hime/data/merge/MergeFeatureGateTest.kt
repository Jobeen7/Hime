// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 门控线程安全单测（A 审计修-2）：设置线程与输入进程并发启停不抛 CME。 */
class MergeFeatureGateTest {

    @After
    fun tearDown() {
        MergeFeatureGate.clearAll()
    }

    @Test
    fun concurrentToggle_noConcurrentModification() {
        val features = MergeFeatureGate.Feature.entries
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        try {
            val futures = (0 until 8).map { idx ->
                pool.submit {
                    start.await()
                    repeat(500) { n ->
                        val f = features[(idx + n) % features.size]
                        MergeFeatureGate.setEnabled(f, (n % 2) == 0)
                        MergeFeatureGate.isEnabled(f)
                        MergeFeatureGate.runIfEnabled(f, "def") { "real" }
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
        // 并发结束后仍可正常操作
        MergeFeatureGate.clearAll()
        assertFalse(MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.AI_ASSISTANT))
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.AI_ASSISTANT, true)
        assertTrue(MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.AI_ASSISTANT))
    }

    /** G4-P3-2：KDoc 称“异常一律隔离”——Error（OOM/StackOverflow）也须回默认值，不拖垮输入法进程。 */
    @Test
    fun runIfEnabled_error_returnsDefault() {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.CALCULATOR, true)
        assertEquals(
            "def",
            MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.CALCULATOR, "def") {
                throw OutOfMemoryError("boom")
            },
        )
        assertEquals(
            "def",
            MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.CALCULATOR, "def") {
                throw StackOverflowError("boom")
            },
        )
    }

    /** G4-P3-2：Exception 口径不变，仍回默认值。 */
    @Test
    fun runIfEnabled_exception_returnsDefault() {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.CALCULATOR, true)
        assertEquals(
            "def",
            MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.CALCULATOR, "def") {
                throw IllegalStateException("boom")
            },
        )
    }

    /** G4-P3-2：取消不是失败——与 consumeGuarded 同口径，CancellationException 必须重抛。 */
    @Test
    fun runIfEnabled_cancellationException_rethrown() {
        MergeFeatureGate.setEnabled(MergeFeatureGate.Feature.CALCULATOR, true)
        assertThrows(CancellationException::class.java) {
            MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.CALCULATOR, "def") {
                throw CancellationException("cancel")
            }
        }
    }

    @Test
    fun mergePrefsDefaultFor_gateKeys_matchPrefsDefaults() {
        // defaultFor 须覆盖全部有默认值的门控键，与各 Prefs.DEFAULT_ENABLED 同口径。
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_IDS_LOOKUP))
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_POETRY))
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_KB_SCREENSHOT))
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_CONTACTS_SUGGEST))
        assertEquals("true", MergePrefs.defaultFor(MergePrefs.KEY_CALCULATOR))
        assertEquals("false", MergePrefs.defaultFor(MergePrefs.KEY_T9_SPLIT_NUMBERS_RIGHT))
    }

    /** G4-P3-2：未开启时不执行块（Error 也不应被触发）。 */
    @Test
    fun runIfEnabled_disabled_neverRunsBlock() {
        MergeFeatureGate.clearAll()
        assertEquals(
            "def",
            MergeFeatureGate.runIfEnabled(MergeFeatureGate.Feature.CALCULATOR, "def") {
                throw OutOfMemoryError("must not run")
            },
        )
    }
}
