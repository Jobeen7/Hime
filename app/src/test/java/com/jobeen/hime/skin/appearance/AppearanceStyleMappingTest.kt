// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.model.SkinStyle
import org.junit.Assert.assertEquals
import org.junit.Test

/** 外观样式 -> 键盘配色映射：角色落点、缺失回落、非法回落、描边门控。 */
class AppearanceStyleMappingTest {

    private fun baseScheme(): KeyboardColors.ColorScheme = KeyboardColors.ColorScheme(
        keyBackground = 0xFF111111.toInt(),
        keyPressed = 0xFF222222.toInt(),
        keyBorderStroke = 0xFF333333.toInt(),
        specialKeyBackground = 0xFF444444.toInt(),
        specialKeyPressed = 0xFF555555.toInt(),
        specialKeyBorderStroke = 0xFF666666.toInt(),
        accentKeyBackground = 0xFF777777.toInt(),
        accentKeyPressed = 0xFF888888.toInt(),
        accentKeyBorderStroke = 0xFF999999.toInt(),
        keyText = 0xFFAAAAAA.toInt(),
        specialKeyText = 0xFFBBBBBB.toInt(),
        accentKeyText = 0xFFCCCCCC.toInt(),
        altText = 0xFFDDDDDD.toInt(),
        background = 0xFFEEEEEE.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFFEEEEEE.toInt(),
            toolbarText = 0xFFAAAAAA.toInt(),
            toolbarActived = 0xFF777777.toInt(),
            toolbarIcon = 0xFFDDDDDD.toInt(),
            candidateBackground = 0xFFEEEEEE.toInt(),
            candidateText = 0xFFAAAAAA.toInt(),
            candidateIndex = 0xFFDDDDDD.toInt(),
            candidateDivider = 0xFF222222.toInt(),
            toolbarPressed = 0xFF222222.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFF111111.toInt(),
            textColor = 0xFFAAAAAA.toInt(),
            secondaryTextColor = 0xFFDDDDDD.toInt(),
        ),
    )

    private fun style() = SkinStyle(
        colors = mapOf(
            "panel" to "#010203", "key" to "#040506", "control" to "#070809",
            "accent" to "#0A0B0C", "accentText" to "#0D0E0F", "text" to "#101112",
            "secondaryText" to "#131415", "pressed" to "#161718", "selected" to "#191A1B",
            "border" to "#1C1D1E",
        ),
        darkColors = mapOf(
            "panel" to "#212223", "key" to "#242526", "control" to "#272829",
            "accent" to "#2A2B2C", "accentText" to "#2D2E2F", "text" to "#303132",
            "secondaryText" to "#333435", "pressed" to "#363738", "selected" to "#393A3B",
            "border" to "#3C3D3E",
        ),
        keycap = SkinStyle.Keycap(cornerRadius = 8.0, borderWidth = 1.0, shadow = "none"),
    )

    @Test
    fun mapsRolesToSchemeFields_lightAndDark() {
        val mapped = AppearanceStyleMapping.applyToScheme(baseScheme(), style(), dark = false)
        assertEquals(0xFF010203.toInt(), mapped.background)
        assertEquals(0xFF040506.toInt(), mapped.keyBackground)
        assertEquals(0xFF070809.toInt(), mapped.specialKeyBackground)
        assertEquals(0xFF0A0B0C.toInt(), mapped.accentKeyBackground)
        assertEquals(0xFF101112.toInt(), mapped.keyText)
        assertEquals(0xFF0D0E0F.toInt(), mapped.accentKeyText)
        assertEquals(0xFF131415.toInt(), mapped.altText)
        assertEquals(0xFF161718.toInt(), mapped.keyPressed)
        // E1 m6：功能键按压改取 "pressed"（与普通键按压同值），不再取 "selected"。
        assertEquals(0xFF161718.toInt(), mapped.specialKeyPressed)
        assertEquals(0xFF1C1D1E.toInt(), mapped.keyBorderStroke)
        assertEquals(0xFF010203.toInt(), mapped.panel.background)
        assertEquals(0xFF0A0B0C.toInt(), mapped.panel.toolbarActived)
        assertEquals(0xFF191A1B.toInt(), mapped.panel.preferredBackground)
        assertEquals(8f, mapped.cornerRadius)
        // 深浅切换取 darkColors。
        val dark = AppearanceStyleMapping.applyToScheme(baseScheme(), style(), dark = true)
        assertEquals(0xFF212223.toInt(), dark.background)
        assertEquals(0xFF2A2B2C.toInt(), dark.accentKeyBackground)
    }

    @Test
    fun missingRoleOrBadHex_keepsBase_borderWidthZeroHidesStroke() {
        val partial = SkinStyle(
            colors = mapOf("panel" to "#010203", "accent" to "not-a-color"),
            keycap = SkinStyle.Keycap(cornerRadius = 6.0, borderWidth = 0.0),
        )
        val mapped = AppearanceStyleMapping.applyToScheme(baseScheme(), partial, dark = false)
        assertEquals(0xFF010203.toInt(), mapped.background)
        assertEquals(0xFF777777.toInt(), mapped.accentKeyBackground)
        assertEquals(0xFF111111.toInt(), mapped.keyBackground)
        assertEquals(0x00000000, mapped.keyBorderStroke)
        assertEquals(0x00000000, mapped.specialKeyBorderStroke)
        assertEquals(0x00000000, mapped.accentKeyBorderStroke)
        assertEquals(6f, mapped.cornerRadius)
    }

    @Test
    fun accentPressedStaysBaseline_specialPressedTakesPressed() {
        // E1 m6 取代 m-21：specialKeyPressed 改取 pressed（selected 只作
        // 首选底，作按压色极淡）；accentKeyPressed 故意不映射，保留基线值。
        val mapped = AppearanceStyleMapping.applyToScheme(baseScheme(), style(), dark = false)
        assertEquals(0xFF161718.toInt(), mapped.specialKeyPressed)
        assertEquals(0xFF888888.toInt(), mapped.accentKeyPressed)
        val dark = AppearanceStyleMapping.applyToScheme(baseScheme(), style(), dark = true)
        assertEquals(0xFF363738.toInt(), dark.specialKeyPressed)
        assertEquals(0xFF888888.toInt(), dark.accentKeyPressed)
    }
}
