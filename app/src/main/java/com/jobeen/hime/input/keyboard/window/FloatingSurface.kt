// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import kotlin.math.roundToInt

/**
 * 悬浮窗外壳几何（纯函数，不持 View）：三层 Z、最小宽度比与
 * 旋转稳定的宽度换算。窗内浮动真形态（位置/拖动/缩放帧）仍由
 * [FloatingGeometry] 负责，本文件只补外壳层未覆盖的三项：
 * 层叠次序、宽度下限、宽高档位换算。
 *
 * 三层 Z（严格递增，单位 dp）：键盘卡 8、预编辑层 12、按键
 * 弹窗层 24。弹窗层必须高于键盘卡（同级兄弟按 elevation 升序
 * 绘制，相等或更低会被键盘卡盖住）；预编辑层高于键盘卡（垂直
 * 预编辑偏移可推出卡边沿）、低于弹窗层（按键弹窗永远在最上）。
 * 本层只定数值与次序契约，视图侧在悬浮态把键盘卡 elevation
 * 置为键盘层值；弹窗与预编辑在 Hime 本就是独立窗口/上层视图，
 * 天然高于键盘卡，数值供后续窗内层统一校验。
 *
 * 最小宽度比：悬浮键盘宽度不得低于参考宽度（屏幕短边，旋转
 * 后不变）的 40%，且不得低于 160dp；两者取大。窄屏上 40%
 * 规则通常先顶到，超宽屏（横屏/平板）上 160dp 绝对下限兜底，
 * 键盘在任何宽度下都可用。
 */
object FloatingSurface {

    /** 键盘卡 Z（dp）：卡片阴影落在此层。 */
    const val KEYBOARD_ELEVATION_DP = 8f

    /** 预编辑层 Z（dp）：严格高于键盘卡、严格低于弹窗层。 */
    const val PREEDIT_ELEVATION_DP = 12f

    /** 按键弹窗层 Z（dp）：永远在最上。 */
    const val POPUP_ELEVATION_DP = 24f

    /** 悬浮键盘宽度下限（dp，绝对值）。 */
    const val MIN_WIDTH_DP = 160

    /** 悬浮键盘宽度下限（占参考宽度的百分比）。 */
    const val MIN_WIDTH_PERCENT = 40

    /** 三层之一，供视图侧取 elevation 值。 */
    enum class Layer { KEYBOARD, PREEDIT, POPUP }

    /** 某层的 elevation（dp）。 */
    fun elevationDp(layer: Layer): Float = when (layer) {
        Layer.KEYBOARD -> KEYBOARD_ELEVATION_DP
        Layer.PREEDIT -> PREEDIT_ELEVATION_DP
        Layer.POPUP -> POPUP_ELEVATION_DP
    }

    /** 三层 Z 严格递增（键盘卡 < 预编辑层 < 弹窗层）。 */
    fun zOrderValid(): Boolean =
        KEYBOARD_ELEVATION_DP < PREEDIT_ELEVATION_DP &&
            PREEDIT_ELEVATION_DP < POPUP_ELEVATION_DP

    /** 宽度百分比钳制进 [40, 100]：低于 40 不可表示，高于 100 无意义。 */
    fun clampWidthPercent(percent: Int): Int = percent.coerceIn(MIN_WIDTH_PERCENT, 100)

    /**
     * 宽度占比换算：[widthPercent] 是占 [referenceWidthPx]（屏幕
     * 短边，旋转后不变）的份额，换算成占当前 [windowWidthPx] 的
     * 份额供布局用；同一设置旋转前后物理宽度不变。几何未知时
     * 返回 100（全宽，不猜）。
     */
    fun widthPercentForLayout(
        widthPercent: Int,
        referenceWidthPx: Int,
        windowWidthPx: Int,
    ): Int {
        if (referenceWidthPx <= 0 || windowWidthPx <= 0) return 100
        val share = (widthPercent.toLong() * referenceWidthPx / windowWidthPx).toInt()
        return share.coerceIn(1, 100)
    }

    /**
     * 仍能保住 [minWidthDp] 像素键盘的最小宽度占比：只在超宽窗
     * 口（横屏/平板）上生效，窄屏上 40% 下限本身已是更大的一方。
     */
    fun minWidthPercentFor(
        minWidthDp: Int,
        referenceWidthPx: Int,
        density: Float,
    ): Int {
        if (referenceWidthPx <= 0 || density <= 0f) return 1
        val minPx = minWidthDp * density
        return (minPx * 100f / referenceWidthPx).roundToInt().coerceAtLeast(1)
    }

    /** 缩放后的宽度占比：起步占比 ×（起步像素 + 位移）/ 起步像素，钳进 [min, max]。 */
    fun resizedPercent(
        startPercent: Int,
        startPixels: Int,
        deltaPixels: Float,
        min: Int,
        max: Int,
    ): Int = (startPercent * (startPixels + deltaPixels) / startPixels)
        .roundToInt().coerceIn(min, max)

    /** 横向缩放系数：目标宽度档位 / 基准宽度档位。 */
    fun floatingScaleX(widthPercent: Int, baseWidthPercent: Int): Float {
        if (baseWidthPercent <= 0) return 1f
        return widthPercent.toFloat() / baseWidthPercent
    }

    /** 纵向缩放系数：目标高度档位 / 基准高度档位（与宽度同口径的绝对档位换算）。 */
    fun floatingScaleY(heightPercent: Int, baseHeightPercent: Int): Float {
        if (baseHeightPercent <= 0) return 1f
        return heightPercent.toFloat() / baseHeightPercent
    }

    /**
     * 生效的最小宽度（像素）：160dp 与 40% 参考宽度取大。
     * [referenceWidthPx] 取屏幕短边，旋转后不漂移。
     */
    fun effectiveMinWidthPx(referenceWidthPx: Int, density: Float): Int {
        if (referenceWidthPx <= 0 || density <= 0f) return 0
        val absolute = (MIN_WIDTH_DP * density).roundToInt()
        val percent = (referenceWidthPx.toLong() * MIN_WIDTH_PERCENT / 100).toInt()
        return maxOf(absolute, percent)
    }
}
