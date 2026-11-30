// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle

/**
 * 编辑器单测共享夹具：每槽各取不同值，任一取错槽都看得出来。
 * 只用纯数据（Int/Float/String），主机单测可跑。
 */
internal object EditorTestFixtures {

    fun testScheme(dark: Boolean = false): KeyboardColors.ColorScheme {
        val bg = if (dark) 0xFF101010.toInt() else 0xFFF0F0F0.toInt()
        val key = if (dark) 0xFF2A2A2A.toInt() else 0xFFFFFFFF.toInt()
        val pressed = if (dark) 0xFF3A3A3A.toInt() else 0xFFE0E0E0.toInt()
        return KeyboardColors.ColorScheme(
            keyBackground = key,
            keyPressed = pressed,
            keyBorderStroke = 0xFF888888.toInt(),
            specialKeyBackground = 0xFF444444.toInt(),
            specialKeyPressed = 0xFF555555.toInt(),
            specialKeyBorderStroke = 0xFF666666.toInt(),
            accentKeyBackground = 0xFF0066CC.toInt(),
            accentKeyPressed = 0xFF0055AA.toInt(),
            accentKeyBorderStroke = 0xFF004488.toInt(),
            keyText = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt(),
            specialKeyText = 0xFFEEEEEE.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            altText = 0xFF999999.toInt(),
            background = bg,
            cornerRadius = 5f,
            keyBorderWidthDp = 1f,
            keyHMargin = 3f,
            keyVMargin = 4f,
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = bg,
                toolbarText = 0xFF111111.toInt(),
                toolbarActived = 0xFF0066CC.toInt(),
                toolbarIcon = 0xFF333333.toInt(),
                candidateBackground = bg,
                candidateText = 0xFF111111.toInt(),
                candidateIndex = 0xFF999999.toInt(),
                candidateDivider = 0xFFCCCCCC.toInt(),
                toolbarPressed = pressed,
                // 可选字段取非空值：角色表往返时 null 会被回退值填充，
                // 只有非空才能逐字段恒等（见 PreviewLiveParityTest）。
                candidateComment = 0xFF777777.toInt(),
                candidatePressed = 0xFFDDDDDD.toInt(),
                preferredBackground = 0xFF00AA55.toInt(),
                preferredText = 0xFF002233.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = key,
                textColor = 0xFF0066CC.toInt(),
                secondaryTextColor = 0xFF999999.toInt(),
            ),
        )
    }

    fun testStyle(): SkinStyle {
        val light = SkinColorRoles.schemeToRoleMap(testScheme(dark = false))
        val dark = SkinColorRoles.schemeToRoleMap(testScheme(dark = true))
        return SkinStyle(
            colors = light,
            darkColors = dark,
            backgroundColor = "#FFF0F0F0",
            typography = SkinStyle.Typography(keySize = 22.0),
            keycap = SkinStyle.Keycap(cornerRadius = 5.0, borderWidth = 1.0),
            spacing = SkinStyle.Spacing(visualInsetX = 3.0, visualInsetY = 4.0),
        )
    }

    fun testSnapshot(skinId: String = "amoled", name: String = "暗夜"): SkinSnapshot =
        SkinSnapshot(
            skinId = skinId,
            name = name,
            source = SkinSource.LAYOUT_JSON,
            sourceHash = "test:$skinId",
            generation = 1,
            layout = LayoutModel(layoutId = skinId, name = name, rows = emptyList()),
            style = testStyle(),
            assetDir = java.io.File(""),
        )
}
