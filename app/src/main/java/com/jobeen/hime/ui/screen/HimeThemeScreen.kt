// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.Palette
import android.app.Activity
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.AppAppearanceMode
import com.jobeen.hime.ui.theme.AppAppearanceState
import com.jobeen.hime.ui.theme.HimePalette
import com.jobeen.hime.ui.theme.HimePalettes
import com.jobeen.hime.ui.theme.HimeThemeSettings
import com.jobeen.hime.ui.theme.LiquidGlassMode
import com.jobeen.hime.ui.theme.TabAnimation
import com.jobeen.hime.ui.theme.prism.PrismMetrics
import com.jobeen.hime.ui.theme.prism.PrismSlider
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.rememberLauncherIconPainter

/** 相对亮度：判断当前深浅，决定小屏预览与勾选色。 */
private fun Color.luminanceH(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/**
 * 主题设置页（对齐 Jime `PrismThemePage`，从「关于 → 主题」进）。
 *
 * 六组：主题模式／深色模式／主题色／导航栏／液态玻璃／字号。
 * 每一项是「小屏预览 + 名称 + 选中勾」——点下去长什么样，不用退出去看。
 *
 * Jime 的「标签动画」没有移植：Hime 的五个页签是固定分类入口，
 * 不换页、不做转场，留着会是一个点了没反应的开关。
 */
@Composable
fun HimeThemeScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    HimeThemeSettings.ensureLoaded(context)
    // 主题模式：本页持有状态，点选即时重组（AppAppearanceState 通知 ImeTheme 换色）。
    var mode by remember { mutableStateOf(AppAppearance.getMode(context)) }
    val dark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
    val accent = MaterialTheme.colorScheme.primary
    var launcherIcon by remember { mutableStateOf(LauncherIcon.getSelected(context)) }
    var showIconDialog by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf(AppLanguage.selectedTag(context)) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    val languageLabels = listOf(stringResource(R.string.language_follow_system), "简体中文", "English")

    SettingsPageScaffold(title = stringResource(R.string.about_theme_entry), onBack = onBack) {
        // ---- 主题模式 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_mode)) {
            ChoiceRow(
                label = stringResource(R.string.theme_mode_follow),
                selected = mode == AppAppearanceMode.FOLLOW_SYSTEM,
                onClick = { AppAppearanceState.setMode(context, AppAppearanceMode.FOLLOW_SYSTEM); mode = AppAppearanceMode.FOLLOW_SYSTEM },
            ) { MiniScreenThumb(dark = dark, accent = accent, split = true) }

            ChoiceRow(
                label = stringResource(R.string.theme_mode_monet),
                selected = mode == AppAppearanceMode.MONET,
                onClick = { AppAppearanceState.setMode(context, AppAppearanceMode.MONET); mode = AppAppearanceMode.MONET },
            ) { MiniScreenThumb(dark = dark, accent = dynamicPrimary(accent), split = true) }

            ChoiceRow(
                label = stringResource(R.string.theme_mode_light),
                selected = mode == AppAppearanceMode.LIGHT,
                onClick = { AppAppearanceState.setMode(context, AppAppearanceMode.LIGHT); mode = AppAppearanceMode.LIGHT },
            ) { MiniScreenThumb(dark = false, accent = accent) }

            ChoiceRow(
                label = stringResource(R.string.theme_mode_dark),
                selected = mode == AppAppearanceMode.DARK,
                onClick = { AppAppearanceState.setMode(context, AppAppearanceMode.DARK); mode = AppAppearanceMode.DARK },
            ) { MiniScreenThumb(dark = true, accent = accent) }
        }

        // ---- 深色模式 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_dark)) {
            ChoiceRow(
                label = stringResource(R.string.theme_dark_standard),
                selected = !HimeThemeSettings.pureBlack,
                onClick = { HimeThemeSettings.setPureBlack(context, false) },
            ) { MiniScreenThumb(dark = true, accent = accent) }

            ChoiceRow(
                label = stringResource(R.string.theme_dark_pure_black),
                selected = HimeThemeSettings.pureBlack,
                onClick = { HimeThemeSettings.setPureBlack(context, true) },
            ) { MiniScreenThumb(dark = true, accent = accent, pureBlack = true) }
        }

        // ---- 主题色 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_palette)) {
            PaletteRow()
        }

        // ---- 导航栏 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_nav)) {
            ChoiceRow(
                label = stringResource(R.string.theme_nav_floating),
                selected = HimeThemeSettings.floatingBar,
                onClick = { HimeThemeSettings.setFloatingBar(context, true) },
            ) { MiniScreenThumb(dark = dark, accent = accent, floatingBar = true) }

            ChoiceRow(
                label = stringResource(R.string.theme_nav_docked),
                selected = !HimeThemeSettings.floatingBar,
                onClick = { HimeThemeSettings.setFloatingBar(context, false) },
            ) { MiniScreenThumb(dark = dark, accent = accent, floatingBar = false) }
        }

        // ---- 标签动画（对齐 Jime 主题页同一组：滑动／淡入）----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_tab_anim)) {
            TabAnimation.entries.forEach { item ->
                ChoiceRow(
                    label = item.label,
                    selected = HimeThemeSettings.tabAnimation == item,
                    onClick = { HimeThemeSettings.setTabAnimation(context, item) },
                ) { MiniScreenThumb(dark = dark, accent = accent) }
            }
        }

        // ---- 液态玻璃 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_glass)) {
            LiquidGlassMode.entries.forEach { item ->
                ChoiceRow(
                    label = item.label,
                    selected = HimeThemeSettings.liquidGlass == item,
                    onClick = { HimeThemeSettings.setLiquidGlass(context, item) },
                ) {
                    MiniScreenThumb(
                        dark = dark,
                        accent = accent,
                        glass = item != LiquidGlassMode.NONE,
                        ultra = item == LiquidGlassMode.ULTRA,
                    )
                }
            }
        }

        // ---- 字号 ----
        ScreenComponent.SettingsGroup(stringResource(R.string.theme_group_font)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${(HimeThemeSettings.textScale * 100).toInt()}%",
                    fontSize = ScreenComponent.rowSubFontSize,
                    color = prismColors.label,
                    modifier = Modifier.width(56.dp),
                )
                PrismSlider(
                    value = HimeThemeSettings.textScale,
                    onValueChange = { HimeThemeSettings.setTextScale(context, it) },
                    valueRange = 0.85f..1.3f,
                    // 0.05 一档，0.85→1.30 共 9 个间隔。
                    steps = 8,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 桌面图标／应用语言：原「应用外观」页内两项移入本页（2026-12-12
        // Jobeen 定：应用外观与本页主题模式重复，只留一份；无组标题）。
        // 裸卡无组头承担组间距，须自带与组间同值的上间距，否则与
        // 上一张字号卡贴合（玻璃边光下观感即重叠）。
        Spacer(Modifier.height(16.dp))
        GroupCard {
            NavRow(
                title = stringResource(R.string.launcher_icon_title),
                subtitle = LauncherIcon.displayName(context, launcherIcon),
                onClick = { showIconDialog = true },
                trailing = {
                    Image(
                        painter = rememberLauncherIconPainter(launcherIcon),
                        contentDescription = null,
                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                            .background(prismColors.fill)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp)),
                    )
                },
            )
            NavRow(
                title = stringResource(R.string.app_language),
                subtitle = languageLabels[
                    AppLanguage.supportedTags.indexOf(AppLanguage.normalizeTag(language)).coerceAtLeast(0)
                ],
                onClick = { showLanguageDialog = true },
            )
        }

        Spacer(Modifier.height(12.dp))
    }

    if (showIconDialog) {
        val iconOptions = remember { LauncherIcon.SLUGS.map { it to LauncherIcon.displayName(context, it) } }
        IconPickerDialog(
            title = stringResource(R.string.launcher_icon_title),
            options = iconOptions,
            selectedIndex = LauncherIcon.SLUGS.indexOf(launcherIcon),
            onSelect = { index ->
                // 显式选择获胜，不被图标主题应用覆写（原应用外观页口径）。
                LauncherIcon.setSelected(context, LauncherIcon.SLUGS[index], explicit = true)
                launcherIcon = LauncherIcon.SLUGS[index]
                showIconDialog = false
            },
            onDismiss = { showIconDialog = false },
        )
    }
    if (showLanguageDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.app_language),
            options = languageLabels,
            selectedIndex = AppLanguage.supportedTags.indexOf(AppLanguage.normalizeTag(language)).coerceAtLeast(0),
            onSelect = { index ->
                if (AppLanguage.select(context, AppLanguage.supportedTags[index])) {
                    language = AppLanguage.supportedTags[index]
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        (context as? Activity)?.recreate()
                    }
                }
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }
}

