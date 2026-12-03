// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 性能档位与预设（C15）：按来源性能页结构移植的 Hime 原生模型，
 * 纯 Kotlin、无 Android 依赖，可 JVM 单测。
 *
 * 结构照搬来源的三层分工（名字全换 Hime 原生）：
 * - 档位只看本机实测与内存（[PerformanceTiers]），不看机型名；
 * - 预设只是一组已有设置的值（[PerformanceProfile.presets]），不另存一份；
 * - 高配不替用户打开没开过的效果：中配／低配只关 extras（[PerformanceProfile.turnsOff]），
 *   高配不动 extras。
 *
 * 本页管的 8 项（见 [PerformanceSettings]）全部映射到 Hime 已有
 * 的真实偏好键（键盘装饰／涟漪／按键音／振动／智能联想／候选重排／
 * 打字统计／语音模型空闲释放），读写走 [PerformancePrefs]，
 * 与各自设置页写同一个值；只存不生效的开关不进本表。
 */
enum class PerformanceTier { LOW, MEDIUM, HIGH }

/** 本机配置：档位判断的全部输入（分档线见 [PerformanceTiers]）。 */
data class DeviceCapabilities(
    /** 可用处理器核数（读不到为 null）。 */
    val processors: Int?,
    /** 总内存字节数（读不到为 null）。 */
    val totalMemoryBytes: Long?,
    /** 最高主频 kHz（读不到为 null；只显示／未测时保守估计，不参与升档）。 */
    val maxCpuKHz: Long?,
    /** 系统是否标为低内存设备（读不到为 null，按低内存计）。 */
    val lowRam: Boolean?,
    /** CPU 实测（没测过为 null）。 */
    val cpu: CpuMeasurement?,
)

/** CPU 实测一次的结果（[CpuBenchmark] 产出，版本对不上按未测算）。 */
data class CpuMeasurement(val singleNs: Long, val dualNs: Long, val version: Int)

object PerformanceTiers {
    const val GIB = 1024L * 1024 * 1024
    const val HIGH_MEMORY_BYTES = 8 * GIB
    const val LOW_MEMORY_BYTES = 4 * GIB

    /** 没测过时，低于这个主频直接算低配：主频低说明慢，主频高说明不了快。 */
    const val MEDIUM_CPU_KHZ = 1_800_000L

    /**
     * 实测分档线：跑完基准负载要多少纳秒，越快越强；单线程、双线程
     * 各自定档，取低的那个。
     * 高配线暂空（null＝分档线还没定）：实测目前最高只定中配，
     * 待跨设备复核后再定高配线——宁可保守定低，不可错定高配。
     * 低配线为初版（400 轮排序负载在本机约 140～230 ms，见
     * [CpuBenchmark]）：单线程 ≥800 ms 或双线程 ≥850 ms 的机器
     * 才算低配，同样待真机复核。
     */
    data class CpuThresholds(val highSingleNs: Long?, val highDualNs: Long?, val lowSingleNs: Long, val lowDualNs: Long) {
        init {
            require(lowSingleNs > 0 && lowDualNs > 0)
            require((highSingleNs == null) == (highDualNs == null))
            require(highSingleNs == null || highSingleNs in 1 until lowSingleNs)
            require(highDualNs == null || highDualNs in 1 until lowDualNs)
        }
    }

    val cpuThresholds = CpuThresholds(highSingleNs = null, highDualNs = null,
        lowSingleNs = 800_000_000, lowDualNs = 850_000_000)

    /** 档位卡在哪：给页面写一句为什么是这一档。 */
    enum class Limit {
        /** 实测算力决定。 */
        CPU,
        /** 算力够更高一档，被内存压住了。 */
        MEMORY,
        /** 还没测（或分档线还没定），按内存和主频保守估计，最多中配。 */
        UNMEASURED,
        /** 内存、核数读不到或系统标了低内存设备。 */
        UNKNOWN,
    }

    data class Verdict(val tier: PerformanceTier, val limit: Limit, val cpuTier: PerformanceTier?)

