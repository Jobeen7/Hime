// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel

import com.jobeen.hime.data.merge.FloatingCandidatePolicy
import com.jobeen.hime.data.merge.FloatingKeyboard

/**
 * F08 浮动候选窗状态机（纯逻辑，可 JVM 单测；不依赖 Android）。
 *
 * 地基：boomker `input/popup/PopupComponent`——show/dismiss、密封动作、
 * 100ms 隐藏阈值、视图复用；Hime 只有一扇浮动候选窗，不做多窗池，
 * 故状态机只管一窗：Hidden / Shown。Android 视图宿主在 F07 悬浮窗
 * 组装时挂接，本机只负责“窗在哪、是不是开着”。
 *
 * 拖动：手柄区起拖（调用方判定），位移 > [DRAG_START_PX] 即进入拖动，
 * 拖动中每步钳制进屏；松手即停，无惯性。
 */
class FloatingCandidateWindow {

    /** 密封动作：视图只执行动作，不自己算状态。 */
    sealed class Action {
        data class Show(val frame: FloatingCandidatePolicy.Frame) : Action()
        data class Drag(val dx: Int, val dy: Int, val screenW: Int, val screenH: Int) : Action()
        data object Dismiss : Action()
    }

    /** 当前帧；未显示时为 null。 */
    var frame: FloatingCandidatePolicy.Frame? = null
        private set

    val isShown: Boolean get() = frame != null

    /** 是否已进入拖动（本次显示周期内）。 */
    var isDragging: Boolean = false
        private set

    private var dragStartX: Int = 0
    private var dragStartY: Int = 0
    private var dragAccumX: Int = 0
    private var dragAccumY: Int = 0

    fun apply(action: Action): FloatingCandidatePolicy.Frame? = when (action) {
        is Action.Show -> {
            frame = action.frame
            isDragging = false
            dragAccumX = 0
            dragAccumY = 0
            frame
        }
        is Action.Drag -> dragBy(action.dx, action.dy, action.screenW, action.screenH)
        Action.Dismiss -> {
            frame = null
            isDragging = false
            dragAccumX = 0
            dragAccumY = 0
            null
        }
    }

    /**
     * 拖动一步：dx/dy 为本次手指位移。未显示时返回 null；
     * 累计位移未过起拖阈值时只记账、不动窗（本次点击仍可成立）；
     * 过阈值后每步钳制进屏。
     */
    fun dragBy(dx: Int, dy: Int, screenW: Int, screenH: Int): FloatingCandidatePolicy.Frame? {
        val cur = frame ?: return null
        dragAccumX += dx
        dragAccumY += dy
        if (!isDragging) {
            if (kotlin.math.abs(dragAccumX) <= DRAG_START_PX &&
                kotlin.math.abs(dragAccumY) <= DRAG_START_PX
            ) {
                return cur
            }
            isDragging = true
        }
        val box = FloatingKeyboard.clamp(
            cur.x + dx, cur.y + dy, cur.w, cur.h, screenW, screenH,
        )
        frame = FloatingCandidatePolicy.Frame(box.x, box.y, box.width, box.height)
        return frame
    }

    /**
     * 跟随光标重锚定（输入继续、光标移动时）：沿用
     * [FloatingCandidatePolicy.floatingFrame] 的上方优先 + 钳制口径。
     * 未显示时返回 null，不擅自开窗。
     */
    fun reanchor(
        cursorX: Int, cursorY: Int, screenW: Int, screenH: Int, above: Boolean = true,
    ): FloatingCandidatePolicy.Frame? {
        val cur = frame ?: return null
        frame = FloatingCandidatePolicy.floatingFrame(
            cursorX, cursorY, cur.w, cur.h, screenW, screenH, above,
        )
        return frame
    }

    companion object {
        /** 起拖阈值（px）：小于等于它只算点按抖动，不动窗。 */
        const val DRAG_START_PX = 8

        /**
         * 隐藏阈值（ms）：上屏提交、点窗外、切输入框后，超过它才收起；
         * 与 boomker `PopupComponent.hideThreshold = 100L` 同口径。
         */
        const val HIDE_THRESHOLD_MS = 100L

        /** 距上次交互超过阈值时可收起。 */
        fun hideDue(lastInteractMs: Long, nowMs: Long): Boolean =
            nowMs - lastInteractMs >= HIDE_THRESHOLD_MS
    }
}