/** 一行选择项：小屏预览 + 名称 + 选中勾。 */
@Composable
private fun ChoiceRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    thumb: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PrismMetrics.listRowMinHeight)
            // selectable 而不是 clickable：单选行必须带 Selected 语义，
            // 否则 TalkBack 读不出「已选中」，自动化巡检也会把它当普通行去点。
            .selectable(
                selected = selected,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(vertical = PrismMetrics.listTwoLineRowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(56.dp)) { thumb() }
        Spacer(Modifier.width(PrismMetrics.listLeadingTitleGap))
        Text(
            text = label,
            style = prismType.body,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 八套配色圆点。 */
@Composable
private fun PaletteRow() {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        // 自适应铺满：9 个色点在小屏（320dp）上按 9dp 间距会溢出，
        // SpaceBetween 让它们始终塞得下。
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HimePalettes.forEachIndexed { index, palette ->
            PaletteDot(
                palette = palette,
                selected = HimeThemeSettings.paletteIndex == index,
                onClick = { HimeThemeSettings.setPalette(context, index) },
            )
        }
    }
}

@Composable
private fun PaletteDot(palette: HimePalette, selected: Boolean, onClick: () -> Unit) {
    // 莫奈格显示壁纸真实主色，否则看不出它和固定色的区别。
    val dotColor = if (palette.dynamic) dynamicPrimary(palette.accent) else palette.accent
    Box(
        modifier = Modifier
            .size(if (selected) 30.dp else 24.dp)
            .clip(RoundedCornerShape(50))
            .background(dotColor)
            .then(
                // 选中用外描边：莫奈格的点本身就是 primary，套同色环等于没提示。
                if (selected) {
                    Modifier.border(2.dp, prismColors.label, RoundedCornerShape(50))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
    )
}

/** 莫奈（动态取色）的主色：S+ 取壁纸主色，低版本／取不到时用兜底色。 */
@Composable
private fun dynamicPrimary(fallback: Color): Color {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.background.luminanceH() < 0.35f
    return remember(dark) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            runCatching {
                if (dark) {
                    androidx.compose.material3.dynamicDarkColorScheme(context).primary
                } else {
                    androidx.compose.material3.dynamicLightColorScheme(context).primary
                }
            }.getOrDefault(fallback)
        } else {
            fallback
        }
    }
}

/**
 * 小屏预览：一张 3:4 的迷你页面，画三行列表 + 一条底栏。
 * 深浅、纯黑、悬浮/停靠、玻璃/纯色、极致档都直接影响这一小块，
 * 于是「这一项选下去长什么样」不用点进去就能看到。
 */
@Composable
private fun MiniScreenThumb(
    dark: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    pureBlack: Boolean = false,
    floatingBar: Boolean = true,
    glass: Boolean = true,
    ultra: Boolean = false,
    split: Boolean = false,
    selectedIndex: Int = 1,
) {
    Box(
        modifier
            .height(30.dp)
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(7.dp)),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawMiniScreen(
                dark = dark,
                accent = accent,
                pureBlack = pureBlack,
                floatingBar = floatingBar,
                glass = glass,
                ultra = ultra,
                split = split,
                selectedIndex = selectedIndex,
            )
        }
    }
}

