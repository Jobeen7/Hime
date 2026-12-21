// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

/**
 * 最近一次键盘高度决议（窗口 contentHeight 写入，设置页高度
 * 弹窗读取）：布局分档/皮肤覆盖 App 设置时，弹窗据此明示
 * 「当前由谁决定」并禁用滑杆，避免改了看不见变化。此前布局
 * 分档在窗口私有，设置页取不到、提示覆盖不到该层。
 */
object HeightDecision {
    data class Snapshot(
        val isLandscape: Boolean,
        val isTablet: Boolean,
        val layoutPercent: Int?,
        val themePercent: Int?,
        val effectivePercent: Int,
    )

    @Volatile
    var last: Snapshot? = null
}
