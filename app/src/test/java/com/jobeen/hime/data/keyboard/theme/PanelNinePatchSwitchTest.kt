// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.data.theme.CompactPanel
import com.jobeen.hime.data.theme.CompactTheme
import com.jobeen.hime.data.theme.ReadablePanel
import com.jobeen.hime.data.theme.ReadableTheme
import com.jobeen.hime.skin.appearance.AppearanceStyleMapping
import com.jobeen.hime.skin.editor.SkinColorRoles
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.toColorScheme
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-12 悬浮候选点九外框与预览：`candidateBarUsesNinePatch` /
 * `floatingCandidatesUseNinePatch` 两个开关的格式扩展单测。
 *
 * 口径（来源仓-D 同提交 `b65bdfcd` 已核）：
 * - 开关进 [KeyboardColors.ColorScheme.PanelColors]，默认关（Hime 暂无
 *   候选栏/悬浮候选的贴图来源，默认开是空口号；贴图来源属 §3.2-6
 *   主题表面工作，见未核实项）；
 * - 主题包 JSON 可选布尔字段 → [ThemePackParser] 解析 → 投影进配色；
 * - 快照/角色映射/外观映射三层决议只改颜色，开关原样保留；
 * - 二维码紧凑/可读格式双向往返保留开关，旧码（无此字段）解出关。
 *
 * 渲染层不在本项：候选栏与悬浮候选今天仍画纯色（无贴图可画），
 * 开关只做到决议层；贴图接线待 §3.2-6 表面图片落地后另行接线。
 */
class PanelNinePatchSwitchTest {

    private fun panel(
        candidateBarUsesNinePatch: Boolean = false,
        floatingCandidatesUseNinePatch: Boolean = false,
    ) = KeyboardColors.ColorScheme.PanelColors(
        background = 0xFFF5F5F5.toInt(),
        toolbarText = 0xFF000000.toInt(),
        toolbarActived = 0xFFE91E63.toInt(),
        toolbarIcon = 0xFF000000.toInt(),
        candidateBackground = 0xFFFFFFFF.toInt(),
        candidateText = 0xFF000000.toInt(),
        candidateIndex = 0xFF787878.toInt(),
        candidateDivider = 0xFFCCCCCC.toInt(),
        toolbarPressed = 0xFFEEEEEE.toInt(),
        candidateBarUsesNinePatch = candidateBarUsesNinePatch,
        floatingCandidatesUseNinePatch = floatingCandidatesUseNinePatch,
    )

