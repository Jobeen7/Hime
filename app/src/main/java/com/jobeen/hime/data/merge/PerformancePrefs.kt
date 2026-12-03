// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.speech.SpeechIdlePrefs
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.input.stats.InputStats

/**
 * 性能设置偏好层（C15）：[PerformanceSettings] 与真实偏好键的
 * 读写桥。8 项全部读写 Hime 已有的偏好键（与各自设置页写同一个值，
 * 改完立即生效）；本页自己的状态（自动／自动档／CPU 实测）存在
 * 独立的 `performance_settings` 文件里。
 *
 * 首次打开本页时只记录建议档位并展示（[ensureFirstRun]），不写
 * 任何真实设置；用户点了「自动」/某档才写。自动默认值只在全新
 * 安装、偏好全空时写一次，老用户升级上来永不触发。
 */
object PerformancePrefs {
    private const val PREFS_NAME = "performance_settings"
    private const val KEY_CPU_SINGLE_NS = "device_cpu_single_ns"
    private const val KEY_CPU_DUAL_NS = "device_cpu_dual_ns"
    private const val KEY_CPU_VERSION = "device_cpu_version"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 读当前 8 项（全部走已有偏好键的现值）。 */
    fun load(context: Context): PerformanceSettings = PerformanceSettings(
        decoration = KeyboardManager.Keyboard.Decoration.isEnabled(context),
        ripple = KeyboardManager.Keyboard.RippleEffect.isEnabled(context),
        speechIdleMinutes = SpeechIdlePrefs.idleMinutes(context),
        sound = KeyboardManager.Keyboard.Feedback.getSoundEnabled(context),
        vibration = KeyboardManager.Keyboard.Feedback.getVibrationEnabled(context),
        prediction = CandidateManager.isPredictionEnabled(context),
        rerank = CandidateManager.isRerankEnabled(context),
        typingStats = InputStats.isStatsEnabled(context),
    )

    /** 写 8 项（与各自设置页写同一个值）。 */
    fun write(context: Context, settings: PerformanceSettings) {
        KeyboardManager.Keyboard.Decoration.setEnabled(context, settings.decoration)
        KeyboardManager.Keyboard.RippleEffect.setEnabled(context, settings.ripple)
        SpeechIdlePrefs.setIdleMinutes(context, settings.speechIdleMinutes)
        KeyboardManager.Keyboard.Feedback.setSoundEnabled(context, settings.sound)
        KeyboardManager.Keyboard.Feedback.setVibrationEnabled(context, settings.vibration)
        CandidateManager.setPredictionEnabled(context, settings.prediction)
        CandidateManager.setRerankEnabled(context, settings.rerank)
        InputStats.setStatsEnabled(context, settings.typingStats)
    }

    fun isAutoChosen(context: Context): Boolean =
        prefs(context).getBoolean(PerformanceProfile.KEY_AUTO, false)

    /** 自动套上的那档；没选自动或旧版本没记返回 null。 */
    fun autoTier(context: Context): PerformanceTier? {
        if (!isAutoChosen(context)) return null
        return prefs(context).getString(PerformanceProfile.KEY_AUTO_TIER, null)
            ?.let { name -> PerformanceTier.entries.firstOrNull { it.name == name } }
            ?: PerformanceProfile.matching(load(context))
    }

    /** “自动”是否成立（当前值仍是自动套上的那一档）。 */
    fun isAuto(context: Context): Boolean =
        PerformanceProfile.isAuto(isAutoChosen(context), load(context), autoTier(context))

    /** 本机配置（内存／核数／主频／低内存标记／CPU 实测）。 */
    fun readDeviceCapabilities(context: Context): DeviceCapabilities {
        val activityManager =
            context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memoryInfo = activityManager?.let { am ->
            ActivityManager.MemoryInfo().also { info -> am.getMemoryInfo(info) }
        }
        return DeviceCapabilities(
            processors = Runtime.getRuntime().availableProcessors().takeIf { it > 0 },
            totalMemoryBytes = memoryInfo?.totalMem?.takeIf { it > 0 },
            maxCpuKHz = readMaxCpuKHz(),
            lowRam = activityManager?.isLowRamDevice,
            cpu = readCpuMeasurement(context),
        )
    }

    /** 最高主频（kHz）：读不到返回 null（只显示／未测时保守估计，不参与升档）。 */
    fun readMaxCpuKHz(): Long? = runCatching {
        java.io.File("/sys/devices/system/cpu/cpu0/cpufreq/cpuinfo_max_freq")
            .readText().trim().toLong()
    }.getOrNull()?.takeIf { it > 0 }

    fun detectedTier(context: Context): PerformanceTier =
        PerformanceTiers.classify(readDeviceCapabilities(context))

    /** 选“自动”：按本机配置套用对应档，并记住是自动选的、选的哪档。 */
    fun applyAuto(context: Context): PerformanceTier {
        val tier = detectedTier(context)
        write(context, PerformanceProfile.applied(load(context), tier))
        prefs(context).edit {
            putBoolean(PerformanceProfile.KEY_AUTO, true)
            putString(PerformanceProfile.KEY_AUTO_TIER, tier.name)
        }
        return tier
    }

