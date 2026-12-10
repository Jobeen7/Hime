// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.data.merge.FloatingKeyboard

/**
 * F07 窗口几何决策（纯函数，不持 View）：单手模式的尺寸与位置决策。
 * 拖动期间窗口仅平移（translation），绝不走全窗 requestLayout 重排；
 * 具体移动在 KeyboardWindowView 的拖动层应用，本文件只算坐标。
 */
object KeyboardWindowGeometry {

    enum class Dock { LEFT, RIGHT }

    /** 单手宽度：40%–100% 宽度区间，钳制 200–1200。 */
    fun singleHandWidth(screenW: Int, percent: Float): Int {
        val p = percent.coerceIn(0.4f, 1.0f)
        return (screenW * p).toInt().coerceIn(200, 1200)
    }

    /** 单手靠边 x。 */
    fun singleHandX(screenW: Int, width: Int, dock: Dock): Int = when (dock) {
        Dock.LEFT -> FloatingKeyboard.MARGIN
        Dock.RIGHT -> (screenW - width - FloatingKeyboard.MARGIN).coerceAtLeast(FloatingKeyboard.MARGIN)
    }
}
