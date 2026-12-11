// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.core.content.edit
import com.jobeen.hime.ui.theme.prism.PrismThemeSettings

/**
 * 主题设置项（对齐 Jime `prism/PrismThemeSettings.kt` 的对应关系）：
 *
 * - 主题模式  跟随系统／莫奈／浅色／深色 → 复用已有的 [AppAppearanceMode]
 * - 深色模式  标准／纯黑               → [pureBlack]
 * - 液态玻璃  无／标准／极致            → [liquidGlass]
 * - 导航栏    悬浮／停靠               → [floatingBar]
 * - 字号      85%–130%                → [textScale]
 * - 主题色    九套配色                 → [palette]
 *
 * 单一数据源（批 2 A 组合并决定）：prism 层已入树的
 * [PrismThemeSettings] 与本对象五项（纯黑／悬浮栏／切页动画／液态玻璃／
 * 字号）同偏好文件、同键名（`app.pureBlack` 等）、同默认值与低内存判定，
 * 故五项不在此另存状态，全部委托 [PrismThemeSettings]——玻璃组件
 * （LiquidGlass／LiquidPrismDock）读的与主题页写的必须是同一份状态，
 * 双份持有会写一处、读另一处。枚举同理：[LiquidGlassMode]／
 * [TabAnimation] 是 prism 同名枚举的 typealias，与 GlassStyle 用的
 * 是同一个类型；标签取枚举的 `label`（中文原文），.11 尚无对应
 * strings 资源，不引不存在的 R.string。
 *
 * 配色是本对象自持的唯一新增状态：prism 的 PrismPalettes 以莫奈为
 * 默认（下标 0 动态取色），套到 .11 会让默认外观直接变壁纸色；
 * 这里第一格是 Hime 品牌色（深 #5FD3C4＝Color.kt PrimaryDark、
 * 浅 #00897B＝PrimaryLight），默认等于不加任何覆盖，.11 外观不变。
 * PrismPalettes／PrismPaletteStore 因此无调用方，待合入时删除，
 * 不保留双份配色表。
 *
 * 全部落盘到 `appearance_settings`，与 `app.mode` 同一个偏好文件；
 * 用 Compose 的 mutableStateOf 持有，点选即重组，不重建 Activity。
 */

/** 液态玻璃档位（prism 同名枚举的别名，同一类型）。 */
typealias LiquidGlassMode = com.jobeen.hime.ui.theme.prism.LiquidGlassMode

/** 切页动画（prism 同名枚举的别名，同一类型）。 */
typealias TabAnimation = com.jobeen.hime.ui.theme.prism.TabAnimation

/**
 * 一套强调色配色（对齐 Jime `PrismPalette`）。
 *
 * [accent] 是深色下的强调色；[accentLight] 是浅色下的强调色——浅色底上
 * 必须压深，否则 primary 上的白字对比度不够（Hime 原来的 PrimaryLight
 * 就是压深过的青绿，不是 PrimaryDark 的浅青）。
 */
data class HimePalette(
    val key: String,
    val label: String,
    val accent: Color,
    val accentLight: Color = lerp(accent, Color.Black, 0.30f),
    /** 莫奈：取系统壁纸主色，忽略 [accent]。 */
    val dynamic: Boolean = false,
)

/** 九套配色。第一格是 Hime 品牌色，等于不加任何覆盖。 */
val HimePalettes: List<HimePalette> = listOf(
    HimePalette(
        key = "brand",
        label = "松石绿",
        accent = Color(0xFF5FD3C4),
        accentLight = Color(0xFF00897B),
    ),
    HimePalette("monet", "莫奈", Color(0xFF9C8CF5), dynamic = true),
    HimePalette("iris", "鸢尾紫", Color(0xFFB49BF2)),
    HimePalette("clay", "暖陶棕", Color(0xFFD8A47F)),
    HimePalette("graphite", "石墨灰", Color(0xFF8E9698)),
    HimePalette("seasalt", "海盐青", Color(0xFF7FD3D8)),
    HimePalette("rose", "玫瑰粉", Color(0xFFF0A7BE)),
    HimePalette("amber", "琥珀金", Color(0xFFE8C476)),
    HimePalette("midnight", "午夜靛", Color(0xFF6E7BD6)),
)

object HimeThemeSettings {
    private const val PREFS = "appearance_settings"
    private const val K_PALETTE = "app.palette"

    /** 配色下标（[HimePalettes]）。 */
    var paletteIndex by mutableIntStateOf(0)
        private set

    /** 当前配色。 */
    val palette: HimePalette
        get() = HimePalettes.getOrElse(paletteIndex) { HimePalettes.first() }

    /** 深色模式是否走纯黑（OLED）。状态在 [PrismThemeSettings]，此处只转发。 */
    val pureBlack: Boolean
        get() = PrismThemeSettings.pureBlack

    /** 底栏是否悬浮（false＝贴底停靠，通栏）。 */
    val floatingBar: Boolean
        get() = PrismThemeSettings.floatingBar

    /** 切页动画：滑动／淡入。 */
    val tabAnimation: TabAnimation
        get() = PrismThemeSettings.tabAnimation

    /** 液态玻璃档位。 */
    val liquidGlass: LiquidGlassMode
        get() = PrismThemeSettings.liquidGlass

    /** 字号缩放（0.85–1.30）。 */
    val textScale: Float
        get() = PrismThemeSettings.textScale

    private var loaded = false

    fun ensureLoaded(context: Context) {
        // 五项委托项先加载（含低内存默认关玻璃判定），再读配色下标。
        PrismThemeSettings.ensureLoaded(context)
        if (loaded) return
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        paletteIndex = p.getInt(K_PALETTE, 0).coerceIn(0, HimePalettes.lastIndex)
        loaded = true
    }

    fun setPureBlack(context: Context, value: Boolean) =
        PrismThemeSettings.setPureBlack(context, value)

    fun setFloatingBar(context: Context, value: Boolean) =
        PrismThemeSettings.setFloatingBar(context, value)

    fun setTabAnimation(context: Context, value: TabAnimation) =
        PrismThemeSettings.setTabAnimation(context, value)

    fun setLiquidGlass(context: Context, value: LiquidGlassMode) =
        PrismThemeSettings.setLiquidGlass(context, value)

    fun setTextScale(context: Context, value: Float) =
        PrismThemeSettings.setTextScale(context, value)

    fun setPalette(context: Context, index: Int) {
        val clamped = index.coerceIn(0, HimePalettes.lastIndex)
        paletteIndex = clamped
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt(K_PALETTE, clamped)
        }
    }
}
