// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import kotlin.math.roundToInt

/**
 * 悬浮窗外壳几何（纯函数，不持 View）：最小宽度下限。
 *
 * 最小宽度比：悬浮键盘宽度不得低于参考宽度（屏幕短边，旋转
 * 后不变）的 40%，且不得低于 160dp；两者取大。窄屏上 40%
 * 规则通常先顶到，超宽屏（横屏/平板）上 160dp 绝对下限兜底，
 * 键盘在任何宽度下都可用。
 */
object FloatingSurface {

    /** 键盘卡 Z（dp）：卡片阴影落在此层。 */
    const val KEYBOARD_ELEVATION_DP = 8f

    /** 悬浮键盘宽度下限（dp，绝对值）。 */
    const val MIN_WIDTH_DP = 160

    /** 悬浮键盘宽度下限（占参考宽度的百分比）。 */
    const val MIN_WIDTH_PERCENT = 40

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
