// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.perf

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SK-N5 守门测试：内存采样的诊断门控 + 5s 限速判定。
 *
 * 口径（决定书 SK-N5）：诊断开 → 切主题/开面板 → 采样；诊断关 →
 * 零采样调用；低频定时 5s 间隔、上限 1 次/5s，绝不高频轮询。
 * 先红后绿：shouldSampleMemory / MEMORY_SAMPLE_MIN_INTERVAL_MS
 * 是本批新增，旧代码上编译即红。
 *
 * 注：sampleMemory(context) 本身需真机 Context（ActivityManager），
 * JVM 单测测不到；此处测判定函数（门控 + 限速的唯一逻辑点），
 * 两个调用点（KeyboardWindowView 主题键分支、PerformancePanelView
 * 打开/循环）由 CI 编译 + 真机核实。
 */
class PerfMonitorMemorySampleTest {

    // 门控是跨测试类的静态状态：每个测试结束都复位，防止 gate-on 漏到别的测试类。
    @After
    fun tearDown() {
        PerfMonitor.resetForTest()
    }

    @Test
    fun gateOff_shouldSampleMemory_alwaysFalse() {
        PerfMonitor.resetForTest()
        assertFalse(PerfMonitor.shouldSampleMemory(1000L))
        assertFalse(PerfMonitor.shouldSampleMemory(100_000L))
    }

    @Test
    fun gateOn_firstCall_true_thenRateLimitedWithin5s() {
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        assertTrue(PerfMonitor.shouldSampleMemory(10_000L))
        assertFalse(PerfMonitor.shouldSampleMemory(10_001L))
        assertFalse(PerfMonitor.shouldSampleMemory(14_999L))
    }

    @Test
    fun gateOn_afterInterval_trueAgain() {
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        assertTrue(PerfMonitor.shouldSampleMemory(10_000L))
        assertTrue(
            PerfMonitor.shouldSampleMemory(
                10_000L + PerfMonitor.MEMORY_SAMPLE_MIN_INTERVAL_MS,
            ),
        )
    }

    @Test
    fun gateOff_afterOn_blocksAgain() {
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        assertTrue(PerfMonitor.shouldSampleMemory(10_000L))
        PerfMonitor.setDiagnosticEnabled(false)
        assertFalse(PerfMonitor.shouldSampleMemory(20_000L))
    }

    @Test
    fun resetForTest_clearsLastSampleStamp() {
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        assertTrue(PerfMonitor.shouldSampleMemory(10_000L))
        assertFalse(PerfMonitor.shouldSampleMemory(11_000L))
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
        assertTrue(PerfMonitor.shouldSampleMemory(11_000L))
    }
}
