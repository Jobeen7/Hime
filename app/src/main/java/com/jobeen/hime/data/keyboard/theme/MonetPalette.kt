package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.RequiresApi

/**
 * Builds a keyboard palette from the system Material You (Monet) dynamic colors.
 * Falls back to a static Material 3 blue tone palette on devices below Android 12.
 */
object MonetPalette {
    const val ID = "monet"

    fun isDark(context: Context): Boolean =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /**
     * m3：深浅双轨统一——[dark] 未指定时仍读 configuration（兼容
     * WallpaperPalette 的强制深浅包装 Context）；真实 Context 的
     * 调用方须传 SkinColorMode.isDark(context)（UiModeManager 显式值
     * 优先，与快照路径同口径），否则系统刚切深色、回调仍报旧值的
     * 时间窗内莫奈底色与快照深浅差一帧（themeFor 同款竞态已修，
     * 莫奈此前未修）。
     */
    fun build(context: Context, dark: Boolean? = null): KeyboardColors.ColorScheme {
        val dark = dark ?: isDark(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return if (dark) DarkFallback else LightFallback
        }
        val base = runCatching { if (dark) dark(context) else light(context) }
            .getOrElse { if (dark) DarkFallback else LightFallback }
        // Monet 映射编辑器（E 组）：用户覆盖项套在默认方案上，
        // 解析不到的系统资源逐角色回落默认槽位（见 MonetMapping）。
        val mapping = MonetMappingPrefs.getMapping(context, dark)
        if (mapping.isEmpty()) return base
        return MonetMapping.applyTo(base, mapping) { resource ->
            MonetSystemColors.resolve(context, resource)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun light(context: Context): KeyboardColors.ColorScheme {
        // 键盘底板：neutral1_100，柔和浅灰底
        val background = context.getColor(android.R.color.system_neutral1_100)
        // 普通字母键：最亮表面 (neutral1_10 或 50)，在 100 底板上自然凸显
        val keyBackground = context.getColor(android.R.color.system_neutral1_10)
        val keyPressed = context.getColor(android.R.color.system_neutral2_200)
        // 2026-11-05：内置描边全部去掉（含回车强调键），三项描边透明。
        // 功能键（Shift/退格/符号）：使用 accent2_100 赋予温和的莫奈次级色调
        val specialBackground = context.getColor(android.R.color.system_accent2_100)
        val specialPressed = context.getColor(android.R.color.system_accent2_200)
        // 强调键（回车/搜索）：使用主色 accent1_600
        val accent = context.getColor(android.R.color.system_accent1_600)
        val accentPressed = context.getColor(android.R.color.system_accent1_700)
        // 文本与图标颜色
        val keyText = context.getColor(android.R.color.system_neutral1_900)
        val specialText = context.getColor(android.R.color.system_accent2_800)
        val accentText = context.getColor(android.R.color.system_accent1_0)
        val altText = context.getColor(android.R.color.system_neutral2_500)

        return KeyboardColors.ColorScheme(
            keyBackground = keyBackground,
            keyPressed = keyPressed,
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyBackground = specialBackground,
            specialKeyPressed = specialPressed,
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = accent,
            accentKeyPressed = accentPressed,
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = keyText,
            specialKeyText = specialText,
            accentKeyText = accentText,
            altText = altText,
            background = background,
            surfaceStyle = KeyboardColors.SurfaceStyle.Raised,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = background,
                toolbarText = keyText,
                toolbarActived = accent,
                toolbarIcon = specialText,
                // 候选栏与键盘底板融为一体，避免与第一排悬浮按键粘连
                candidateBackground = background,
                candidateText = keyText,
                candidateIndex = altText,
                candidateDivider = withAlpha(100, altText),
                selectedCandidateText = 0xFF23C891.toInt(),
                toolbarPressed = keyPressed,
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = keyBackground,
                textColor = keyText,
                secondaryTextColor = altText,
            ),
            toastBackground = context.getColor(android.R.color.system_neutral2_800),
            toastText = context.getColor(android.R.color.system_neutral1_50),
        )
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun dark(context: Context): KeyboardColors.ColorScheme {
        // 键盘底板：最深层级 (neutral1_900)
        val background = context.getColor(android.R.color.system_neutral1_900)

        // 普通字母键：比底板高一阶 (neutral1_800)
        val keyBackground = context.getColor(android.R.color.system_neutral1_800)
        val keyPressed = context.getColor(android.R.color.system_neutral1_700)

        // 功能键：使用 accent2_700，在明度和莫奈色相上同时与普通键(800)拉开层次
        val specialBackground = context.getColor(android.R.color.system_accent2_700)
        val specialPressed = context.getColor(android.R.color.system_accent2_600)

        // 强调键（回车/搜索）：深色模式下使用高明度低饱和的 accent1_200
        val accent = context.getColor(android.R.color.system_accent1_200)
        val accentPressed = context.getColor(android.R.color.system_accent1_300)

        // 文本与图标颜色
        val keyText = context.getColor(android.R.color.system_neutral1_100)
        val specialText = context.getColor(android.R.color.system_accent2_100)
        val accentText = context.getColor(android.R.color.system_accent1_800)
        val altText = context.getColor(android.R.color.system_neutral2_400)

        return KeyboardColors.ColorScheme(
            keyBackground = keyBackground,
            keyPressed = keyPressed,
            keyBorderStroke = 0x00000000.toInt(),
            specialKeyBackground = specialBackground,
            specialKeyPressed = specialPressed,
            specialKeyBorderStroke = 0x00000000.toInt(),
            accentKeyBackground = accent,
            accentKeyPressed = accentPressed,
            accentKeyBorderStroke = 0x00000000.toInt(),
            keyText = keyText,
            specialKeyText = specialText,
            accentKeyText = accentText,
            altText = altText,
            background = background,
            surfaceStyle = KeyboardColors.SurfaceStyle.Raised,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = background,
                toolbarText = keyText,
                toolbarActived = accent,
                toolbarIcon = specialText,
                candidateBackground = background,
                candidateText = keyText,
                candidateIndex = altText,
                candidateDivider = withAlpha(100, altText),
                selectedCandidateText = 0xFF23C891.toInt(),
                toolbarPressed = keyPressed,
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = keyBackground,
                textColor = keyText,
                secondaryTextColor = altText,
            ),
            toastBackground = context.getColor(android.R.color.system_neutral2_700),
            toastText = context.getColor(android.R.color.system_neutral1_50),
        )
    }

    private fun withAlpha(alpha: Int, color: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

    val LightFallback = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFDFBFF.toInt(),
        keyPressed = 0xFFE2E2EC.toInt(),
        // 2026-11-05：内置描边全部去掉（含回车强调键），三项描边透明。
        keyBorderStroke = 0x00000000.toInt(),
        specialKeyBackground = 0xFFDCE2F9.toInt(),
        specialKeyPressed = 0xFFC6CEEB.toInt(),
        specialKeyBorderStroke = 0x00000000.toInt(),
        accentKeyBackground = 0xFF415F91.toInt(),
        accentKeyPressed = 0xFF334E80.toInt(),
        accentKeyBorderStroke = 0x00000000.toInt(),
        keyText = 0xFF1A1B20.toInt(),
        specialKeyText = 0xFF293248.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF74777F.toInt(),
        background = 0xFFEEF0F8.toInt(),
        surfaceStyle = KeyboardColors.SurfaceStyle.Raised,
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFFEEF0F8.toInt(),
            toolbarText = 0xFF1A1B20.toInt(),
            toolbarActived = 0xFF415F91.toInt(),
            toolbarIcon = 0xFF293248.toInt(),
            candidateBackground = 0xFFEEF0F8.toInt(),
            candidateText = 0xFF1A1B20.toInt(),
            candidateIndex = 0xFF74777F.toInt(),
            candidateDivider = 0x6474777F.toInt(),
            selectedCandidateText = 0xFF23C891.toInt(),
            toolbarPressed = 0xFFE2E2EC.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFFFDFBFF.toInt(),
            textColor = 0xFF1A1B20.toInt(),
            secondaryTextColor = 0xFF74777F.toInt(),
        ),
        toastBackground = 0xFF303034.toInt(),
        toastText = 0xFFF2F0F4.toInt(),
    )

