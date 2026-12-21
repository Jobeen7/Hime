// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme.prism

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.pow

/**
 * 上游 / prism_ui 设计令牌的 Compose 移植。
 *
 * 来源（上游 仓库 concord-net/上游，2026-12 快照）：
 * - `plugins/prism_ui/lib/shape.dart`：AppCorner 圆角阶梯，listGroup＝26、alert＝34；
 * - `plugins/prism_ui/lib/metrics.dart`：列表行高 44、单行纵向 15.5、双行 10、
 *   行首字形槽 24、行内文字起点 40、分组间距 35、组标题下间距 6、页面左右边距 16/20；
 * - `plugins/prism_ui/lib/typography.dart`：AppTextStyle（iOS Dynamic Type）
 *   display40 / largeTitle34 / title1 28 / pageTitle24·600 / title2 22 / title3 20 /
 *   headline17·600 / body17 / callout16 / subheadline15 / footnote13 / caption1 12 / caption2 11；
 * - `plugins/prism_ui/lib/surface.dart`：page / card / block / inset 四级表面；
 * - `plugins/prism_ui/lib/liquid_glass.dart`：LiquidGlassStyle 预设（见 LiquidGlass.kt）。
 *
 * 这些是纯表现层常量，不含任何输入法行为；改数只影响观感。
 */
object PrismCorner {
    val xs = 4.dp
    val sm = 8.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 24.dp
    val xxl = 28.dp

    /** 分组列表（iOS 27 inset grouped）的卡片圆角。 */
    val listGroup = 22.dp

    /** 对话框圆角，比分组卡片更圆。 */
    val alert = 34.dp

    /** 菜单圆角（本地模型 HimeGlass.kt:21，Jime 无对应项）。 */
    val menu = 18.dp

    /** sheet 圆角（本地模型 HimeGlass.kt:22，Jime 无对应项）。 */
    val sheet = 28.dp
}

object PrismMetrics {
    /** 列表行最小高度（iOS 最小点按目标）。 */
    val listRowMinHeight = 50.dp

    /** 单行行内纵向留白。 */
    val listRowVerticalPadding = 15.5.dp

    /** 双行（标题＋副标题）行内纵向留白。 */
    val listTwoLineRowVerticalPadding = 8.dp

    /** 行首字形槽宽：字形居中，标题自 40 起。 */
    val listLeadingSlotWidth = 24.dp

    /** 行首字形与标题的间距。 */
    val listLeadingTitleGap = 16.dp

    /** 行左右内边距。 */
    val listRowHorizontalPadding = 24.dp

    /** 分组之间的间距（上一组卡片底到下一组标题顶）。 */
    val listSectionGap = 16.dp

    /** 组标题与组卡片之间的间距。 */
    val listHeaderGap = 6.dp

    /** 页面左右边距：窄屏 16，宽屏 20。 */
    val listMarginCompact = 16.dp
    val listMarginWide = 20.dp

    /** 页面内容在顶栏之下的起始间距。 */
    val appBarContentGap = 12.dp

    /** 分组卡内纵向留白（PrismCard 现行值，行纵向留白之外只算一次）。 */
    val cardVerticalPadding = 6.dp

    /** 组标题相对卡片左沿的缩进（页边距 16＋此 16＋8＝行文字 40 同线）。 */
    val sectionHeaderStartInset = 8.dp
}

/** prism_ui 的 AppTextStyle 阶梯（sp 直取 pt，行高按 leading 折算）。 */
@Immutable
data class PrismType(
    val display: TextStyle,
    val largeTitle: TextStyle,
    val title1: TextStyle,
    val title2: TextStyle,
    val title3: TextStyle,
    val pageTitle: TextStyle,
    val headline: TextStyle,
    val body: TextStyle,
    val callout: TextStyle,
    val subheadline: TextStyle,
    val footnote: TextStyle,
    val caption1: TextStyle,
    val caption2: TextStyle,
) {
    companion object {
        private fun style(size: Int, leading: Int, weight: FontWeight) = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = size.sp,
            lineHeight = leading.sp,
            fontWeight = weight,
            letterSpacing = 0.sp,
        )

        /** 与 prism_ui 的 _apply 同构：标题类加粗，正文常规。 */
        val Default = PrismType(
            display = style(40, 44, FontWeight.Bold),
            largeTitle = style(34, 41, FontWeight.Bold),
            title1 = style(28, 34, FontWeight.Bold),
            title2 = style(22, 28, FontWeight.Bold),
            title3 = style(20, 25, FontWeight.Normal),
            pageTitle = style(24, 30, FontWeight.SemiBold),
            headline = style(17, 22, FontWeight.SemiBold),
            body = style(17, 22, FontWeight.Normal),
            callout = style(16, 21, FontWeight.Normal),
            subheadline = style(15, 20, FontWeight.Normal),
            footnote = style(13, 18, FontWeight.Normal),
            caption1 = style(12, 16, FontWeight.Normal),
            caption2 = style(11, 13, FontWeight.Bold),
        )
    }
}

/**
 * prism_ui 的四级表面＋文字色，由当前 M3 配色推导（见 prismColorsOf），
 * 因此「动态取色」开关仍然生效：层级关系不变，色相跟着壁纸走。
 */