    private fun scheme(
        candidateBarUsesNinePatch: Boolean = false,
        floatingCandidatesUseNinePatch: Boolean = false,
    ) = KeyboardColors.ColorScheme(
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
        panel = panel(candidateBarUsesNinePatch, floatingCandidatesUseNinePatch),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xFFFFFFFF.toInt(),
            textColor = 0xFF000000.toInt(),
            secondaryTextColor = 0xFF787878.toInt(),
        ),
    )

    /** 主题包 JSON：21 必填色角色 + 可选的两个开关字段。 */
    private fun packJson(
        candidateBarUsesNinePatch: String?,
        floatingCandidatesUseNinePatch: String?,
    ): ByteArray = buildString {
        append("""{"name": "X", "isDark": false""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role": -1""")
        if (candidateBarUsesNinePatch != null) {
            append(""", "candidateBarUsesNinePatch": $candidateBarUsesNinePatch""")
        }
        if (floatingCandidatesUseNinePatch != null) {
            append(""", "floatingCandidatesUseNinePatch": $floatingCandidatesUseNinePatch""")
        }
        append("}")
    }.toByteArray(Charsets.UTF_8)

    private fun parsePack(
        candidateBarUsesNinePatch: String?,
        floatingCandidatesUseNinePatch: String?,
    ): KeyboardColors.ColorScheme {
        val result = ThemePackParser.parse(
            packJson(candidateBarUsesNinePatch, floatingCandidatesUseNinePatch),
            "pack:x", "skin/bundled/themes/x.json",
        )
        assertTrue("expected Ok, got $result", result is ThemePackResult.Ok)
        return (result as ThemePackResult.Ok).pack.toColorScheme()
    }

    @Test fun panelColorsDefaultSwitchesAreOff() {
        val p = KeyboardColors.ColorScheme.PanelColors(
            background = 0xFFF5F5F5.toInt(),
            toolbarText = 0xFF000000.toInt(),
            toolbarActived = 0xFFE91E63.toInt(),
            toolbarIcon = 0xFF000000.toInt(),
            candidateBackground = 0xFFFFFFFF.toInt(),
            candidateText = 0xFF000000.toInt(),
            candidateIndex = 0xFF787878.toInt(),
            candidateDivider = 0xFFCCCCCC.toInt(),
            toolbarPressed = 0xFFEEEEEE.toInt(),
        )
        assertFalse(p.candidateBarUsesNinePatch)
        assertFalse(p.floatingCandidatesUseNinePatch)
    }

    @Test fun themePackProjectsBothSwitchesWhenPresent() {
        val scheme = parsePack("true", "true")
        assertTrue(scheme.panel.candidateBarUsesNinePatch)
        assertTrue(scheme.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun themePackSwitchesDefaultOffWhenAbsent() {
        val scheme = parsePack(null, null)
        assertFalse(scheme.panel.candidateBarUsesNinePatch)
        assertFalse(scheme.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun themePackSwitchesAreIndependent() {
        val barOnly = parsePack("true", null)
        assertTrue(barOnly.panel.candidateBarUsesNinePatch)
        assertFalse(barOnly.panel.floatingCandidatesUseNinePatch)
        val floatingOnly = parsePack(null, "true")
        assertFalse(floatingOnly.panel.candidateBarUsesNinePatch)
        assertTrue(floatingOnly.panel.floatingCandidatesUseNinePatch)
        // 显式 false 与缺失同值。
        val bothFalse = parsePack("false", "false")
        assertFalse(bothFalse.panel.candidateBarUsesNinePatch)
        assertFalse(bothFalse.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun themePackIgnoresNonBooleanSwitchValues() {
        // 非布尔值不炸解析（未知/畸形值一律忽略口径），开关保持关。
        val scheme = parsePack("\"yes\"", "1")
        assertFalse(scheme.panel.candidateBarUsesNinePatch)
        assertFalse(scheme.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun snapshotOverlayPreservesSwitches() {
        val base = scheme(true, true)
        val snapshot = SkinSnapshot(
            skinId = "test",
            name = "Test",
            source = SkinSource.LAYOUT_JSON,
            sourceHash = "00",
            generation = 1,
            layout = LayoutModel("test", "Test", emptyList()),
            style = SkinStyle(),
            assetDir = File("skin-test"),
        )
        val resolved = KeyboardColors.applySnapshotColors(base, snapshot, false)
        assertTrue(resolved.panel.candidateBarUsesNinePatch)
        assertTrue(resolved.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun roleMapPreservesSwitches() {
        val base = scheme(true, false)
        val resolved = SkinColorRoles.roleMapToScheme(base, emptyMap())
        assertTrue(resolved.panel.candidateBarUsesNinePatch)
        assertFalse(resolved.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun appearanceMappingPreservesSwitches() {
        val base = scheme(false, true)
        val resolved = AppearanceStyleMapping.applyToScheme(base, SkinStyle(), false)
        assertFalse(resolved.panel.candidateBarUsesNinePatch)
        assertTrue(resolved.panel.floatingCandidatesUseNinePatch)
    }

    @Test fun compactRoundTripKeepsSwitches() {
        val theme = KeyboardTheme("t", "T", scheme(true, true))
        val roundTripped = CompactTheme.from(theme).toKeyboardTheme()
        assertTrue(roundTripped.colors.panel.candidateBarUsesNinePatch)
        assertTrue(roundTripped.colors.panel.floatingCandidatesUseNinePatch)
        // 旧紧凑面板（无开关字段）解出关：缺失字段取默认值，不炸。
        val oldPanel = CompactPanel(
            background = 0xFFF5F5F5.toInt(),
            toolbarText = 0xFF000000.toInt(),
            toolbarActived = 0xFFE91E63.toInt(),
            toolbarIcon = 0xFF000000.toInt(),
            candidateBackground = 0xFFFFFFFF.toInt(),
            candidateText = 0xFF000000.toInt(),
            candidateIndex = 0xFF787878.toInt(),
            candidateDivider = 0xFFCCCCCC.toInt(),
            toolbarPressed = 0xFFEEEEEE.toInt(),
            selectedCandidateText = 0xFF000000.toInt(),
        )
        assertFalse(oldPanel.candidateBarUsesNinePatch)
        assertFalse(oldPanel.floatingCandidatesUseNinePatch)
        val oldColors = CompactTheme.from(theme).colors.copy(panel = oldPanel)
        assertFalse(oldColors.toColorScheme().panel.candidateBarUsesNinePatch)
        assertFalse(oldColors.toColorScheme().panel.floatingCandidatesUseNinePatch)
    }

    @Test fun readableRoundTripKeepsSwitches() {
        val theme = KeyboardTheme("t", "T", scheme(true, false))
        val roundTripped = ReadableTheme.from(theme).toKeyboardTheme()
        assertTrue(roundTripped.colors.panel.candidateBarUsesNinePatch)
        assertFalse(roundTripped.colors.panel.floatingCandidatesUseNinePatch)
        // 旧可读面板（无开关字段）解出关。
        val oldPanel = ReadablePanel(
            background = 0xFFF5F5F5.toInt(),
            toolbarText = 0xFF000000.toInt(),
            toolbarActived = 0xFFE91E63.toInt(),
            toolbarIcon = 0xFF000000.toInt(),
            candidateBackground = 0xFFFFFFFF.toInt(),
            candidateText = 0xFF000000.toInt(),
            candidateIndex = 0xFF787878.toInt(),
            candidateDivider = 0xFFCCCCCC.toInt(),
            toolbarPressed = 0xFFEEEEEE.toInt(),
            selectedCandidateText = 0xFF000000.toInt(),
        )
        assertFalse(oldPanel.candidateBarUsesNinePatch)
        assertFalse(oldPanel.floatingCandidatesUseNinePatch)
        val oldColors = ReadableTheme.from(theme).colors.copy(panel = oldPanel)
        assertFalse(oldColors.toColorScheme().panel.candidateBarUsesNinePatch)
        assertFalse(oldColors.toColorScheme().panel.floatingCandidatesUseNinePatch)
    }
}
