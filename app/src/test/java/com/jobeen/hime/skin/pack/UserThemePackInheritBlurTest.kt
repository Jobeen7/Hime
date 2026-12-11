// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-H2 守门（虎鹅对照 C5）：新建主题须继承源主题的模糊／亮度，
 * 不只继承配色。源主题带背景图 blur 12dp、亮度 0.8 时，新建包
 * 须原值携带（构造 + 落盘 JSON 往返均须保留）。
 */
class UserThemePackInheritBlurTest {

    private fun sourceScheme(): KeyboardColors.ColorScheme =
        KeyboardColors.ColorScheme(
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
            backgroundBlurRadiusDp = 12f,
            backgroundBrightness = 0.8f,
        )

    @Test fun blankPackFromScheme_inheritsBlurAndBrightness() {
        val pack = UserThemePack.blankPackFromScheme(
            sourceScheme(), "New Theme", "user:new-theme", false,
        )
        assertEquals(12f, pack.backgroundBlurRadius, 0.001f)
        assertEquals(0.8f, pack.backgroundBrightness, 0.001f)
    }

    @Test fun encodeDecode_roundTripsBlurAndBrightness() {
        val pack = UserThemePack.blankPackFromScheme(
            sourceScheme(), "New Theme", "user:new-theme", false,
        )
        val bytes = UserThemePack.encode(pack)
        val parsed = ThemePackParser.parse(bytes, pack.skinId, pack.assetPath)
        assertTrue("expected Ok, got $parsed", parsed is ThemePackResult.Ok)
        val reparsed = (parsed as ThemePackResult.Ok).pack
        assertEquals(12f, reparsed.backgroundBlurRadius, 0.001f)
        assertEquals(0.8f, reparsed.backgroundBrightness, 0.001f)
    }
}
