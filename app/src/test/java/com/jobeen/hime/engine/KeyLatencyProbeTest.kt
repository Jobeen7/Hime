package com.jobeen.hime.engine

import com.jobeen.hime.skin.perf.PerfMonitor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * §3.1-12 延迟探针单测（TDD 先行：本地内存不足，Gradle 未执行，
 * 以下测试已写、未跑，不许写成已通过）。
 *
 * 假时钟：KeyLatencyProbe.clockMs 可替换；门控用 PerfMonitor
 * setDiagnosticEnabled（JVM 单测里看门狗工厂触 Looper 抛 stub，
 * 被 runCatching 兜成 null，不影响测试）；PerfMonitor.resetForTest
 * 清聚合与门控，隔离各例。
 */
class KeyLatencyProbeTest {

    private var fakeNow = 10_000L

    @Before
    fun setUp() {
        fakeNow = 10_000L
        KeyLatencyProbe.resetForTest()
        KeyLatencyProbe.clockMs = { fakeNow }
        KeySpeculationMeter.take()
        PerfMonitor.resetForTest()
        PerfMonitor.setDiagnosticEnabled(true)
    }

    @After
    fun tearDown() {
        KeyLatencyProbe.resetForTest()
        KeySpeculationMeter.take()
        PerfMonitor.resetForTest()
    }

    private fun aggregate() = PerfMonitor.aggregates()[PerfMonitor.Event.KEY_SPECULATION]

    @Test
    fun postedWithoutStartedReturnsNull() {
        assertNull(KeyLatencyProbe.posted())
        assertNull(aggregate())
    }

    @Test
    fun hitSampleRecordsLatencyAndSpec() {
        KeyLatencyProbe.started()
        fakeNow += 23L
        KeySpeculationMeter.record("hit")
        val sample = KeyLatencyProbe.posted()
        assertEquals(KeyLatencyProbe.Sample(23L, "hit"), sample)
        // 读走即复位：Meter 已回到 none，不会把本次 hit 算到下一次
        assertEquals("none", KeySpeculationMeter.take())
        val agg = aggregate()
        assertEquals(1L, agg?.count)
        assertEquals(23.0, agg?.avg ?: -1.0, 0.001)
        assertEquals(23L, agg?.max)
    }

    @Test
    fun missAndNonePassThrough() {
        KeyLatencyProbe.started()
        fakeNow += 40L
        KeySpeculationMeter.record("miss")
        assertEquals(KeyLatencyProbe.Sample(40L, "miss"), KeyLatencyProbe.posted())

        KeyLatencyProbe.started()
        fakeNow += 15L
        // 无先算：Meter 本就是 none
        assertEquals(KeyLatencyProbe.Sample(15L, "none"), KeyLatencyProbe.posted())
        assertEquals(2L, aggregate()?.count)
    }

    @Test
    fun secondPostedWithoutStartedReturnsNull() {
        KeyLatencyProbe.started()
        fakeNow += 10L
        assertTrue(KeyLatencyProbe.posted() != null)
        // 布防已消耗一次：第二次不产样本
        assertNull(KeyLatencyProbe.posted())
        assertEquals(1L, aggregate()?.count)
    }

    @Test
    fun staleSampleBeyondWindowDropped() {
        KeyLatencyProbe.started()
        fakeNow += KeyLatencyProbe.MAX_AGE_MS + 1L
        KeySpeculationMeter.record("hit")
        assertNull(KeyLatencyProbe.posted())
        assertNull(aggregate())
    }

    @Test
    fun staleSampleDrainsMeter() {
        // F9：超配对窗口丢弃时也排空 Meter，否则残留的 hit 会被下一键错标。
        KeyLatencyProbe.started()
        fakeNow += KeyLatencyProbe.MAX_AGE_MS + 1L
        KeySpeculationMeter.record("hit")
        assertNull(KeyLatencyProbe.posted())
        assertNull(aggregate())
        assertEquals("none", KeySpeculationMeter.take())
    }

    @Test
    fun gateOffPostedDrainsMeter() {
        // F9：门控中途关闭导致丢弃时同样排空 Meter（与 stale 路径同口径）。
        KeyLatencyProbe.started()
        fakeNow += 30L
        KeySpeculationMeter.record("hit")
        PerfMonitor.setDiagnosticEnabled(false)
        assertNull(KeyLatencyProbe.posted())
        assertNull(aggregate())
        assertEquals("none", KeySpeculationMeter.take())
    }

    @Test
    fun sampleAtWindowBoundaryKept() {
        KeyLatencyProbe.started()
        fakeNow += KeyLatencyProbe.MAX_AGE_MS
        assertEquals(
            KeyLatencyProbe.Sample(KeyLatencyProbe.MAX_AGE_MS, "none"),
            KeyLatencyProbe.posted(),
        )
        assertEquals(1L, aggregate()?.count)
    }

    @Test
    fun gateOffIsNoop() {
        PerfMonitor.setDiagnosticEnabled(false)
        KeyLatencyProbe.started()
        fakeNow += 30L
        KeySpeculationMeter.record("hit")
        assertNull(KeyLatencyProbe.posted())
        assertNull(aggregate())
    }

    @Test
    fun hitRateFormula() {
        assertEquals(0.6, KeyLatencyProbe.hitRate(6L, 4L), 0.001)
        assertEquals(0.0, KeyLatencyProbe.hitRate(0L, 0L), 0.001)
        assertEquals(0.0, KeyLatencyProbe.hitRate(0L, 5L), 0.001)
        assertEquals(1.0, KeyLatencyProbe.hitRate(5L, 0L), 0.001)
    }
}
