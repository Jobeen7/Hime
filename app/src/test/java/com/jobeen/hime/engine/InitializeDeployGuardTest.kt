// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.engine

import com.jobeen.hime.data.manager.EngineDeployState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * initialize 作业的部署位抢占（S15）：作业体内先抢占、抢不到就
 * 直接丢弃本次作业、不置位、不堵队列；空闲时抢占、执行、finally
 * 释放。initialize() 本体要 Context + native daemon，JVM 测不了
 * 端到端；此处钉的是作业体实际调用的抢占函数
 * [runInitializeDeployGuarded]（接线是代码自审项：作业体只调本
 * 函数，不再调已废弃的 setRunning）。
 */
class InitializeDeployGuardTest {

    @Test
    fun droppedWhenDeployRunning() = runBlocking {
        // 模拟在途部署：先抢到部署位。
        assertTrue(EngineDeployState.tryAcquireRunning())
        try {
            var ran = false
            // 抢不到须立即返回（不挂起等锁）：withTimeout 是护栏，
            // 若将来有人把抢占改成等锁，本用例会超时失败。
            withTimeout(5_000) {
                runInitializeDeployGuarded { ran = true }
            }
            assertFalse("busy: work must not run", ran)
            assertTrue(
                "busy: flag must stay held by the in-flight deploy",
                EngineDeployState.isRunning(),
            )
        } finally {
            EngineDeployState.releaseRunning()
        }
    }

    @Test
    fun runsWhenIdleAndReleases() = runBlocking {
        assertFalse(EngineDeployState.isRunning())
        var ran = false
        var heldDuringWork = false
        try {
            runInitializeDeployGuarded {
                ran = true
                heldDuringWork = EngineDeployState.isRunning()
            }
        } finally {
            // 正常路径 finally 已释放；失败时强制复位，防毒化其它用例。
            EngineDeployState.releaseRunning()
        }
        assertTrue("idle: work must run", ran)
        assertTrue("idle: flag must be held during work", heldDuringWork)
        assertFalse(
            "idle: flag must be released after work",
            EngineDeployState.isRunning(),
        )
    }

    @Test
    fun releasesWhenWorkThrows() {
        assertFalse(EngineDeployState.isRunning())
        try {
            assertThrows(IllegalStateException::class.java) {
                runBlocking {
                    runInitializeDeployGuarded { throw IllegalStateException("boom") }
                }
            }
            assertFalse(
                "throw: flag must be released by finally",
                EngineDeployState.isRunning(),
            )
        } finally {
            EngineDeployState.releaseRunning()
        }
    }
}