    val DarkFallback = KeyboardColors.ColorScheme(
        keyBackground = 0xFF1E1F25.toInt(),
        keyPressed = 0xFF2E3036.toInt(),
        // 2026-11-05：内置描边全部去掉（含回车强调键），三项描边透明。
        keyBorderStroke = 0x00000000.toInt(),
        specialKeyBackground = 0xFF343C52.toInt(),
        specialKeyPressed = 0xFF444D66.toInt(),
        specialKeyBorderStroke = 0x00000000.toInt(),
        accentKeyBackground = 0xFFAAC7FF.toInt(),
        accentKeyPressed = 0xFFC4D4F4.toInt(),
        accentKeyBorderStroke = 0x00000000.toInt(),
        keyText = 0xFFE3E2E6.toInt(),
        specialKeyText = 0xFFDAE2F9.toInt(),
        accentKeyText = 0xFF11294B.toInt(),
        altText = 0xFF8E9099.toInt(),
        background = 0xFF111318.toInt(),
        surfaceStyle = KeyboardColors.SurfaceStyle.Raised,
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFF111318.toInt(),
            toolbarText = 0xFFE3E2E6.toInt(),
            toolbarActived = 0xFFAAC7FF.toInt(),
            toolbarIcon = 0xFFDAE2F9.toInt(),
            candidateBackground = 0xFF111318.toInt(),
            candidateText = 0xFFE3E2E6.toInt(),
            candidateIndex = 0xFF8E9099.toInt(),
            candidateDivider = 0x648E9099.toInt(),
            selectedCandidateText = 0xFF23C891.toInt(),
            toolbarPressed = 0xFF2E3036.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFF1E1F25.toInt(),
            textColor = 0xFFE3E2E6.toInt(),
            secondaryTextColor = 0xFF8E9099.toInt(),
        ),
        toastBackground = 0xFF2E3036.toInt(),
        toastText = 0xFFF2F0F4.toInt(),
    )
}