private fun DrawScope.drawMiniScreen(
    dark: Boolean,
    accent: Color,
    pureBlack: Boolean,
    floatingBar: Boolean,
    glass: Boolean,
    ultra: Boolean,
    split: Boolean,
    selectedIndex: Int,
) {
    val w = size.width
    val h = size.height
    val radius = w * 0.10f
    val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(radius))) }
    clipPath(clip) {
        if (split) {
            drawScreenBody(0f, w / 2f, h, false, accent, false, glass, ultra, selectedIndex, floatingBar)
            drawScreenBody(w / 2f, w / 2f, h, true, accent, pureBlack, glass, ultra, selectedIndex, floatingBar)
        } else {
            drawScreenBody(0f, w, h, dark, accent, pureBlack, glass, ultra, selectedIndex, floatingBar)
        }
    }
    drawRoundRect(
        color = if (dark) Color.White.copy(alpha = 0.18f) else Color.Black.copy(alpha = 0.12f),
        cornerRadius = CornerRadius(radius),
        style = Stroke(width = 1f),
    )
    // 玻璃档位多一道内侧边光，纯色档位没有——这正是两者的差别。
    if (glass) {
        drawRoundRect(
            color = Color.White.copy(alpha = if (dark) 0.24f else 0.60f),
            topLeft = Offset(0.6f, 0.6f),
            size = Size(w - 1.2f, h - 1.2f),
            cornerRadius = CornerRadius(radius),
            style = Stroke(width = 1.2f),
        )
    }
}

