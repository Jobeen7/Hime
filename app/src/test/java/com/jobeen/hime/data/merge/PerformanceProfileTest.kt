// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C15 性能设置页：档位／分档／开销估算的纯模型回归。 */
class PerformanceProfileTest {

    private val allOn = PerformanceSettings(
        decoration = true, ripple = true, speechIdleMinutes = 0,
        sound = true, vibration = true, prediction = true, rerank = true, typingStats = true,
    )

    @Test fun presetScores() {
        assertEquals(0, PerformanceProfile.score(PerformanceProfile.presets.getValue(PerformanceTier.LOW)))
        assertEquals(38, PerformanceProfile.score(PerformanceProfile.presets.getValue(PerformanceTier.MEDIUM)))
        assertEquals(100, PerformanceProfile.score(PerformanceProfile.presets.getValue(PerformanceTier.HIGH)))
    }

    @Test fun matchingPresetAndCustom() {
        assertEquals(
            PerformanceTier.MEDIUM,
            PerformanceProfile.matching(PerformanceProfile.presets.getValue(PerformanceTier.MEDIUM)),
        )
        assertEquals(
            PerformanceTier.LOW,
            PerformanceProfile.matching(PerformanceProfile.presets.getValue(PerformanceTier.LOW)),
        )
        // 中配核心值 + 打字统计开着 = 自定义（中配要关统计）。
        val mediumPlusStats = PerformanceProfile.presets.getValue(PerformanceTier.MEDIUM)
            .copy(typingStats = true)
        assertNull(PerformanceProfile.matching(mediumPlusStats))
        // 高配不管后五项：全开也是高配。
        assertEquals(PerformanceTier.HIGH, PerformanceProfile.matching(allOn))
        // 核心三项对不上任何一档 = 自定义。
        assertNull(PerformanceProfile.matching(allOn.copy(speechIdleMinutes = 10)))
    }

    @Test fun appliedTurnsOffOnly() {
        // 中配：只关打字统计，其余照旧。
        val medium = PerformanceProfile.applied(allOn, PerformanceTier.MEDIUM)
        assertEquals(false, medium.typingStats)
        assertEquals(true, medium.sound)
        assertEquals(true, medium.prediction)
        assertEquals(true, medium.decoration)
        assertEquals(false, medium.ripple)
        assertEquals(5, medium.speechIdleMinutes)
        // 低配：后五项全关，核心三项按低配。
        val low = PerformanceProfile.applied(allOn, PerformanceTier.LOW)
        assertEquals(false, low.sound)
        assertEquals(false, low.vibration)
        assertEquals(false, low.prediction)
        assertEquals(false, low.rerank)
        assertEquals(false, low.typingStats)
        assertEquals(false, low.decoration)
        assertEquals(1, low.speechIdleMinutes)
        // 高配：后五项不动（已关的 stays 关，不替用户打开）。
        val high = PerformanceProfile.applied(allOn.copy(sound = false), PerformanceTier.HIGH)
        assertEquals(false, high.sound)
        assertEquals(true, high.decoration)
        assertEquals(true, high.ripple)
        assertEquals(0, high.speechIdleMinutes)
    }

    @Test fun idleLevelIndex() {
        assertEquals(5, PerformanceProfile.idleLevelIndex(0))
        assertEquals(0, PerformanceProfile.idleLevelIndex(1))
        assertEquals(1, PerformanceProfile.idleLevelIndex(7))
        assertEquals(1, PerformanceProfile.idleLevelIndex(4))
        assertEquals(2, PerformanceProfile.idleLevelIndex(10))
    }

    @Test fun isAutoNeedsMatchingTier() {
        val medium = PerformanceProfile.presets.getValue(PerformanceTier.MEDIUM)
        assertTrue(PerformanceProfile.isAuto(true, medium, PerformanceTier.MEDIUM))
        assertTrue(!PerformanceProfile.isAuto(true, medium, PerformanceTier.LOW))
        assertTrue(!PerformanceProfile.isAuto(false, medium, PerformanceTier.MEDIUM))
        assertTrue(!PerformanceProfile.isAuto(true, medium.copy(typingStats = true), PerformanceTier.MEDIUM))
    }

    // ---- 分档 ----

    private fun caps(cores: Int = 8, memoryGb: Long = 8, lowRam: Boolean? = false, maxCpuKHz: Long? = 3_000_000,
        cpu: CpuMeasurement? = null) = DeviceCapabilities(
        processors = cores,
        totalMemoryBytes = memoryGb * PerformanceTiers.GIB,
        maxCpuKHz = maxCpuKHz,
        lowRam = lowRam,
        cpu = cpu,
    )

    @Test fun classifyLowMemory() {
        val verdict = PerformanceTiers.explain(caps(memoryGb = 3))
        assertEquals(PerformanceTier.LOW, verdict.tier)
        assertEquals(PerformanceTiers.Limit.MEMORY, verdict.limit)
    }

    @Test fun classifyUnmeasuredCapsAtMedium() {
        // 8 GB、没测过：最多中配。
        val verdict = PerformanceTiers.explain(caps(memoryGb = 8))
        assertEquals(PerformanceTier.MEDIUM, verdict.tier)
        assertEquals(PerformanceTiers.Limit.UNMEASURED, verdict.limit)
        // 6 GB、没测过：同样最多中配。
        assertEquals(PerformanceTier.MEDIUM, PerformanceTiers.explain(caps(memoryGb = 6)).tier)
        // 低主频 + 没测过：直接低配。
        assertEquals(
            PerformanceTier.LOW,
            PerformanceTiers.explain(caps(memoryGb = 8, maxCpuKHz = 1_500_000)).tier,
        )
    }

