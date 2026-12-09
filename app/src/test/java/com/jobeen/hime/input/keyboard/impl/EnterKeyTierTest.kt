// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import android.view.inputmethod.EditorInfo
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 回车两档条件样式：按编辑框动作分档（蓝档 = 提交类动作，
 * 其余一切一律普通档）；档位到底色的取用走方案的回车两档槽位，
 * 未指定时解析值回落重音键底色、永不透明。
 */
class EnterKeyTierTest {

    @Test fun goSearchSendDoneNextAreAccent() {
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_GO),
        )
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_SEARCH),
        )
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_SEND),
        )
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_DONE),
        )
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_NEXT),
        )
    }

    @Test fun unspecifiedNonePreviousAreNeutral() {
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierFor(EditorInfo.IME_ACTION_UNSPECIFIED),
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierFor(EditorInfo.IME_ACTION_NONE),
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierFor(EditorInfo.IME_ACTION_PREVIOUS),
        )
    }

    @Test fun unknownActionsFallBackToNeutralNeverTransparent() {
        // 未知动作不得无档可落：缺省档恒为普通档。
        assertEquals(EnterKeyTier.Neutral, enterKeyTierFor(999))
        assertEquals(EnterKeyTier.Neutral, enterKeyTierFor(-1))
        assertEquals(EnterKeyTier.Neutral, enterKeyTierFor(0x00000100))
    }

    @Test fun tierSelectsSchemeEnterBackground() {
        val scheme = baseScheme().copy(
            accentKeyBackground = 0xFF777777.toInt(),
            enterKeyNeutralBackground = 0xFF111111.toInt(),
            enterKeyAccentBackground = 0xFF007AFF.toInt(),
        )
        assertEquals(
            0xFF111111.toInt(),
            enterKeyBackgroundFor(scheme, EnterKeyTier.Neutral),
        )
        assertEquals(
            0xFF007AFF.toInt(),
            enterKeyBackgroundFor(scheme, EnterKeyTier.Accent),
        )
    }

    @Test fun tierBackgroundFallsBackToAccentWhenRolesMissing() {
        // 两档字段缺失时解析值回落重音键底色，仍有底色、不透明。
        val scheme = baseScheme()
        assertEquals(
            scheme.accentKeyBackground,
            enterKeyBackgroundFor(scheme, EnterKeyTier.Neutral),
        )
        assertEquals(
            scheme.accentKeyBackground,
            enterKeyBackgroundFor(scheme, EnterKeyTier.Accent),
        )
    }

    /** 最小方案（仅档位取色断言用；其余字段取固定值）。 */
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
}
