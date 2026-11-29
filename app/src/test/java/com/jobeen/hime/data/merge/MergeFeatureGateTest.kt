// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertFalse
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
}
