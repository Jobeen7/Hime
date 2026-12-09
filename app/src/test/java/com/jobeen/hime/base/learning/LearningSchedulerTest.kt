// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-1 词库自学习：后台调度纯判定（LearningScheduler）测试。
 * 先写失败测试（RED）再写实现；测试未在本地跑过，待 CI 验证。
 * 调度本身（JobScheduler）是 Android 框架行为，不进 JVM 单测；
 * 此处只测可纯化的判定：JOB_ID 不冲突、空闲门、总开关门。
 */
class LearningSchedulerTest {

    @Test
    fun jobId_doesNotCollideWithPeriodicSync() {
        assertNotEquals(0x5EED, LearningScheduler.JOB_ID)
    }

    @Test
    fun shouldDeploy_noRecentCommit_allows() {
        assertTrue(LearningScheduler.shouldDeploy(lastCommitAtMs = 0L, nowMs = 1_700_000_000_000L))
    }

    @Test
    fun shouldDeploy_recentCommit_blocks() {
        val now = 1_700_000_000_000L
        assertFalse(LearningScheduler.shouldDeploy(now - 30_000L, now))
        assertFalse(LearningScheduler.shouldDeploy(now - 59_999L, now))
    }

    @Test
    fun shouldDeploy_idle60s_allows() {
        val now = 1_700_000_000_000L
        assertTrue(LearningScheduler.shouldDeploy(now - 60_000L, now))
        assertTrue(LearningScheduler.shouldDeploy(now - 3600_000L, now))
    }

    @Test
    fun shouldRun_disabledSkips() {
        assertFalse(LearningScheduler.shouldRun(learningEnabled = false))
        assertTrue(LearningScheduler.shouldRun(learningEnabled = true))
    }

    @Test
    fun interval_isSixHours() {
        assertEquals(6L * 3600_000L, LearningScheduler.INTERVAL_MS)
    }
}