private fun DrawScope.drawScreenBody(
    x: Float,
    width: Float,
    h: Float,
    dark: Boolean,
    accent: Color,
    pureBlack: Boolean,
    glass: Boolean,
    ultra: Boolean,
    selectedIndex: Int,
    floatingBar: Boolean,
) {
    val baseTop = when {
        dark && pureBlack -> Color(0xFF000000)
        dark -> lerp(Color(0xFF0D1319), accent, if (ultra) 0.26f else 0.16f)
        else -> lerp(Color(0xFFFFFFFF), accent, if (ultra) 0.20f else 0.12f)
    }
    val baseBottom = when {
        dark && pureBlack -> Color(0xFF000000)
        dark -> lerp(Color(0xFF141B22), accent, 0.06f)
        else -> lerp(Color(0xFFE7EEF6), accent, if (ultra) 0.30f else 0.20f)
    }
    drawRect(
        brush = Brush.verticalGradient(listOf(baseTop, baseBottom)),
        topLeft = Offset(x, 0f),
        size = Size(width, h),
    )
    val rowColor = when {
        dark -> Color.White.copy(alpha = if (glass) 0.13f else 0.09f)
        else -> Color.White.copy(alpha = if (glass) 0.78f else 0.95f)
    }
    val padX = width * 0.10f
    val rowH = h * 0.085f
    var y = h * 0.16f
    repeat(3) {
        drawRoundRect(
            color = rowColor,
            topLeft = Offset(x + padX, y),
            size = Size(width - padX * 2f, rowH),
            cornerRadius = CornerRadius(rowH * 0.35f),
        )
        y += rowH + h * 0.055f
    }
    val barH = h * 0.115f
    val barY = h - barH - (if (floatingBar) h * 0.045f else 0f)
    val barX = if (floatingBar) x + padX else x
    val barW = if (floatingBar) width - padX * 2f else width
    val barColor = when {
        dark -> Color.White.copy(alpha = if (glass) 0.16f else 0.10f)
        else -> Color.White.copy(alpha = if (glass) 0.85f else 1f)
    }
    val barRadius = if (floatingBar) barH / 2f else 0f
    drawRoundRect(
        color = barColor,
        topLeft = Offset(barX, barY),
        size = Size(barW, barH),
        cornerRadius = CornerRadius(barRadius),
    )
    if (glass) {
        drawRoundRect(
            color = Color.White.copy(alpha = if (dark) 0.30f else 0.85f),
            topLeft = Offset(barX + 0.5f, barY + 0.5f),
            size = Size(barW - 1f, barH - 1f),
            cornerRadius = CornerRadius(barRadius),
            style = Stroke(width = 1f),
        )
    }
    // 选中页签胶囊。
    val slot = barW / 5f
    val pillW = slot * 0.92f
    val pillX = barX + slot * selectedIndex + (slot - pillW) / 2f
    drawRoundRect(
        color = accent.copy(alpha = if (dark) 0.45f else 0.30f),
        topLeft = Offset(pillX, barY + barH * 0.14f),
        size = Size(pillW, barH * 0.72f),
        cornerRadius = CornerRadius(barH * 0.36f),
    )
}