    /** 只看实测的算力档；没测、版本对不上或分档线没定返回 null。 */
    fun cpuTier(cpu: CpuMeasurement?, thresholds: CpuThresholds? = cpuThresholds): PerformanceTier? {
        if (cpu == null || thresholds == null || cpu.version != CpuBenchmark.VERSION ||
            cpu.singleNs <= 0 || cpu.dualNs <= 0
        ) return null
        fun tier(ns: Long, high: Long?, low: Long) = when {
            high != null && ns <= high -> PerformanceTier.HIGH
            ns >= low -> PerformanceTier.LOW
            else -> PerformanceTier.MEDIUM
        }
        return minOf(
            tier(cpu.singleNs, thresholds.highSingleNs, thresholds.lowSingleNs),
            tier(cpu.dualNs, thresholds.highDualNs, thresholds.lowDualNs),
        )
    }

    fun classify(device: DeviceCapabilities, thresholds: CpuThresholds? = cpuThresholds): PerformanceTier =
        explain(device, thresholds).tier

    fun explain(device: DeviceCapabilities, thresholds: CpuThresholds? = cpuThresholds): Verdict {
        val memory = device.totalMemoryBytes?.takeIf { it > 0 }
        val cores = device.processors?.takeIf { it > 0 }
        val cpu = cpuTier(device.cpu, thresholds)
        if (device.lowRam != false || memory == null || cores == null) return Verdict(PerformanceTier.LOW, Limit.UNKNOWN, cpu)
        if (memory < LOW_MEMORY_BYTES) return Verdict(PerformanceTier.LOW, Limit.MEMORY, cpu)
        if (cores < 4) return Verdict(PerformanceTier.LOW, if (cpu == null) Limit.UNMEASURED else Limit.CPU, cpu)
        val memoryCap = if (memory >= HIGH_MEMORY_BYTES) PerformanceTier.HIGH else PerformanceTier.MEDIUM
        if (cpu == null) {
            val frequency = device.maxCpuKHz?.takeIf { it > 0 }
            val guess = if (frequency != null && frequency < MEDIUM_CPU_KHZ) PerformanceTier.LOW else PerformanceTier.MEDIUM
            return Verdict(guess, Limit.UNMEASURED, null)
        }
        return if (memoryCap < cpu) Verdict(memoryCap, Limit.MEMORY, cpu) else Verdict(cpu, Limit.CPU, cpu)
    }
}

/**
 * 本页管的性能设置（全是已有设置，预设只是一组值）：
 * 前三项每档都写（核心项）；后五项只关不开（extras，见 [PerformanceProfile.turnsOff]）。
 */
data class PerformanceSettings(
    /** 键盘装饰特效（键盘设置“装饰特效”）。 */
    val decoration: Boolean,
    /** 按键涟漪（键盘设置“按键涟漪”）。 */
    val ripple: Boolean,
    /** 语音模型空闲多少分钟后解绑释放；0 = 永不释放（常驻）。 */
    val speechIdleMinutes: Int,
    /** 按键音效（键盘设置“按键音效”）。 */
    val sound: Boolean = true,
    /** 按键振动（键盘设置“按键振动”）。 */
    val vibration: Boolean = true,
    /** 智能联想（候选设置“智能联想”）。 */
    val prediction: Boolean = true,
    /** 候选重排（候选设置“候选重排”）。 */
    val rerank: Boolean = true,
    /** 记录打字统计（输入统计总开关）。 */
    val typingStats: Boolean = true,
)

/**
 * 自动 / 高配 / 中配 / 低配 / 自定义。
 * 当前值和某一档完全一致就显示那一档，否则显示“自定义”；用户改任何一项都会关掉“自动”。
 */
object PerformanceProfile {
    /** 是否自动按本机配置选档（用户点了「自动」才记；首次打开只记建议档，不记此项）。 */
    const val KEY_AUTO = "performance_profile_auto"

    /**
     * 「自动」套用的是哪一档，或首次打开记录的建议档（用户未点
     * 「自动」时只是建议值，不代表已套用）。以 device_ 开头，备份
     * 不带走（换机器后按新机器重新判断）；旧版本没有这一项时，值
     * 对得上任一档就算自动。
     */
    const val KEY_AUTO_TIER = "device_performance_auto_tier"

