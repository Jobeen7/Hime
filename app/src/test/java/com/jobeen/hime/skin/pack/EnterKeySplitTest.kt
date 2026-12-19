// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回车两档条件样式（主题格式）：普通档与蓝档底色均为可选角色；
 * 未写时普通档回落重音键底色、蓝档回落缺省蓝（浅 #007AFF /
 * 深 #0A84FF），两档互补、漏档永不透明。
 */
class EnterKeySplitTest {

    private fun packJsonWithEnterRoles(
        extraRoles: List<Pair<String, String>>,
        isDark: Boolean = false,
    ): String = buildString {
        append("""{"name": "X", "isDark": $isDark""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
        for ((role, value) in extraRoles) append(""", "$role": $value""")
        append("}")
    }

    private fun parseEnterPack(
        extraRoles: List<Pair<String, String>>,
        isDark: Boolean = false,
    ): ThemePack {
        val result = ThemePackParser.parse(
            packJsonWithEnterRoles(extraRoles, isDark).toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun enterRolesParseWhenPresent() {
        val pack = parseEnterPack(
            listOf(
                "enterKeyNeutralBackgroundColor" to "-101",
                "enterKeyAccentBackgroundColor" to "-102",
            ),
        )
        assertEquals(-101, pack.color("enterKeyNeutralBackgroundColor"))
        assertEquals(-102, pack.color("enterKeyAccentBackgroundColor"))
        // 回车两档底色单独解析，不进 OPTIONAL_COLOR_ROLES：
        // 该表只含 §3.2-7 的 8 个按键副字/图标角色。
        assertEquals(
            listOf(
                "keyAltTextColor", "keyIconColor", "altKeyIconColor", "accentKeyIconColor",
                "spaceKeyTextColor", "spaceKeyIconColor",
                "backspaceKeyTextColor", "backspaceKeyIconColor",
            ),
            ThemePackParser.OPTIONAL_COLOR_ROLES,
        )
    }

    @Test fun enterRolesAbsentKeepsParseOk() {
        val pack = parseEnterPack(emptyList())
        assertNull(pack.color("enterKeyNeutralBackgroundColor"))
        assertNull(pack.color("enterKeyAccentBackgroundColor"))
    }

    @Test fun enterRolesInvalidAreIgnoredNotFailed() {
        val pack = parseEnterPack(
            listOf("enterKeyAccentBackgroundColor" to """"blue""""),
        )
        assertNull(pack.color("enterKeyAccentBackgroundColor"))
    }

    @Test fun toColorSchemeProjectsEnterRoles() {
        val pack = parseEnterPack(
            listOf(
                "enterKeyNeutralBackgroundColor" to "-101",
                "enterKeyAccentBackgroundColor" to "-102",
            ),
        )
        val scheme = pack.toColorScheme()
        assertEquals(-101, scheme.enterKeyNeutralBackground)
        assertEquals(-102, scheme.enterKeyAccentBackground)
        // 显式值优先于回落。
        assertEquals(-101, scheme.resolvedEnterKeyNeutralBackground)
        assertEquals(-102, scheme.resolvedEnterKeyAccentBackground)
    }

    @Test fun toColorSchemeWithoutEnterRolesDefaultsLight() {
        val pack = parseEnterPack(emptyList(), isDark = false)
        val scheme = pack.toColorScheme()
        assertNull(scheme.enterKeyNeutralBackground)
        // 蓝档缺省：浅色取 #007AFF。
        assertEquals(0xFF007AFF.toInt(), scheme.enterKeyAccentBackground)
        assertEquals(0xFF007AFF.toInt(), scheme.resolvedEnterKeyAccentBackground)
        // 普通档缺省：回落重音键底色（现行回车底色，不变外观）。
        assertEquals(scheme.accentKeyBackground, scheme.resolvedEnterKeyNeutralBackground)
    }

    @Test fun toColorSchemeWithoutEnterRolesDefaultsDark() {
        val pack = parseEnterPack(emptyList(), isDark = true)
        val scheme = pack.toColorScheme()
        // 蓝档缺省：深色取 #0A84FF。
        assertEquals(0xFF0A84FF.toInt(), scheme.enterKeyAccentBackground)
        assertEquals(0xFF0A84FF.toInt(), scheme.resolvedEnterKeyAccentBackground)
        assertEquals(scheme.accentKeyBackground, scheme.resolvedEnterKeyNeutralBackground)
    }

    @Test fun resolvedEnterColorsFallBackToAccentWhenNull() {
        // 非包路方案（内置/莫奈色等）两字段恒为 null：解析值回落
        // 重音键底色，永不取 0/透明。
        val scheme = baseScheme()
        assertNull(scheme.enterKeyNeutralBackground)
        assertNull(scheme.enterKeyAccentBackground)
        assertEquals(scheme.accentKeyBackground, scheme.resolvedEnterKeyNeutralBackground)
        assertEquals(scheme.accentKeyBackground, scheme.resolvedEnterKeyAccentBackground)
    }

    @Test fun enterTextRolesParseProjectAndKeepInSkinStyle() {
        // 前景角色与底色角色成对：有底色角色就必须有前景角色，
        // 否则普通档底被包写成任意色时无前景可配。
        val pack = parseEnterPack(
            listOf(
                "enterKeyNeutralTextColor" to "-103",
                "enterKeyAccentTextColor" to "-104",
            ),
        )
        assertEquals(-103, pack.color("enterKeyNeutralTextColor"))
        assertEquals(-104, pack.color("enterKeyAccentTextColor"))
        val scheme = pack.toColorScheme()
        assertEquals(-103, scheme.enterKeyNeutralText)
        assertEquals(-104, scheme.enterKeyAccentText)
        assertEquals(-103, scheme.resolvedEnterKeyNeutralText)
        assertEquals(-104, scheme.resolvedEnterKeyAccentText)
        val style = pack.toSkinStyle()
        assertEquals("#FFFF99", style.colors["enterKeyNeutralTextColor"])
        assertEquals("#FFFF98", style.colors["enterKeyAccentTextColor"])
    }

    @Test fun enterTextRolesAbsentFallBackToIconRoles() {
        val scheme = parseEnterPack(emptyList()).toColorScheme()
        assertNull(scheme.enterKeyNeutralText)
        assertNull(scheme.enterKeyAccentText)
        assertEquals(scheme.resolvedKeyIcon, scheme.resolvedEnterKeyNeutralText)
        assertEquals(
            scheme.resolvedAccentKeyIcon, scheme.resolvedEnterKeyAccentText,
        )
    }

    @Test fun enterTextRolesInvalidAreIgnoredNotFailed() {
        val pack = parseEnterPack(
            listOf("enterKeyNeutralTextColor" to "\"blue\""),
        )
        assertNull(pack.color("enterKeyNeutralTextColor"))
    }

    /** 最小方案（仅回落断言用；其余字段取固定值）。 */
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

    @Test fun toSkinStyleKeepsEnterRolesAsHex() {
        val pack = parseEnterPack(
            listOf(
                "enterKeyNeutralBackgroundColor" to "-101",
                "enterKeyAccentBackgroundColor" to "-102",
            ),
        )
        val style = pack.toSkinStyle()
        assertEquals("#FFFF9B", style.colors["enterKeyNeutralBackgroundColor"])
        assertEquals("#FFFF9A", style.colors["enterKeyAccentBackgroundColor"])
    }
}