    /**
     * CPU 刚测完：还在「自动」、实测定出了档、和自动套上的那档不一样，
     * 就改套新的一档。没选自动、改过任何一项（已经是自定义）、或
     * 分档线还没定，都不动。返回改成的档，没改返回 null。
     */
    fun onCpuMeasured(context: Context): PerformanceTier? {
        if (!isAuto(context)) return null
        val verdict = PerformanceTiers.explain(readDeviceCapabilities(context))
        if (verdict.cpuTier == null) return null
        return if (verdict.tier != autoTier(context)) applyAuto(context) else null
    }

    fun applyPreset(context: Context, tier: PerformanceTier) {
        write(context, PerformanceProfile.applied(load(context), tier))
        prefs(context).edit { putBoolean(PerformanceProfile.KEY_AUTO, false) }
    }

    /** 单项手动改动：写入后不再算“自动”，页面按值自动显示对应档或“自定义”。 */
    fun applyCustom(context: Context, settings: PerformanceSettings) {
        write(context, settings)
        prefs(context).edit { putBoolean(PerformanceProfile.KEY_AUTO, false) }
    }

    /**
     * 首次打开本页：只记录建议档位并展示，不写任何真实设置；
     * 用户点了「自动」/某档才写（[applyAuto]/[applyPreset]）。
     * 唯一例外是全新安装且偏好全空：自动默认值只写一次
     * （[applyAuto]）。老用户升级上来没有自动记录时，只记建议档，
     * 当前值原样展示——不替用户改任何一项。
     */
    fun ensureFirstRun(context: Context): PerformanceSettings =
        ensureFirstRun(context, installTimes(context))

    /**
     * 可单测入口：装机时间由调用方传入（单测直接给时间，不碰
     * PackageManager；生产走 [installTimes] 读包信息）。
     */
    internal fun ensureFirstRun(
        context: Context,
        installTimes: Pair<Long, Long>?,
    ): PerformanceSettings {
        if (prefs(context).contains(PerformanceProfile.KEY_AUTO)) return load(context)
        val freshInstall = prefs(context).all.isEmpty() &&
            installTimes != null && installTimes.first == installTimes.second
        if (freshInstall && !anyRealSettingWritten(context)) {
            applyAuto(context)
        } else {
            // 老用户：只记录建议档位（展示用），不碰 8 项真实设置。
            prefs(context).edit {
                putString(PerformanceProfile.KEY_AUTO_TIER, detectedTier(context).name)
            }
        }
        return load(context)
    }

    /** 安装时间／更新时间（取不到包信息时返回 null，按非全新算）。 */
    private fun installTimes(context: Context): Pair<Long, Long>? = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.firstInstallTime to info.lastUpdateTime
    }.getOrNull()

    /** 8 项真实偏好键是否写过任意一个（写过即偏好非空，不算全新安装）。 */
    private fun anyRealSettingWritten(context: Context): Boolean {
        val keyboard = context.getSharedPreferences(
            KeyboardManager.PREFS_NAME, Context.MODE_PRIVATE,
        )
        if (keyboard.contains(KeyboardManager.Keyboard.Decoration.KEY)) return true
        if (keyboard.contains(KeyboardManager.Keyboard.RippleEffect.KEY)) return true
        if (keyboard.contains(KeyboardManager.Keyboard.Feedback.KEY_SOUND)) return true
        if (keyboard.contains(KeyboardManager.Keyboard.Feedback.KEY_VIBRATION)) return true
        if (keyboard.contains(InputStats.KEY_STATS_ENABLED)) return true
        val candidate = context.getSharedPreferences(
            CandidateManager.PREFS_NAME, Context.MODE_PRIVATE,
        )
        if (candidate.contains(CandidateManager.KEY_PREDICTION_ENABLED)) return true
        if (candidate.contains(CandidateManager.KEY_RERANK_ENABLED)) return true
        return SpeechIdlePrefs.hasStoredValue(context)
    }

    // ---- CPU 实测存取（device_ 前缀：设备状态，备份不带走） ----

    fun readCpuMeasurement(context: Context): CpuMeasurement? {
        val prefs = prefs(context)
        if (!prefs.contains(KEY_CPU_SINGLE_NS) || !prefs.contains(KEY_CPU_DUAL_NS)) return null
        val single = prefs.getLong(KEY_CPU_SINGLE_NS, -1)
        val dual = prefs.getLong(KEY_CPU_DUAL_NS, -1)
        val version = prefs.getInt(KEY_CPU_VERSION, -1)
        if (single <= 0 || dual <= 0 || version != CpuBenchmark.VERSION) return null
        return CpuMeasurement(single, dual, version)
    }

    fun saveCpuMeasurement(context: Context, measurement: CpuMeasurement) {
        prefs(context).edit {
            putLong(KEY_CPU_SINGLE_NS, measurement.singleNs)
            putLong(KEY_CPU_DUAL_NS, measurement.dualNs)
            putInt(KEY_CPU_VERSION, measurement.version)
        }
    }
}
