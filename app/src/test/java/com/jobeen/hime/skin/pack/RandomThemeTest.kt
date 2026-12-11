// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.appearance.WallpaperPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 随机主题生成与评分单测（C4）：
 * 生成器产出合法包（21 必填角色齐全、全不透明、文字对比度过门槛），
 * 评分函数与手工算值一致。纯函数，不碰磁盘、不读 assets。
 */
class RandomThemeTest {

    /** 全黑底 + 全白字的手工包：对比度 21.0（满分）、色相满分、饱和度 67、明度 50、总分 83。 */
    private fun blackPack(isDark: Boolean = true): ThemePack {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        val colors = LinkedHashMap<String, Int>()
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) {
            colors[role] = when (role) {
                "keyTextColor", "altKeyTextColor", "accentKeyTextColor",
                "candidateTextColor", "candidateLabelColor", "candidateCommentColor",
                "popupTextColor", "genericActiveForegroundColor",
                -> white
                else -> black
            }
        }
        return ThemePack(
            skinId = "pack:test-black",
            assetPath = "",
            name = "Test Black",
            isDark = isDark,
            version = "",
            colors = colors,
            backgroundImage = null,
        )
    }

    @Test fun generatedPackHasAllRequiredRoles() {
        for (seed in 0L..9L) {
            for (isDark in listOf(true, false)) {
                val pack = generateRandomThemePack(Random(seed), isDark)
                assertEquals(
                    "seed=$seed isDark=$isDark",
                    ThemePackParser.REQUIRED_COLOR_ROLES.sorted(),
                    pack.colors.keys.filter { it in ThemePackParser.REQUIRED_COLOR_ROLES }.sorted(),
                )
                for ((role, value) in pack.colors) {
                    assertEquals("seed=$seed role=$role must be opaque", 0xFF, (value ushr 24) and 0xFF)
                }
                assertTrue(pack.skinId, pack.skinId.startsWith(RandomTheme.RANDOM_THEME_ID_PREFIX))
                assertEquals(isDark, pack.isDark)
            }
        }
    }

    @Test fun generatedTextPairsMeetContrastGate() {
        for (seed in 0L..19L) {
            for (isDark in listOf(true, false)) {
                val pack = generateRandomThemePack(Random(seed), isDark)
                fun ratio(fg: String, bg: String): Double {
                    val fgColor = pack.color(fg)!!
                    val bgColor = pack.color(bg)!!
                    return WallpaperPalette.contrastRatio(fgColor, bgColor)
                }
                // 主文字（WCAG AA 正常字 4.5）：黑/白二选一取高者，数学上恒 ≥ 4.58。
                assertTrue("seed=$seed dark=$isDark key", ratio("keyTextColor", "keyBackgroundColor") >= 4.5)
                assertTrue("seed=$seed dark=$isDark alt", ratio("altKeyTextColor", "altKeyBackgroundColor") >= 4.5)
                assertTrue("seed=$seed dark=$isDark accent", ratio("accentKeyTextColor", "accentKeyBackgroundColor") >= 4.5)
                assertTrue("seed=$seed dark=$isDark candidate", ratio("candidateTextColor", "popupBackgroundColor") >= 4.5)
                // 次文字（大号字/组件 3.0，与 WallpaperPalette.MIN_CONTRAST 同口径）。
                assertTrue("seed=$seed dark=$isDark label", ratio("candidateLabelColor", "popupBackgroundColor") >= 3.0)
                assertTrue("seed=$seed dark=$isDark comment", ratio("candidateCommentColor", "popupBackgroundColor") >= 3.0)
            }
        }
    }

    @Test fun sameSeedSamePack() {
        val a = generateRandomThemePack(Random(42), true)
        val b = generateRandomThemePack(Random(42), true)
        assertEquals(a, b)
    }

    @Test fun differentSeedsDiffer() {
        val packs = (0L..5L).map { generateRandomThemePack(Random(it), true) }
        val keyBgs = packs.map { it.color("keyBackgroundColor") }.toSet()
        assertTrue(keyBgs.size > 1)
    }

    @Test fun generatedPackScoreMeetsContrastGate() {
        for (seed in 0L..19L) {
            val score = scoreThemePack(generateRandomThemePack(Random(seed), seed % 2L == 0L))
            // 最低文字对比度 ≥ 4.5 → 对比度分 ≥ (4.5-3.0)/4.0*100 = 37.5。
            assertTrue("seed=$seed contrast=${score.contrast}", score.contrast >= 37)
            assertTrue(score.overall in 0..100)
        }
    }

    @Test fun scoreMatchesHandComputedValues() {
        val score = scoreThemePack(blackPack())
        assertEquals(100, score.contrast)
        assertEquals(100, score.hue)
        assertEquals(67, score.saturation)
        assertEquals(50, score.lightness)
        assertEquals(83, score.overall)
    }

    @Test fun lowContrastPackScoresZeroContrast() {
        // 仅把键字/键底换成灰贴灰（对比度约 1.26），其余保持黑白。
        val colors = blackPack().colors.toMutableMap()
        colors["keyTextColor"] = 0xFF777777.toInt()
        colors["keyBackgroundColor"] = 0xFF888888.toInt()
        val pack = blackPack().copy(colors = colors)
        assertEquals(0, scoreThemePack(pack).contrast)
    }

    @Test fun hueScorePenalisesOffHarmonyAccent() {
        // 基色红（0°）、强调色 90°（既非类比 ≤45°、亦非互补 ≥135°）→ 色相分 53。
        val colors = blackPack().colors.toMutableMap()
        colors["keyBackgroundColor"] = hsvToArgb(0f, 0.2f, 0.2f)
        colors["backgroundColor"] = hsvToArgb(0f, 0.2f, 0.1f)
        colors["accentKeyBackgroundColor"] = hsvToArgb(90f, 0.7f, 0.5f)
        val pack = blackPack().copy(colors = colors)
        assertEquals(53, scoreThemePack(pack).hue)
    }

    @Test fun generatedPackConvertsToKeyboardTheme() {
        val theme = generateRandomThemePack(Random(7), true).toKeyboardTheme()
        assertTrue(theme.id, theme.id.startsWith(RandomTheme.RANDOM_THEME_ID_PREFIX))
        assertEquals("随机主题", theme.name)
    }

    @Test fun toKeyboardThemeRoundTripKeepsColors() {
        val pack = generateRandomThemePack(Random(3), false)
        val scheme = pack.toKeyboardTheme().colors
        assertEquals(pack.color("keyBackgroundColor"), scheme.keyBackground)
        assertEquals(pack.color("keyTextColor"), scheme.keyText)
        assertEquals(pack.color("accentKeyBackgroundColor"), scheme.accentKeyBackground)
        assertNotEquals(0, scheme.background)
    }
}
