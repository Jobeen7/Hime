// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.keyboard.theme

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 预编辑药丸配色单测：PinnerColors.from 的主文字色必须在药丸底色上可读。
 *
 * 2026-12-08 真机问题：浅色主题下药丸组字行呈淡色重影——from() 把主文字色
 * 取为 accentKeyText（白色，本是彩色重音键上的文字色），而药丸底色是
 * keyBackground（浅色），白字 on 白底几乎不可见。主文字色应取 keyText
 *（普通按键文字色，与 keyBackground 同为一对、深浅配套），深色主题下
 * keyText 本就是浅色，同样可读。只用手写配色值，不触 Presets。
 */
class PinnerColorsTest {

    private fun lightScheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFFFFFF.toInt(),
        keyPressed = 0xFFEEEEEE.toInt(),
        keyBorderStroke = 0xFFCCCCCC.toInt(),
        specialKeyBackground = 0xFFEEEEEE.toInt(),
        specialKeyPressed = 0xFFDDDDDD.toInt(),
        specialKeyBorderStroke = 0xFFCCCCCC.toInt(),
        accentKeyBackground = 0xFFE91E63.toInt(),
        accentKeyPressed = 0xFFD81B60.toInt(),
        accentKeyBorderStroke = 0xFFE91E63.toInt(),
        keyText = 0xFF000000.toInt(),
        specialKeyText = 0xFF333333.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF787878.toInt(),
        background = 0xFFF5F5F5.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFFF5F5F5.toInt(),
            toolbarText = 0xFF000000.toInt(),
            toolbarActived = 0xFFE91E63.toInt(),
            toolbarIcon = 0xFF000000.toInt(),
            candidateBackground = 0xFFFFFFFF.toInt(),
            candidateText = 0xFF000000.toInt(),
            candidateIndex = 0xFF787878.toInt(),
            candidateDivider = 0xFFCCCCCC.toInt(),
            toolbarPressed = 0xFFEEEEEE.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFFFFFFFF.toInt(),
            textColor = 0xFF000000.toInt(),
            secondaryTextColor = 0xFF787878.toInt(),
        ),
    )

    private fun darkScheme() = lightScheme().copy(
        keyBackground = 0xFF3A3A3C.toInt(),
        keyText = 0xFFFFFFFF.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF787878.toInt(),
        background = 0xFF000000.toInt(),
    )

    @Test fun fromLightSchemeUsesKeyTextNotAccentKeyText() {
        val pinner = KeyboardColors.ColorScheme.PinnerColors.from(lightScheme())
        // 浅色底上主文字必须是深色（keyText），不能是白色 accentKeyText。
        assertEquals(0xFF000000.toInt(), pinner.textColor)
        assertEquals(0xFFFFFFFF.toInt(), pinner.background)
        assertEquals(0xFF787878.toInt(), pinner.secondaryTextColor)
    }

    @Test fun fromDarkSchemeUsesKeyText() {
        val pinner = KeyboardColors.ColorScheme.PinnerColors.from(darkScheme())
        // 深色底上主文字是浅色 keyText，同样可读。
        assertEquals(0xFFFFFFFF.toInt(), pinner.textColor)
        assertEquals(0xFF3A3A3C.toInt(), pinner.background)
    }
}