    val presets: Map<PerformanceTier, PerformanceSettings> = mapOf(
        PerformanceTier.LOW to PerformanceSettings(decoration = false, ripple = false, speechIdleMinutes = 1,
            sound = false, vibration = false, prediction = false, rerank = false, typingStats = false),
        // 中配条目本身也要关统计（与 turnsOff 一致），否则预设自身都匹配不上中配。
        PerformanceTier.MEDIUM to PerformanceSettings(decoration = true, ripple = false, speechIdleMinutes = 5,
            typingStats = false),
        PerformanceTier.HIGH to PerformanceSettings(decoration = true, ripple = true, speechIdleMinutes = 0),
    )

    /** 档位只关不开的几项：高配不动，中配关打字统计，低配全关。 */
    enum class Extra { SOUND, VIBRATION, PREDICTION, RERANK, TYPING_STATS }

    val turnsOff: Map<PerformanceTier, Set<Extra>> = mapOf(
        PerformanceTier.HIGH to emptySet(),
        PerformanceTier.MEDIUM to setOf(Extra.TYPING_STATS),
        PerformanceTier.LOW to Extra.entries.toSet(),
    )

    private fun PerformanceSettings.isOn(extra: Extra): Boolean = when (extra) {
        Extra.SOUND -> sound
        Extra.VIBRATION -> vibration
        Extra.PREDICTION -> prediction
        Extra.RERANK -> rerank
        Extra.TYPING_STATS -> typingStats
    }

    private fun PerformanceSettings.core() = Triple(decoration, ripple, speechIdleMinutes)

    /** 选这一档之后这几项是什么样：核心三项换成这档的值，[turnsOff] 里的关掉，其余照旧。 */
    fun applied(current: PerformanceSettings, tier: PerformanceTier): PerformanceSettings {
        val preset = checkNotNull(presets[tier])
        val off = turnsOff.getValue(tier)
        return current.copy(
            decoration = preset.decoration,
            ripple = preset.ripple,
            speechIdleMinutes = preset.speechIdleMinutes,
            sound = current.sound && Extra.SOUND !in off,
            vibration = current.vibration && Extra.VIBRATION !in off,
            prediction = current.prediction && Extra.PREDICTION !in off,
            rerank = current.rerank && Extra.RERANK !in off,
            typingStats = current.typingStats && Extra.TYPING_STATS !in off,
        )
    }

    /** 空闲释放时间的几个档：1、5、10、30、60 分钟和“永不”（0）。 */
    val idleLevels = listOf(1, 5, 10, 30, 60, 0)

    /** 落在第几档；旧设置里不在档上的值算最接近的那档（与滑条显示一致）。 */
    fun idleLevelIndex(minutes: Int): Int = idleLevels.indexOf(minutes).takeIf { it >= 0 }
        ?: idleLevels.indices.filter { idleLevels[it] != 0 }.minBy { kotlin.math.abs(idleLevels[it] - minutes) }

    /**
     * 配置高低，0～100：0 = 这页能调到的最省（低配），100 = 全开。
     * 按核心三项算：语音模型常驻多久 40 分，按键装饰 30 分，按键涟漪
     * 30 分；释放时间按滑条档位等分。三档都用同一算法，所以选中某档时
     * 正好落在那档的刻度上。extras（音效／振动／联想／重排／统计）
     * 不计分——它们是“只关不开”的省电项，不是档位本身。
     */
    fun score(settings: PerformanceSettings): Int {
        val top = (idleLevels.size - 1).toDouble()
        val idle = idleLevelIndex(settings.speechIdleMinutes) / top
        val points = 40 * idle +
            (if (settings.decoration) 30 else 0) + (if (settings.ripple) 30 else 0)
        return Math.round(points).toInt().coerceIn(0, 100)
    }

    /** 当前值对应的档位；null = 自定义。核心三项要和这档一样，这档要关的几项要关着；高配不管后五项。 */
    fun matching(settings: PerformanceSettings): PerformanceTier? =
        presets.entries.firstOrNull { (tier, preset) ->
            preset.core() == settings.core() && turnsOff.getValue(tier).none { settings.isOn(it) }
        }?.key

    /**
     * “自动”只在当前值仍是自动套上的那一档时成立：在别处单独改了
     * 核心项或 extras，页面就显示“自定义”，不会一边勾着自动一边
     * 用着另一组值。
     */
    fun isAuto(chosenAuto: Boolean, settings: PerformanceSettings, appliedTier: PerformanceTier?): Boolean {
        val tier = matching(settings) ?: return false
        return chosenAuto && (appliedTier == null || tier == appliedTier)
    }
}