@Immutable
data class PrismColors(
    val page: Color,
    val card: Color,
    val block: Color,
    val inset: Color,
    val label: Color,
    val secondaryLabel: Color,
    val tertiaryLabel: Color,
    val separator: Color,
    val fill: Color,
    val isDark: Boolean,
)

/** 页面背景「极光场」：玻璃面板折射的底图。纯数据，可单测。 */
@Immutable
data class PrismAmbient(
    val base: Color,
    val topWash: Color,
    val blobs: List<AmbientBlob>,
)

@Immutable
data class AmbientBlob(
    /** 圆心相对位置（0..1）。 */
    val cx: Float,
    val cy: Float,
    /** 半径相对短边比例。 */
    val radius: Float,
    val color: Color,
)

object PrismTheme {
    val LocalColors = staticCompositionLocalOf { prismFallbackColors() }
    val LocalType = staticCompositionLocalOf { PrismType.Default }
}

/** 兜底配色：未被 ImeTheme 包裹时（预览、单测）也能取到不透明色值。 */
fun prismFallbackColors(): PrismColors = PrismColors(
    page = Color(0xFFEDF3F2),
    card = Color(0xFFFBFDFD),
    block = Color(0xFFE3EDEB),
    inset = Color(0xFFD7E4E2),
    label = Color(0xFF121C1B),
    // 与 prismColorsOf 浅色同式：onSurfaceVariantLight #4E5B59 向黑
    // lerp 0.38／0.25。旧值 #5E6C69／#606E6B 在 inset 面上只有
    // 4.21／4.08:1，过不了正文 4.5。
    secondaryLabel = Color(0xFF303837),
    tertiaryLabel = Color(0xFF3B4443),
    separator = Color(0x2E0B1F1C),
    fill = Color(0x140B1F1C),
    isDark = false,
)

val prismColors: PrismColors
    @Composable
    @ReadOnlyComposable
    get() = PrismTheme.LocalColors.current

val prismType: PrismType
    @Composable
    @ReadOnlyComposable
    get() = PrismTheme.LocalType.current

/**
 * 从当前 M3 配色推导四级表面，保持 上游 的层级关系
 * （浅色：页面 < 卡片；深色：页面 < 卡片，逐级抬升），
 * 同时让「动态取色」开关仍然生效。
 */
fun prismColorsOf(scheme: androidx.compose.material3.ColorScheme): PrismColors {
    val dark = scheme.background.luminance() < 0.35f
    return PrismColors(
        page = scheme.background,
        card = scheme.surface,
        block = scheme.surfaceContainerHigh,
        inset = scheme.surfaceContainerHighest,
        label = scheme.onSurface,
        // 参考图的说明字更亮：提亮次级/三级文字，改善可读性。
        // 浅色下 onSurfaceVariant@0.92 实测只有 3.13:1，
        // 改成不透明再压深 22%。
        secondaryLabel = if (dark) scheme.onSurfaceVariant.copy(alpha = 0.92f)
            else androidx.compose.ui.graphics.lerp(scheme.onSurfaceVariant, androidx.compose.ui.graphics.Color.Black, 0.38f),
        // 浅色下 0.82 的实际对比度只有 ~3.2:1，低于正文门槛；
        // 提到 0.90 后约 4.6:1，深色不受影响。
        tertiaryLabel = if (dark) scheme.onSurfaceVariant.copy(alpha = 0.82f)
            // 浅色 0.90 透明度实测只有 3.12:1，改成不透明再压深 25%
            else androidx.compose.ui.graphics.lerp(scheme.onSurfaceVariant, androidx.compose.ui.graphics.Color.Black, 0.25f),
        // 参考图卡片行间是浅色发丝线（白 ~16%），此前的深色 outlineVariant
        // 叠在深蓝玻璃上几乎看不见，改成白色低透明。
        separator = if (dark) Color(0x29FFFFFF)
            else scheme.outlineVariant.copy(alpha = 0.75f),
        fill = scheme.onSurface.copy(alpha = if (dark) 0.16f else 0.07f),
        isDark = dark,
    )
}

/** Keep small editor labels readable when the stored M3 foreground and page
 * background come from different color modes. Preserves a passing brand color. */
fun contrastSafeTextColor(background: Color, preferred: Color, minimumRatio: Float = 4.5f): Color {
    val opaqueBackground = background.compositeOver(Color.Black).copy(alpha = 1f)
    fun ratio(foreground: Color): Float {
        val visible = foreground.compositeOver(opaqueBackground)
        fun linear(color: Color): Float {
            fun channel(value: Float): Float =
                if (value <= 0.04045f) value / 12.92f else ((value + 0.055f) / 1.055f).pow(2.4f)
            return .2126f * channel(color.red) + .7152f * channel(color.green) + .0722f * channel(color.blue)
        }
        val high = maxOf(linear(visible), linear(opaqueBackground))
        val low = minOf(linear(visible), linear(opaqueBackground))
        return (high + 0.05f) / (low + 0.05f)
    }
    if (ratio(preferred) >= minimumRatio) return preferred
    return listOf(Color.Black, Color.White).maxBy { ratio(it) }
}

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue
