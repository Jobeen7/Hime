// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import kotlin.math.abs

/**
 * 空格滑行移光标的计步状态机（C20，纯逻辑，可 JVM 单测；不依赖
 * Android，只收调用方传进来的坐标、密度与时间）。
 *
 * 手感口径：
 * - 一字慢滑 [STEP_DP]（24dp），快滑 [FAST_STEP_DP]（12dp）：
 *   拇指慢推逐字挪、快甩一下跨多字；
 * - 快慢由速度定，带迟滞：超过 [FAST_SPEED]（1dp/ms）变快，
 *   慢回 [SLOW_SPEED]（0.5dp/ms）以下才变回慢，临界速度不闪烁；
 * - 速度只改每字要走的距离，不改“每步一字”：一次 MOVE 里手指
 *   走了几步距离就动几字，系统怎么批量递送触摸事件都不跳字；
 * - 不足一步的余量留给下一次 MOVE，不丢、不补发；
 * - 每动一字可振一下，但 30ms 内最多一振，快滑不连振。
 *
 * 速度采样用 MOVE 处理时刻近似事件时刻：触摸分发走主线程、
 * 及时，误差可忽略。
 */
class SpaceCursorDrag {

    data class MoveResult(
        /** 本次 MOVE 移动的字数（有符号：正＝右、负＝左）。 */
        val steps: Int,
        /** 本次 MOVE 刚进入移光标模式（起步振一次）。 */
        val entered: Boolean,
        /** 本次有移字且距上次振动已满 30ms（可振一下）。 */
        val tick: Boolean,
        /** 手势已被消费：起步后抬手不再触发按键点击（空格）。 */
        val consumed: Boolean,
    )

    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var density = 1f
    private var started = false
    private var fast = false
    private var sampleX = 0f
    private var sampleAtMs = 0L
    private var lastTickMs = 0L
    private var voiceOwned = false

    val isStarted: Boolean get() = started

    /** DOWN：记锚点、复位本按压的全部状态。 */
    fun onDown(x: Float, y: Float, density: Float) {
        startX = x
        startY = y
        lastX = x
        this.density = if (density > 0f) density else 1f
        started = false
        fast = false
        sampleX = x
        sampleAtMs = 0L
        lastTickMs = 0L
        voiceOwned = false
    }

    /**
     * 语音长按已触发：本按压归语音拖动，移光标不再起步。
     * 已起步后调用无效（起步即取消了待发长按，语音不会再触发）。
     */
    fun markVoiceOwned() {
        voiceOwned = true
    }

    /** UP / CANCEL：复位，等下一次 DOWN。 */
    fun reset() {
        started = false
        fast = false
        sampleAtMs = 0L
        lastTickMs = 0L
        voiceOwned = false
    }

    fun onMove(
        x: Float,
        y: Float,
        nowMs: Long,
        settingOn: Boolean,
        isIdle: Boolean,
    ): MoveResult {
        var entered = false
        if (!started) {
            val dxDp = (x - startX) / density
            val dyDp = (y - startY) / density
            if (!SpaceCursorDragPolicy.starts(settingOn, isIdle, voiceOwned, dxDp, dyDp)) {
                return MoveResult(steps = 0, entered = false, tick = false, consumed = false)
            }
            started = true
            entered = true
            lastX = startX
            sampleAtMs = 0L
            // 起步振后 30ms 内不重复振。
            lastTickMs = nowMs
        }
        // 速度采样：首个样本只有位置、没有时间差，沿用旧快慢；
        // 采样点记为本次 x（与源实现一致：每次 MOVE 后采样点都
        // 是本次 x，速度是相邻两次 MOVE 的位移/时间）。
        if (sampleAtMs == 0L) {
            sampleX = x
            sampleAtMs = nowMs
        } else {
            fast = fast(fast, abs(x - sampleX) / density, nowMs - sampleAtMs)
            sampleX = x
            sampleAtMs = nowMs
        }
        val stepPx = (if (fast) FAST_STEP_DP else STEP_DP) * density
        val travel = x - lastX
        val steps = wholeSteps(travel, stepPx)
        if (steps == 0) return MoveResult(steps = 0, entered = entered, tick = false, consumed = true)
        // 只消费整步的位移，余量留给下一次 MOVE。
        lastX += steps * stepPx
        val tick = tickDue(nowMs, lastTickMs)
        if (tick) lastTickMs = nowMs
        return MoveResult(steps = steps, entered = entered, tick = tick, consumed = true)
    }

    companion object {
        /** 慢滑时一字要走的距离（dp）。 */
        const val STEP_DP = 24f

        /** 快滑时一字要走的距离（dp），小于慢滑。 */
        const val FAST_STEP_DP = 12f

        /** 超过此速度（dp/ms）变快滑。 */
        const val FAST_SPEED = 1f

        /** 慢回此速度（dp/ms）以下才变回慢滑。 */
        const val SLOW_SPEED = 0.5f

        /** 移字振动的节流间隔（ms）。 */
        const val TICK_INTERVAL_MS = 30L

        /** [travel] 里整步的步数，向零截断（负向同理）。 */
        fun wholeSteps(travel: Float, stepPx: Float): Int {
            if (stepPx <= 0f || !stepPx.isFinite()) return 0
            return (travel / stepPx).toInt()
        }

        /** 快慢判定（带迟滞）：[elapsedMs] 为 0 时沿用旧值。 */
        fun fast(was: Boolean, distanceDp: Float, elapsedMs: Long): Boolean {
            if (elapsedMs <= 0L) return was
            val speed = distanceDp / elapsedMs
            return if (was) speed >= SLOW_SPEED else speed > FAST_SPEED
        }

        /** 距上次振动满 30ms 时可再振。 */
        fun tickDue(now: Long, lastTick: Long): Boolean = now - lastTick >= TICK_INTERVAL_MS
    }
}
