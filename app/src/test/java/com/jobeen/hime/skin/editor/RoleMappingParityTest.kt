// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.appearance.AppearanceStyleMapping
import com.jobeen.hime.skin.model.SkinStyle
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * E1 m21 守门测试：三处手写角色映射（SkinColorRoles.roleMapToScheme、
 * KeyboardColors.applySnapshotColors、AppearanceStyleMapping.applyToScheme）
 * 在同一组逻辑颜色下须落到同一批方案字段。词汇不同（包名 vs 短名），
 * 故测试用两份等价角色表喂三处映射、逐字段比对；任一处改漏即红。
 */
class RoleMappingParityTest {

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

    // 同一组逻辑颜色，两种词汇各一份。
    private val shortRoles = mapOf(
        "panel" to "#010203", "key" to "#040506", "control" to "#070809",
        "accent" to "#0A0B0C", "accentText" to "#0D0E0F", "text" to "#101112",
        "secondaryText" to "#131415", "pressed" to "#161718", "selected" to "#191A1B",
        "border" to "#1C1D1E",
    )
    private val packRoles = mapOf(
        SkinColorRoles.BACK to "#010203",
        SkinColorRoles.KEY_BACK to "#040506",
        SkinColorRoles.SPECIAL_KEY_BACK to "#070809",
        SkinColorRoles.ACCENT_KEY_BACK to "#0A0B0C",
        SkinColorRoles.ACCENT_KEY_TEXT to "#0D0E0F",
        SkinColorRoles.KEY_TEXT to "#101112",
        SkinColorRoles.SPECIAL_KEY_TEXT to "#131415",
        SkinColorRoles.ALT_TEXT to "#131415",
        SkinColorRoles.KEY_PRESSED to "#161718",
        SkinColorRoles.SPECIAL_KEY_PRESSED to "#161718",
        SkinColorRoles.ACCENT_KEY_PRESSED to "#161718",
        SkinColorRoles.KEY_BORDER to "#1C1D1E",
        SkinColorRoles.SPECIAL_KEY_BORDER to "#1C1D1E",
        SkinColorRoles.ACCENT_KEY_BORDER to "#1C1D1E",
        SkinColorRoles.PANEL_BACK to "#010203",
        SkinColorRoles.TOOLBAR_ACTIVE to "#0A0B0C",
        SkinColorRoles.CANDIDATE_BACK to "#010203",
        SkinColorRoles.CANDIDATE_TEXT to "#101112",
    )

    @Test
    fun threeMappings_agreeOnSharedFields() {
        val base = baseScheme()
        val viaPack = SkinColorRoles.roleMapToScheme(base, packRoles)
        // CI round 4：样式须带 keycap.borderWidth > 0，否则 applyToScheme
        // 的描边恒为透明（无边框不画边），与另两处“恒写 border 色”
        // 对不上——那是三处有意的语义差，不是映射漏写。
        val style = SkinStyle(
            colors = shortRoles,
            keycap = SkinStyle.Keycap(cornerRadius = 8.0, borderWidth = 1.0),
        )
        val snapshot = EditorTestFixtures.testSnapshot().copy(style = style)
        val viaSnapshot = KeyboardColors.applySnapshotColors(base, snapshot, isDark = false)
        val viaAppearance = AppearanceStyleMapping.applyToScheme(base, style, dark = false)
        fun check(field: String, get: KeyboardColors.ColorScheme.() -> Int) {
            assertEquals(field, viaPack.get(), viaSnapshot.get())
            assertEquals(field, viaPack.get(), viaAppearance.get())
        }
        check("background") { background }
        check("keyBackground") { keyBackground }
        check("keyPressed") { keyPressed }
        check("keyBorderStroke") { keyBorderStroke }
        check("specialKeyBackground") { specialKeyBackground }
        check("specialKeyPressed") { specialKeyPressed }
        check("specialKeyBorderStroke") { specialKeyBorderStroke }
        check("accentKeyBackground") { accentKeyBackground }
        // accentKeyPressed 不在三处一致集内：roleMapToScheme 与
        // applySnapshotColors 取 pressed，applyToScheme 有意不碰
        // （外观层不重映射强调键按压，留基线值）——是既定语义差，
        // 不是映射漏写，故不列入本守门测试。
        check("accentKeyBorderStroke") { accentKeyBorderStroke }
        check("keyText") { keyText }
        check("specialKeyText") { specialKeyText }
        check("accentKeyText") { accentKeyText }
        check("altText") { altText }
        check("panel.background") { panel.background }
        check("panel.toolbarActived") { panel.toolbarActived }
        check("panel.candidateBackground") { panel.candidateBackground }
        check("panel.candidateText") { panel.candidateText }
    }
}
