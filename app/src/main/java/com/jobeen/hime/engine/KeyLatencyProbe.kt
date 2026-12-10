package com.jobeen.hime.engine

import android.os.SystemClock
import com.jobeen.hime.skin.perf.PerfMonitor

/**
 * §3.1-12 延迟探针（对标来源 KeyLatencyProbe；收益实测 M2 用）。
 *
 * 用法（主线程）：单字母点按抬手时 [started] 布防（M2 起点：抬手）；
 * 候选帧应用到网格时 [posted] 收一次样本（M2 终点：候选可见）。
 * 每样本记 PerfMonitor.KEY_SPECULATION 一条（JSONL 逐条，meta 带
 * spec=hit/miss/none；聚合只看总体，分 spec 的中位数/p90 由 JSONL
 * 离线算，见报告）。
 *
 * 门控：与 P4 分段探针同一诊断门（PerfMonitor.diagnosticEnabled，
 * 默认关）。关时 started/posted 在一次 volatile 读后即返回，不读钟、
 * 不聚合、不落盘；量收益时须同时开先算总开关（KeySpeculationGate）
 * 与诊断门——关先算开探针采的是 none 基线（对照组）。
 *
 * 与来源不同处：来源的 Meter 是 ThreadLocal（同线程读写）；Hime 的
 * KeySpeculationMeter 是 @Volatile 单槽位（take 在 rime-main 上跑，
 * 探针在主线程读）。started() 不排空 Meter——排空会丢掉上一键已取
 * 用、帧尚未应用的 outcome；Meter 恒存最近一次 take 的结果，
 * posted() 读走即复位。posted() 的丢弃路径（门控关、超配对窗口）
 * 同样 take() 一次排空（返回值丢弃），否则残留 outcome 会被下一键
 * 错标。快速连打时帧应用可能晚于下一键的 take，
 * 极少数样本会错标 spec（中位数/p90 对少量噪声不敏感，见报告）。
 */
object KeyLatencyProbe {

    /** 样本配对窗口：超它视为无配对（与 PerfMonitor.KEY_COMMIT_WINDOW_MS 同口径）。 */
    const val MAX_AGE_MS = 2000L

    /** 一次样本：抬手→候选可见延迟（ms）与本次取用结果。 */
    data class Sample(val latencyMs: Long, val spec: String)

    internal var clockMs: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile
    private var startMs: Long = -1L

    /** 抬手时布防：记起点；门控关时直接撤防。 */
    fun started() {
        if (!PerfMonitor.diagnosticEnabled) {
            startMs = -1L
            return
        }
        startMs = clockMs()
    }

    /**
     * 候选帧应用到网格时收一次样本。未布防 / 门控关 / 超配对窗口
     * 时返回 null，不记样本；否则返回样本并记入 PerfMonitor。
     * 布防只消费一次（重复调用返回 null）。门控关 / 超配对窗口
     * 的丢弃路径同样 take() 一次排空 Meter（返回值丢弃），不留
     * 残留 outcome 给下一键错标；未布防时无样本在途，不排空。
     */
    fun posted(): Sample? {
        val start = startMs
        startMs = -1L
        if (start < 0L) return null
        if (!PerfMonitor.diagnosticEnabled) {
            KeySpeculationMeter.take()
            return null
        }
        val latency = clockMs() - start
        if (latency < 0L || latency > MAX_AGE_MS) {
            KeySpeculationMeter.take()
            return null
        }
        val spec = KeySpeculationMeter.take()
        val sample = Sample(latency, spec)
        PerfMonitor.record(
            PerfMonitor.Event.KEY_SPECULATION, latency,
            mapOf("spec" to spec),
        )
        return sample
    }

    /** 命中率 M1：hits / (hits + reverts)；无先算时 0。 */
    fun hitRate(hits: Long, reverts: Long): Double {
        val attempts = hits + reverts
        return if (attempts <= 0L) 0.0 else hits.toDouble() / attempts.toDouble()
    }

    /** 仅测试用：复位布防与时钟。 */
    internal fun resetForTest() {
        startMs = -1L
        clockMs = { SystemClock.elapsedRealtime() }
    }
}
