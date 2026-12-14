// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数字键盘面配色决议（照来源仓数字面口径）：只认内置主题
 * （颜色模式槽位）+ 莫奈动态色板 + 用户圆角/键距，不叠皮肤
 * 快照、编辑器草稿、主题包家族与外观层。暗夜下数字键与功能键
 * 同色（全键统一深灰、黑底），与来源仓数字面一致。
 */
class KeyboardColorsBuiltinResolveTest {

    @Test
    fun amoled_numberFaceUniformDarkGrayOnBlack() {
        val scheme = KeyboardColors.builtinScheme(
            KeyboardThemePresets.Amoled, monetScheme = null,
            userRadius = 5f, userHMargin = 3f, userVMargin = 4f,
        )
        assertEquals(0xFF3A3A3C.toInt(), scheme.keyBackground)
        // 功能键（退格/清空/底行/左侧栏）与数字键同色，无强调色差。
        assertEquals(scheme.keyBackground, scheme.specialKeyBackground)
        assertEquals(scheme.keyPressed, scheme.specialKeyPressed)
        assertEquals(0xFF000000.toInt(), scheme.background)
        assertEquals(0xFFFFFFFF.toInt(), scheme.keyText)
        assertEquals(scheme.keyText, scheme.specialKeyText)
    }

    @Test
    fun light_numberFaceUniformWhite() {
        val scheme = KeyboardColors.builtinScheme(
            KeyboardThemePresets.Light, monetScheme = null,
            userRadius = 5f, userHMargin = 3f, userVMargin = 4f,
        )
        assertEquals(scheme.keyBackground, scheme.specialKeyBackground)
        assertEquals(0xFFFFFFFF.toInt(), scheme.keyBackground)
    }

    @Test
    fun monet_usesDynamicPaletteScheme() {
        val monet = KeyboardThemePresets.Amoled.colors.copy(
            keyBackground = 0xFF112233.toInt(),
        )
        val scheme = KeyboardColors.builtinScheme(
            KeyboardThemePresets.Monet, monetScheme = monet,
            userRadius = 5f, userHMargin = 3f, userVMargin = 4f,
        )
        assertEquals(0xFF112233.toInt(), scheme.keyBackground)
    }

    @Test
    fun userRadiusAndGapsApplied() {
        val scheme = KeyboardColors.builtinScheme(
            KeyboardThemePresets.Amoled, monetScheme = null,
            userRadius = 9f, userHMargin = 2f, userVMargin = 6f,
        )
        assertEquals(9f, scheme.cornerRadius, 0f)
        assertEquals(2f, scheme.keyHMargin, 0f)
        assertEquals(6f, scheme.keyVMargin, 0f)
    }

    @Test
    fun builtinSchemeCarriesNoSkinLayers() {
        // 无背景图/玻璃/阴影/字号缩放：风景键帽与快照层不进数字面。
        val scheme = KeyboardColors.builtinScheme(
            KeyboardThemePresets.Amoled, monetScheme = null,
            userRadius = 5f, userHMargin = 3f, userVMargin = 4f,
        )
        assertNull(scheme.backgroundImageAsset)
        assertTrue(!scheme.glassEnabled)
        assertNull(scheme.keyShadowColor)
        assertEquals(1f, scheme.keyTextScale, 0f)
    }
}
