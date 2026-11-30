// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.data.merge.FloatingKeyboard

/**
 * 悬浮形态几何（纯函数，不持 View）：窗内浮动的位置/尺寸按屏宽高比例存取，
 * 拖动只改平移、缩放按帧合并提交的约束全部在此可单测。
 *
 * 做法抄自已在真实输入法上验证过的窗内浮动实现：键盘是输入法窗口内的一块
 * 可拖动区域，与输入法同进程同窗口，没有额外窗口与悬浮窗权限依赖。
 *  - 位置/尺寸按相对屏宽高的比例保存，旋转或分屏后按比例重算，不保留旧像素；
 *  - 拖动期间只改 translation，不走整窗重排；
 *  - 缩放的触摸 MOVE 只记录待提交尺寸，每帧最多真正提交一次；
 *  - 全部钳制统一走 FloatingKeyboard.clamp，边角与安全边距口径一致。
 * 本文件只产出 Frame 与比例，不创建任何视图。
 */
object FloatingGeometry {

    const val UNSET = -1f

    /** 首次进入悬浮时的默认宽度比例（与高度按现有键盘高度比）。 */
    const val DEFAULT_WIDTH_RATIO = 0.8f

    /** 首次进入悬浮时的默认左上比例（与参考实现同值：偏右、偏下）。 */
    const val DEFAULT_X_RATIO = 0.1f
    const val DEFAULT_Y_RATIO = 0.6f

    const val MIN_WIDTH_PX = 200
    const val MIN_HEIGHT_PX = 120

    /** 按比例存取的几何（-1 表示未设过，用默认）。 */
    data class Store(
        val xRatio: Float = UNSET,
        val yRatio: Float = UNSET,
        val wRatio: Float = UNSET,
        val hRatio: Float = UNSET,
    ) {
        val isPositionSet: Boolean get() = xRatio >= 0f && yRatio >= 0f
        val isSizeSet: Boolean get() = wRatio > 0f || hRatio > 0f
    }

    /** 首次进入悬浮的默认尺寸：宽 80% 屏宽、高沿用现有键盘内容高度。 */
    fun defaultSize(screenW: Int, screenH: Int, contentH: Int): Pair<Int, Int> {
        val w = (screenW * DEFAULT_WIDTH_RATIO).toInt()
            .coerceIn(MIN_WIDTH_PX, maxOf(MIN_WIDTH_PX, screenW))
        val h = contentH.coerceIn(MIN_HEIGHT_PX, maxOf(MIN_HEIGHT_PX, screenH))
        return w to h
    }

    /** 浮动卡内容高（cHeight）的上限：屏高减预留（顶部移动把手等），至少保底。 */
    fun maxContentHeight(screenH: Int, reservedPx: Int): Int =
        (screenH - reservedPx).coerceAtLeast(MIN_HEIGHT_PX)

    /**
     * 由存取比例算当前浮动帧：尺寸未设走默认、位置未设走默认俯视点，
     * 全部经 FloatingKeyboard.clamp 钳进屏内。h 为键盘内容高度（不含条区）。
     */
    fun frame(store: Store, screenW: Int, screenH: Int, contentH: Int): FloatingKeyboard.Frame {
        val (dw, dh) = defaultSize(screenW, screenH, contentH)
        val w = if (store.wRatio > 0f) (screenW * store.wRatio).toInt() else dw
        val h = if (store.hRatio > 0f) (screenH * store.hRatio).toInt() else dh
        val safeW = w.coerceIn(MIN_WIDTH_PX, maxOf(MIN_WIDTH_PX, screenW))
        val safeH = h.coerceIn(MIN_HEIGHT_PX, maxOf(MIN_HEIGHT_PX, screenH))
        val x = if (store.isPositionSet) (screenW * store.xRatio).toInt()
        else (screenW * DEFAULT_X_RATIO).toInt()
        val y = if (store.isPositionSet) (screenH * store.yRatio).toInt()
        else (screenH * DEFAULT_Y_RATIO).toInt()
        return FloatingKeyboard.clamp(x, y, safeW, safeH, screenW, screenH)
    }

    /** 拖动位移后的钳制帧（拖动期间只改平移，不改尺寸）。 */
    fun dragFrame(
        frame: FloatingKeyboard.Frame,
        dxPx: Int,
        dyPx: Int,
        screenW: Int,
        screenH: Int,
    ): FloatingKeyboard.Frame =
        FloatingKeyboard.clamp(frame.x + dxPx, frame.y + dyPx, frame.width, frame.height, screenW, screenH)

    /** 右把手缩放后的宽（钳制在最小宽与屏宽之间）。 */
    fun resizeWidth(frame: FloatingKeyboard.Frame, deltaPx: Int, screenW: Int): Int =
        (frame.width + deltaPx).coerceIn(MIN_WIDTH_PX, maxOf(MIN_WIDTH_PX, screenW))

    /** 下把手缩放后的内容高（钳制在最小高与预留上限之间）。 */
    fun resizeHeight(
        frame: FloatingKeyboard.Frame,
        deltaPx: Int,
        screenH: Int,
        reservedPx: Int,
    ): Int =
        (frame.height + deltaPx).coerceIn(MIN_HEIGHT_PX, maxContentHeight(screenH, reservedPx))

    /** 由当前帧回写比例（拖动/缩放松手后落盘；旋转后按比例重算）。 */
    fun storeOf(frame: FloatingKeyboard.Frame, screenW: Int, screenH: Int): Store {
        if (screenW <= 0 || screenH <= 0) return Store()
        return Store(
            xRatio = frame.x.toFloat() / screenW,
            yRatio = frame.y.toFloat() / screenH,
            wRatio = frame.width.toFloat() / screenW,
            hRatio = frame.height.toFloat() / screenH,
        )
    }

    /**
     * 移动把手放键盘上方还是下方：默认上方；上方放不下（顶部空间不足）时翻到
     * 下方，避免把手被顶出屏外拖不动。needAbove/needBelow 为把手与间隙的
     * 总需求高度（像素）。
     */
    fun moveHandleAbove(kbTop: Int, kbH: Int, containerH: Int, needAbove: Int, needBelow: Int): Boolean {
        if (kbTop >= needAbove) return true
        val spaceBelow = containerH - (kbTop + kbH)
        return spaceBelow < needBelow
    }
}
