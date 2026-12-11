// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.manager.DeployKeyGate
import com.jobeen.hime.data.manager.EngineDeployState
import com.jobeen.hime.data.manager.awaitSchemasReady
import com.jobeen.hime.data.manager.isDeployWindow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 引擎部署状态与方案表就绪轮询的纯逻辑部分。
 * 旧目录切换状态机（DirSwitchMonitor/Outcome/ResumePolicy）已随
 * 多目录改写退场，其用例一并删除。
 */
class EngineDeployStateTest {

    @Test
    fun deployState_flagRoundTrip() {
        EngineDeployState.releaseRunning()
        assertFalse(EngineDeployState.isRunning())
        assertTrue(EngineDeployState.tryAcquireRunning())
        assertTrue(EngineDeployState.isRunning())
        assertTrue(EngineDeployState.running.value)
        EngineDeployState.releaseRunning()
        assertFalse(EngineDeployState.isRunning())
    }

    @Test
    fun deployKeyGate_dropsWhenRunning() {
        try {
            assertTrue(EngineDeployState.tryAcquireRunning())
            EngineDeployState.releaseOrphanRunning()
            assertTrue(DeployKeyGate.shouldDrop())
        } finally {
            EngineDeployState.releaseRunning()
        }
    }

    @Test
    fun deployKeyGate_dropsWhenOrphan() {
        try {
            EngineDeployState.releaseRunning()
            EngineDeployState.tryAcquireOrphanRunning()
            assertTrue(DeployKeyGate.shouldDrop())
        } finally {
            EngineDeployState.releaseOrphanRunning()
        }
    }

    @Test
    fun deployKeyGate_passesWhenIdle() {
        try {
            EngineDeployState.releaseRunning()
            EngineDeployState.releaseOrphanRunning()
            assertFalse(DeployKeyGate.shouldDrop())
        } finally {
            EngineDeployState.releaseRunning()
            EngineDeployState.releaseOrphanRunning()
        }
    }

    @Test
    fun deployWindow_truthTable() {
        try {
            EngineDeployState.releaseRunning()
            EngineDeployState.releaseOrphanRunning()
            assertFalse(isDeployWindow())
            assertTrue(EngineDeployState.tryAcquireRunning())
            assertTrue(isDeployWindow())
            EngineDeployState.releaseRunning()
            EngineDeployState.tryAcquireOrphanRunning()
            assertTrue(isDeployWindow())
            assertTrue(EngineDeployState.tryAcquireRunning())
            assertTrue(isDeployWindow())
        } finally {
            EngineDeployState.releaseRunning()
            EngineDeployState.releaseOrphanRunning()
        }
    }

    /**
     * JVM 单测用单调时钟：System.nanoTime，不碰未 mock 的
     * android.os.SystemClock（直接调会抛 “not mocked”）。
     * 生产默认仍走 SystemClock.elapsedRealtime（D-L6），不退回墙钟。
     */
    private fun fakeMonotonicClock(): () -> Long = { System.nanoTime() / 1_000_000L }

    @Test
    fun awaitReady_returnsTrueImmediately() = runBlocking {
        assertTrue(
            awaitSchemasReady(
                poll = { true },
                timeoutMs = 1000L,
                intervalMs = 10L,
                nowMs = fakeMonotonicClock(),
            )
        )
    }

    @Test
    fun awaitReady_returnsTrueWhenPollTurnsTrue() = runBlocking {
        var calls = 0
        val ready = awaitSchemasReady(
            poll = { ++calls >= 3 },
            timeoutMs = 1000L,
            intervalMs = 10L,
            nowMs = fakeMonotonicClock(),
        )
        assertTrue(ready)
        assertEquals(3, calls)
    }

    @Test
    fun awaitReady_returnsFalseOnTimeout() = runBlocking {
        assertFalse(
            awaitSchemasReady(
                poll = { false },
                timeoutMs = 50L,
                intervalMs = 10L,
                nowMs = fakeMonotonicClock(),
            )
        )
    }

    @Test
    fun awaitReady_pollExceptionCountsAsNotReady() = runBlocking {
        var calls = 0
        val ready = awaitSchemasReady(
            poll = {
                calls++
                if (calls < 3) throw IllegalStateException("engine busy") else true
            },
            timeoutMs = 1000L,
            intervalMs = 10L,
            nowMs = fakeMonotonicClock(),
        )
        assertTrue(ready)
        assertEquals(3, calls)
    }
}
