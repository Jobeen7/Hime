// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

/**
 * 横屏策略（纯函数，不持 View）：超宽屏上键盘不拉满，
 * 封顶居中；未超封顶时与竖屏同口径全宽。
 *
 * 横屏本身的键宽/键高已有布局级口径（单键横屏宽度权重、
 * 横屏高度百分比），本文件只定窗口级宽度：横屏且屏宽
 * 超过 [MAX_WIDTH_DP] 时，键盘宽封顶 [MAX_WIDTH_DP]、
 * 水平居中；其余情形全宽。默认关闭（偏好键控制），
 * 开启前横屏行为与旧口径逐像素一致。
 */
object LandscapePolicy {

    /** 横屏键盘宽封顶（dp）：手机横屏一般到不了，折叠屏/平板才生效。 */
    const val MAX_WIDTH_DP = 960f

    /** 是否横屏（宽 > 高）。 */
    fun isLandscape(screenW: Int, screenH: Int): Boolean = screenW > screenH

    /**
     * 横屏帧（x, 宽）：横屏且超宽时封顶居中，否则全宽。
     * [density] 为屏幕密度（dp→px）。
     */
    fun frame(screenW: Int, screenH: Int, density: Float): Pair<Int, Int> =
        frame(screenW, screenH, density, 0, 0)

    /**
     * 横屏帧（x, 宽），两侧对称让开挖孔/导航栏：
     * [leftInsetPx]/[rightInsetPx] 为左右系统边距（挖孔、导航栏，
     * 像素）；取两者大者，两侧各让出同样宽度，再在剩余可用区内
     * 封顶居中——键盘不贴挖孔/导航栏一侧，也不偏向另一侧。
     * 非横屏或密度非法时与旧口径一致，全宽，不让开。
     */
    fun frame(
        screenW: Int,
        screenH: Int,
        density: Float,
        leftInsetPx: Int,
        rightInsetPx: Int,
    ): Pair<Int, Int> {
        if (!isLandscape(screenW, screenH) || density <= 0f) return 0 to screenW
        val clearance = minOf(maxOf(leftInsetPx, rightInsetPx).coerceAtLeast(0), screenW / 2)
        val usableW = screenW - clearance * 2
        val maxW = (MAX_WIDTH_DP * density).toInt()
        val width = minOf(usableW, maxW)
        return (clearance + (usableW - width) / 2) to width
    }
}

/**
 * 键盘窗放置决策（纯函数，不持 View）：非悬浮分支的键盘
 * 在根内的（x, 宽）。优先级：单手 > 横屏封顶居中 > 全宽。
 * 单手与横屏都不启用时返回 (0, screenW)，与旧口径一致；
 * 悬浮态不走本决策（悬浮帧另有 [FloatingGeometry]）。
 */
object KeyboardPlacement {

    /** 放置结果：键盘卡在根内的左缘 x 与宽度（像素）。 */
    data class Placement(val x: Int, val width: Int)

    fun resolve(
        oneHand: OneHandMode,
        landscapeCentered: Boolean,
        screenW: Int,
        screenH: Int,
        density: Float,
    ): Placement {
        if (oneHand != OneHandMode.OFF) {
            val (x, w) = oneHandFrame(oneHand, screenW)
            return Placement(x, w)
        }
        if (landscapeCentered) {
            val (x, w) = LandscapePolicy.frame(screenW, screenH, density)
            return Placement(x, w)
        }
        return Placement(0, screenW)
    }
}
