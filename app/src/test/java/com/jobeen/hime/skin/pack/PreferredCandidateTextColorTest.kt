// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新格式主题选中候选文字色（`preferredCandidateTextColor`，可选角色）：
 * 解析进包色表，投影到渲染分支已有的 `panel.selectedCandidateText`
 * 落点；缺失时旧回落（通用激活背景色）不变；快照叠加层同样接线。
 */
class PreferredCandidateTextColorTest {

    private val preferred = 300
    private val genericActive = 200
    private val candidateText = 100
    private val green = 0xFF23C891.toInt()

    private fun packJson(extra: String = ""): String = buildString {
        append("""{"name": "X", "isDark": false""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) {
            val value = when (role) {
                "candidateTextColor" -> candidateText
                "genericActiveBackgroundColor" -> genericActive
                else -> -1
            }
            append(""", "$role": $value""")
        }
        if (extra.isNotBlank()) append(", $extra")
        append("}")
    }

    private fun parsePack(json: String): ThemePack {
        val result = ThemePackParser.parse(
            json.toByteArray(), "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack
    }

    @Test fun preferredRoleParsesWhenPresent() {
        val pack = parsePack(packJson(""""preferredCandidateTextColor": $preferred"""))
        assertEquals(preferred, pack.color("preferredCandidateTextColor"))
    }

    @Test fun preferredRoleAbsentKeepsParseOk() {
        val pack = parsePack(packJson())
        assertNull(pack.color("preferredCandidateTextColor"))
    }

    @Test fun preferredRoleInvalidIsIgnoredNotFailed() {
        val result = ThemePackParser.parse(
            packJson(""""preferredCandidateTextColor": "red"""").toByteArray(),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        assertNull((result as ThemePackResult.Ok).pack.color("preferredCandidateTextColor"))
    }

    @Test fun toColorSchemeUsesPreferredRole() {
        val scheme = parsePack(
            packJson(""""preferredCandidateTextColor": $preferred"""),
        ).toColorScheme()
        assertEquals(preferred, scheme.panel.selectedCandidateText)
    }

    @Test fun toColorSchemeWithoutPreferredRoleFallsBackToGenericActive() {
        val scheme = parsePack(packJson()).toColorScheme()
        assertEquals(genericActive, scheme.panel.selectedCandidateText)
    }

    @Test fun toColorSchemeDoesNotFollowUnselectedCandidateText() {
        // 选中色须取自新字段/回落，不取未选中候选字色。
        val scheme = parsePack(
            packJson(""""preferredCandidateTextColor": $preferred"""),
        ).toColorScheme()
        assertTrue(scheme.panel.selectedCandidateText != candidateText)
    }

    private fun baseScheme(selectedCandidateText: Int) =
        KeyboardColors.ColorScheme(
            keyBackground = 100, keyPressed = 101, keyBorderStroke = 102,
            specialKeyBackground = 200, specialKeyPressed = 201, specialKeyBorderStroke = 202,
            accentKeyBackground = 300, accentKeyPressed = 301, accentKeyBorderStroke = 302,
            keyText = 400, specialKeyText = 401, accentKeyText = 402, altText = 403,
            background = 500,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 600, toolbarText = 601, toolbarActived = 602, toolbarIcon = 603,
                candidateBackground = 604, candidateText = 605, candidateIndex = 606,
                candidateDivider = 607, toolbarPressed = 608,
                selectedCandidateText = selectedCandidateText,
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 700, textColor = 701, secondaryTextColor = 702,
            ),
        )

    private fun snapshotWithStyle(style: SkinStyle): SkinSnapshot = SkinSnapshot(
        skinId = "preferred-candidate-test",
        name = "preferred-candidate-test",
        source = SkinSource.LAYOUT_JSON,
        sourceHash = "00",
        generation = 1,
        layout = LayoutModel(layoutId = "test", name = "test", rows = emptyList()),
        style = style,
        assetDir = File("."),
    )

    @Test fun snapshotOverlayUsesPreferredRole() {
        val resolved = KeyboardColors.applySnapshotColors(
            baseScheme(genericActive),
            snapshotWithStyle(
                SkinStyle(colors = mapOf("preferredCandidateTextColor" to "#FF23C891")),
            ),
            false,
        )
        assertEquals(green, resolved.panel.selectedCandidateText)
    }

    @Test fun snapshotOverlayWithoutPreferredRoleKeepsBase() {
        val resolved = KeyboardColors.applySnapshotColors(
            baseScheme(genericActive),
            snapshotWithStyle(SkinStyle()),
            false,
        )
        assertEquals(genericActive, resolved.panel.selectedCandidateText)
    }

    @Test fun compactAndReadableRoundTripPreservePackSelectedText() {
        val scheme = parsePack(
            packJson(""""preferredCandidateTextColor": $preferred"""),
        ).toColorScheme()
        val theme = KeyboardTheme("t", "T", scheme)
        assertEquals(
            preferred,
            CompactTheme.from(theme).toKeyboardTheme().colors.panel.selectedCandidateText,
        )
        assertEquals(
            preferred,
            ReadableTheme.from(theme).toKeyboardTheme().colors.panel.selectedCandidateText,
        )
    }
}
