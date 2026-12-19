package com.jobeen.hime.input.panel.toolbar

import android.graphics.drawable.Drawable

/**
 * [ToolbarRenderer] 所需的图标资源集合。
 * 将这些 Drawable 收敛到一个资源类，避免 [ToolbarRenderer] 构造函数传递大量分散参数。
 */
data class ToolbarRendererResources(
    val menu: Drawable?,
    val arrow: Drawable?,
    val clipboard: Drawable?,
    val expand: Drawable?,
    val clear: Drawable?,
    val emoji: Drawable?,
    val selectAll: Drawable?,
    val copy: Drawable?,
    val paste: Drawable?,
    val search: Drawable?,
    // 工具栏中央区自定义的候选池图标（ToolbarConfig.POOL 中其余动作）；
    // 默认 null 仅为兼容未传参的构造点，正式构造点应全部传齐。
    // m5：缺图标的按钮不再绘制空白占槽位（见 ToolbarRenderer
    // buildCenterButtons 的 mapNotNull 与 userCenterSlots 的过滤），
    // 缺默认图在 iconFor 记 toolbar_icon_missing。
    val symbol: Drawable? = null,
    val phrases: Drawable? = null,
    val voice: Drawable? = null,
    val cursor: Drawable? = null,
    val undo: Drawable? = null,
    val redo: Drawable? = null,
    val palette: Drawable? = null,
    val traditionalChinese: Drawable? = null,
    val commandPanel: Drawable? = null,
    val assistantPanel: Drawable? = null,
    val voicePlugin: Drawable? = null,
    val kbScreenshot: Drawable? = null,
    // 随机主题默认图：图标主题缺 toolbar.random_theme 槽时回落此图
    // （随包三套缺该槽，不编造素材）；有槽图时覆盖链优先。
    val randomTheme: Drawable? = null,
)
