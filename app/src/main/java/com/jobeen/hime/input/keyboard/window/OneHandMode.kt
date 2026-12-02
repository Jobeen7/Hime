// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

/**
 * 单手模式（纯函数，不持 View）：关 / 左 / 右三态。
 *
 * 口径取自已在真实输入法上验证过的单手引用：模式以整数
 * 0/1/2 存取（0 关、1 左、2 右），切换按侧循环——双侧切
 * 换时 关→左→右→关，单侧切换时 关→该侧→关；单手是悬浮
 * 的一种贴边形态：键盘收窄后贴左或贴右，另一侧留空，
 * 拖动与缩放把手在单手态下不出现（与悬浮窗的把手互斥）。
 * 宽度与贴边坐标复用 [KeyboardWindowGeometry] 的单手
 * 口径（宽度 40%–100% 钳制、贴边留 8dp 边距）。
 */
enum class OneHandMode {
    OFF, LEFT, RIGHT;

    /** 偏好存值（0 关、1 左、2 右）；未知值回落关。 */
    fun toInt(): Int = when (this) {
        OFF -> 0
        LEFT -> 1
        RIGHT -> 2
    }

    /** 贴边方向；关时无方向。 */
    fun dock(): KeyboardWindowGeometry.Dock? = when (this) {
        OFF -> null
        LEFT -> KeyboardWindowGeometry.Dock.LEFT
        RIGHT -> KeyboardWindowGeometry.Dock.RIGHT
    }

    companion object {
        /** 偏好存值 → 模式；未知值回落关。 */
        fun fromInt(value: Int): OneHandMode = when (value) {
            1 -> LEFT
            2 -> RIGHT
            else -> OFF
        }

        /**
         * 下一模式：双侧切换（默认）关→左→右→关；单侧切换
         * 只在关与该侧之间翻转。
         */
        fun next(current: OneHandMode, side: OneHandMode = LEFT): OneHandMode {
            return when (side) {
                LEFT -> if (current == LEFT) OFF else LEFT
                RIGHT -> if (current == RIGHT) OFF else RIGHT
                OFF -> when (current) {
                    OFF -> LEFT
                    LEFT -> RIGHT
                    RIGHT -> OFF
                }
            }
        }
    }
}

/**
 * 单手帧（纯函数）：收窄后的键盘宽与贴边 x。
 * [widthFraction] 默认 0.8（与悬浮默认宽度比同值）；宽度
 * 经 [KeyboardWindowGeometry.singleHandWidth] 钳制
 * （40%–100%、200–1200px），x 经 singleHandX 贴边。
 */
fun oneHandFrame(
    mode: OneHandMode,
    screenW: Int,
    widthFraction: Float = 0.8f,
): Pair<Int, Int> {
    val dock = mode.dock() ?: return 0 to screenW
    val width = KeyboardWindowGeometry.singleHandWidth(screenW, widthFraction)
    val x = KeyboardWindowGeometry.singleHandX(screenW, width, dock)
    return x to width
}