    @Test fun classifyUnknownWhenUnreadable() {
        assertEquals(PerformanceTier.LOW, PerformanceTiers.explain(caps(lowRam = true)).tier)
        assertEquals(
            PerformanceTiers.Limit.UNKNOWN,
            PerformanceTiers.explain(caps(lowRam = true)).limit,
        )
        assertEquals(
            PerformanceTier.LOW,
            PerformanceTiers.explain(caps().copy(totalMemoryBytes = null)).tier,
        )
    }

    @Test fun classifyFewCoresIsLow() {
        assertEquals(PerformanceTier.LOW, PerformanceTiers.explain(caps(cores = 2)).tier)
    }

    @Test fun cpuTierMapping() {
        // 版本对不上按未测算。
        assertNull(PerformanceTiers.cpuTier(CpuMeasurement(400_000_000, 400_000_000, 999)))
        // 慢到低配线：低配。
        assertEquals(
            PerformanceTier.LOW,
            PerformanceTiers.cpuTier(CpuMeasurement(900_000_000, 400_000_000, CpuBenchmark.VERSION)),
        )
        assertEquals(
            PerformanceTier.LOW,
            PerformanceTiers.cpuTier(CpuMeasurement(400_000_000, 900_000_000, CpuBenchmark.VERSION)),
        )
        // 两项都在低配线内：中配（高配线未定，实测最高中配）。
        assertEquals(
            PerformanceTier.MEDIUM,
            PerformanceTiers.cpuTier(CpuMeasurement(400_000_000, 400_000_000, CpuBenchmark.VERSION)),
        )
        // 实测慢 + 8 GB：算力决定，低配。
        val verdict = PerformanceTiers.explain(
            caps(cpu = CpuMeasurement(900_000_000, 900_000_000, CpuBenchmark.VERSION)),
        )
        assertEquals(PerformanceTier.LOW, verdict.tier)
        assertEquals(PerformanceTiers.Limit.CPU, verdict.limit)
    }

    // ---- 开销估算 ----

    @Test fun everyItemHasEstimatedCost() {
        for (item in PerformanceCosts.Item.entries) {
            val cost = PerformanceCosts.costs[item]
            assertTrue("missing cost for $item", cost != null)
            assertTrue("cost for $item must be marked estimated", cost!!.estimated)
        }
    }

    @Test fun costDescribeIsHonest() {
        val text = PerformanceCosts.describe(PerformanceCosts.costs.getValue(PerformanceCosts.Item.PREDICTION))
        assertEquals(R.string.perf_cost_line, text!!.template)
        assertEquals(
            listOf(PerformanceCosts.CostPart.PerKey(1.5), PerformanceCosts.CostPart.Memory(8.0)),
            text.parts,
        )
        // 常驻项只有 note，没有编出来的每键数字。
        val resident = PerformanceCosts.describe(PerformanceCosts.costs.getValue(PerformanceCosts.Item.SPEECH_RESIDENT))
        assertEquals(
            listOf(PerformanceCosts.CostPart.Note(R.string.perf_cost_speech_resident_note)),
            resident!!.parts,
        )
        assertTrue(resident.parts.none { it is PerformanceCosts.CostPart.PerKey })
    }

    @Test fun totalLoadSumsEnabledItems() {
        val load = PerformanceCosts.load(PerformanceCosts.enabledItems(allOn))
        assertEquals(3.1, load.keyMs, 0.001)
        assertEquals(9.0, load.memoryMb, 0.001)
        assertEquals(listOf(R.string.perf_cost_speech_resident_note), load.notes)
        val text = PerformanceCosts.describeLoad(load)
        assertEquals(R.string.perf_cost_total_line, text!!.template)
        assertEquals(
            listOf(
                PerformanceCosts.CostPart.PerKey(3.1),
                PerformanceCosts.CostPart.Memory(9.0),
                PerformanceCosts.CostPart.Note(R.string.perf_cost_speech_resident_note),
            ),
            text.parts,
        )
        // 全关：没有额外开销。
        assertNull(PerformanceCosts.describeLoad(PerformanceCosts.load(emptySet())))
    }

    @Test fun enabledItemsMapsSettings() {
        val items = PerformanceCosts.enabledItems(allOn)
        assertEquals(PerformanceCosts.Item.entries.toSet(), items)
        val low = PerformanceCosts.enabledItems(PerformanceProfile.presets.getValue(PerformanceTier.LOW))
        assertTrue(low.isEmpty())
        val medium = PerformanceCosts.enabledItems(PerformanceProfile.presets.getValue(PerformanceTier.MEDIUM))
        assertEquals(
            setOf(
                PerformanceCosts.Item.DECORATION,
                PerformanceCosts.Item.SOUND,
                PerformanceCosts.Item.VIBRATION,
                PerformanceCosts.Item.PREDICTION,
                PerformanceCosts.Item.RERANK,
            ),
            medium,
        )
    }

    // ---- 基准负载 ----

    @Test fun benchmarkWorkloadReturnsPositiveNs() {
        assertTrue(CpuBenchmark.runWorkload(2) > 0)
        val measured = CpuBenchmark.run()
        assertEquals(CpuBenchmark.VERSION, measured.version)
        assertTrue(measured.singleNs > 0)
        assertTrue(measured.dualNs > 0)
    }
}
