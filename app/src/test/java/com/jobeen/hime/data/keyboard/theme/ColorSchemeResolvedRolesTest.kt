// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * §3.2-7：配色方案 8 个可空角色 + 回落解析值（来源仓-D 同提交补丁
 * 同款语义，字段名按 Hime 现有口径映射）：
 * - 回落目标 `altKeyTextColor` 在 Hime 是 `specialKeyText`
 *  （不是候选栏副文字 `altText`，后者来自 `candidateLabelColor`）；
 * - 快照层：快照色表里包角色名（`keyAltTextColor` 等）经
 *   `applySnapshotColors` 写回方案字段，未给的角色保持基线。
 */
class ColorSchemeResolvedRolesTest {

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

    private fun snapshotWithRoles(colors: Map<String, String>): SkinSnapshot = SkinSnapshot(
        skinId = "test",
        name = "test",
        source = SkinSource.LAYOUT_JSON,
        sourceHash = "test:roles",
        generation = 1,
        layout = LayoutModel(layoutId = "test", name = "test", rows = emptyList()),
        style = SkinStyle(colors = colors),
        assetDir = File(""),
    )

    @Test fun resolvedValuesFallBackWhenAllEightAbsent() {
        val scheme = baseScheme()
        assertNull(scheme.keyAltText)
        assertNull(scheme.keyIcon)
        assertNull(scheme.altKeyIcon)
        assertNull(scheme.accentKeyIcon)
        assertNull(scheme.spaceKeyText)
        assertNull(scheme.spaceKeyIcon)
        assertNull(scheme.backspaceKeyText)
        assertNull(scheme.backspaceKeyIcon)
        // 回落链：副字/特殊键图标/退格字色 → 特殊键字色；
        // 图标 → 主字色；空格图标 → 解析后普通键图标。
        assertEquals(0xFFBBBBBB.toInt(), scheme.resolvedKeyAltText)
        assertEquals(0xFFAAAAAA.toInt(), scheme.resolvedKeyIcon)
        assertEquals(0xFFBBBBBB.toInt(), scheme.resolvedAltKeyIcon)
        assertEquals(0xFFCCCCCC.toInt(), scheme.resolvedAccentKeyIcon)
        assertEquals(0xFFAAAAAA.toInt(), scheme.resolvedSpaceKeyText)
        assertEquals(0xFFAAAAAA.toInt(), scheme.resolvedSpaceKeyIcon)
        assertEquals(0xFFBBBBBB.toInt(), scheme.resolvedBackspaceKeyText)
        assertEquals(0xFFBBBBBB.toInt(), scheme.resolvedBackspaceKeyIcon)
    }

    @Test fun explicitValuesWinOverFallback() {
        val scheme = baseScheme().copy(
            keyAltText = 0xFF010101.toInt(),
            keyIcon = 0xFF020202.toInt(),
            altKeyIcon = 0xFF030303.toInt(),
            accentKeyIcon = 0xFF040404.toInt(),
            spaceKeyText = 0xFF050505.toInt(),
            spaceKeyIcon = 0xFF060606.toInt(),
            backspaceKeyText = 0xFF070707.toInt(),
            backspaceKeyIcon = 0xFF080808.toInt(),
        )
        assertEquals(0xFF010101.toInt(), scheme.resolvedKeyAltText)
        assertEquals(0xFF020202.toInt(), scheme.resolvedKeyIcon)
        assertEquals(0xFF030303.toInt(), scheme.resolvedAltKeyIcon)
        assertEquals(0xFF040404.toInt(), scheme.resolvedAccentKeyIcon)
        assertEquals(0xFF050505.toInt(), scheme.resolvedSpaceKeyText)
        assertEquals(0xFF060606.toInt(), scheme.resolvedSpaceKeyIcon)
        assertEquals(0xFF070707.toInt(), scheme.resolvedBackspaceKeyText)
        assertEquals(0xFF080808.toInt(), scheme.resolvedBackspaceKeyIcon)
    }

    @Test fun chainedFallbackFollowsResolvedKeyIcon() {
        // 空格图标未给、普通键图标给了：空格图标回落解析后的普通键图标。
        val scheme = baseScheme().copy(keyIcon = 0xFF020202.toInt())
        assertEquals(0xFF020202.toInt(), scheme.resolvedSpaceKeyIcon)
        // 退格图标未给、特殊键图标给了：退格图标回落解析后的特殊键图标。
        val scheme2 = baseScheme().copy(altKeyIcon = 0xFF030303.toInt())
        assertEquals(0xFF030303.toInt(), scheme2.resolvedBackspaceKeyIcon)
    }

    @Test fun applySnapshotColorsReadsEightPackRoles() {
        val base = baseScheme()
        val snapshot = snapshotWithRoles(
            mapOf(
                "keyAltTextColor" to "#010101",
                "keyIconColor" to "#020202",
                "altKeyIconColor" to "#030303",
                "accentKeyIconColor" to "#040404",
                "spaceKeyTextColor" to "#050505",
                "spaceKeyIconColor" to "#060606",
                "backspaceKeyTextColor" to "#070707",
                "backspaceKeyIconColor" to "#080808",
            ),
        )
        val result = KeyboardColors.applySnapshotColors(base, snapshot, false)
        assertEquals(0xFF010101.toInt(), result.keyAltText)
        assertEquals(0xFF020202.toInt(), result.keyIcon)
        assertEquals(0xFF030303.toInt(), result.altKeyIcon)
        assertEquals(0xFF040404.toInt(), result.accentKeyIcon)
        assertEquals(0xFF050505.toInt(), result.spaceKeyText)
        assertEquals(0xFF060606.toInt(), result.spaceKeyIcon)
        assertEquals(0xFF070707.toInt(), result.backspaceKeyText)
        assertEquals(0xFF080808.toInt(), result.backspaceKeyIcon)
        // 快照未给的角色保持基线（此处 keyBackground 不在快照角色内）。
        assertEquals(base.keyBackground, result.keyBackground)
    }

    @Test fun applySnapshotColorsWithoutEightRolesKeepsBase() {
        val base = baseScheme().copy(keyIcon = 0xFF020202.toInt())
        val result = KeyboardColors.applySnapshotColors(
            base, snapshotWithRoles(mapOf("panel" to "#010203")), false,
        )
        assertEquals(0xFF020202.toInt(), result.keyIcon)
        assertNull(result.keyAltText)
        assertNull(result.spaceKeyText)
        // 快照未给 keyIcon，基线显式值保留，解析值即该显式值。
        assertEquals(0xFF020202.toInt(), result.resolvedKeyIcon)
    }
}
