// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.model.SkinStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 壁纸取色纯函数：WCAG 对比度、审计、配色方案 -> 样式映射。 */
class WallpaperPaletteTest {

    private fun scheme(
        background: Int,
        keyBackground: Int,
        specialKeyBackground: Int,
        accentKeyBackground: Int,
        keyText: Int,
        altText: Int,
        accentKeyText: Int,
        keyPressed: Int,
        specialKeyPressed: Int,
        keyBorderStroke: Int = 0x00000000,
    ): KeyboardColors.ColorScheme = KeyboardColors.ColorScheme(
        keyBackground = keyBackground,
        keyPressed = keyPressed,
        keyBorderStroke = keyBorderStroke,
        specialKeyBackground = specialKeyBackground,
        specialKeyPressed = specialKeyPressed,
        specialKeyBorderStroke = keyBorderStroke,
        accentKeyBackground = accentKeyBackground,
        accentKeyPressed = accentKeyBackground,
        accentKeyBorderStroke = keyBorderStroke,
        keyText = keyText,
        specialKeyText = altText,
        accentKeyText = accentKeyText,
        altText = altText,
        background = background,
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = background,
            toolbarText = keyText,
            toolbarActived = accentKeyBackground,
            toolbarIcon = altText,
            candidateBackground = background,
            candidateText = keyText,
            candidateIndex = altText,
            candidateDivider = keyPressed,
            toolbarPressed = keyPressed,
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = keyBackground,
            textColor = keyText,
            secondaryTextColor = altText,
        ),
    )

    // E1：m5 —— 半透明先与不透明白底合成再算亮度（文档口径）。
    // 半透明黑 0x80000000 → 与白底 50% 合成得中灰 0.5，线性化后 ≈ 0.214。
    @Test
    fun luminance_compositesSemiTransparentOverWhite() {
        assertEquals(0.214, WallpaperPalette.luminance(0x80000000.toInt()), 0.002)
        assertEquals(1.0, WallpaperPalette.luminance(0x00000000.toInt()), 0.001)
        // 全不透明与旧算值一致。
        assertEquals(0.0, WallpaperPalette.luminance(0xFF000000.toInt()), 0.001)
    }

    @Test
    fun luminanceAndContrast_knownValues() {
        assertEquals(0.0, WallpaperPalette.luminance(0xFF000000.toInt()), 0.001)
        assertEquals(1.0, WallpaperPalette.luminance(0xFFFFFFFF.toInt()), 0.001)
        assertEquals(21.0, WallpaperPalette.contrastRatio(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals(1.0, WallpaperPalette.contrastRatio(0xFF112233.toInt(), 0xFF112233.toInt()), 0.001)
    }

    @Test
    fun audit_passesReadableStyle_flagsUnreadableText() {
        val good = SkinStyle(
            colors = mapOf(
                "panel" to "#ECEFEA", "key" to "#FFFFFF", "accent" to "#2A593F",
                "text" to "#191D1A", "secondaryText" to "#586159", "accentText" to "#FFFFFF",
                "control" to "#DDE3DA", "specialKeyText" to "#586159", "candidateText" to "#191D1A",
            ),
            darkColors = mapOf(
                "panel" to "#121513", "key" to "#454D47", "accent" to "#8FD7AA",
                "text" to "#E2E5E0", "secondaryText" to "#B4BEB5", "accentText" to "#003820",
                "control" to "#383E3A", "specialKeyText" to "#B4BEB5", "candidateText" to "#E2E5E0",
            ),
        )
        assertEquals(emptyList<WallpaperPalette.ContrastProblem>(), WallpaperPalette.audit(good))
        val bad = SkinStyle(
            colors = mapOf(
                "panel" to "#FFFFFF", "key" to "#FFFFFF", "accent" to "#FFFFFF",
                "text" to "#FFFFFF", "secondaryText" to "#FFFFFF", "accentText" to "#FFFFFF",
            ),
            darkColors = mapOf(
                "panel" to "#000000", "key" to "#000000", "accent" to "#000000",
                "text" to "#FFFFFF", "secondaryText" to "#FFFFFF", "accentText" to "#FFFFFF",
            ),
        )
        val issues = WallpaperPalette.audit(bad)
        assertTrue(issues.any { it.mode == "light" && it.fgRole == "text" })
        assertTrue(issues.any { it.mode == "light" && it.fgRole == "accentText" })
    }

    @Test
    fun styleFromSchemes_mapsRolesBothVariants() {
        val light = scheme(
            background = 0xFFECEFEA.toInt(),
            keyBackground = 0xFFFFFFFF.toInt(),
            specialKeyBackground = 0xFFDDE3DA.toInt(),
            accentKeyBackground = 0xFF2A593F.toInt(),
            keyText = 0xFF191D1A.toInt(),
            altText = 0xFF586159.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            keyPressed = 0xFFD2DDD3.toInt(),
            specialKeyPressed = 0xFFD8E6DB.toInt(),
        )
        val dark = scheme(
            background = 0xFF121513.toInt(),
            keyBackground = 0xFF454D47.toInt(),
            specialKeyBackground = 0xFF383E3A.toInt(),
            accentKeyBackground = 0xFF8FD7AA.toInt(),
            keyText = 0xFFE2E5E0.toInt(),
            altText = 0xFFB4BEB5.toInt(),
            accentKeyText = 0xFF003820.toInt(),
            keyPressed = 0xFF57635A.toInt(),
            specialKeyPressed = 0xFF1C3426.toInt(),
        )
        val style = WallpaperPalette.styleFromSchemes(light, dark, 5f)
        assertEquals("#FFECEFEA", style.colors["panel"])
        assertEquals("#FFFFFFFF", style.colors["key"])
        assertEquals("#FF2A593F", style.colors["accent"])
        assertEquals("#FF191D1A", style.colors["text"])
        // E1 m6：styleFromSchemes 补 specialKeyText/candidateText（与
        // applyToScheme 同口径）；"selected" 在 panel.preferredBackground
        // 为空时回落 specialKeyPressed（莫奈方案不设该字段）。
        assertEquals("#FF586159", style.colors["specialKeyText"])
        assertEquals("#FF191D1A", style.colors["candidateText"])
        assertEquals("#FFD8E6DB", style.colors["selected"])
        assertEquals("#FF121513", style.darkColors["panel"])
        assertEquals("#FF8FD7AA", style.darkColors["accent"])
        assertEquals(5.0, style.keycap.cornerRadius!!, 0.0)
        assertEquals(0.0, style.keycap.borderWidth!!, 0.0)
        assertTrue(style.validate().isEmpty())
    }

    @Test
    fun retryGate_blocksImmediateRetryAfterFailure() {
        // 2026-12-12 诊断包：取色失败后 4 秒内连点 6 次、刷 6 条日志。
        // 失败即停：冷却期内不重试（不取色、不记日志），过冷却才放行。
        val failedAt = 100_000L
        assertTrue(WallpaperPalette.shouldRetryPick(0L, failedAt))
        assertTrue(!WallpaperPalette.shouldRetryPick(failedAt, failedAt + 1_000L))
        assertTrue(
            !WallpaperPalette.shouldRetryPick(
                failedAt,
                failedAt + WallpaperPalette.PICK_RETRY_COOLDOWN_MS - 1L,
            ),
        )
        assertTrue(
            WallpaperPalette.shouldRetryPick(
                failedAt,
                failedAt + WallpaperPalette.PICK_RETRY_COOLDOWN_MS,
            ),
        )
    }
}
