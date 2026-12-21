// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.impl

import android.view.inputmethod.EditorInfo
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.EnterField
import com.jobeen.hime.input.EnterFieldAction
import com.jobeen.hime.input.EnterOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 回车两档条件样式：按编辑框动作分档（蓝档 = 提交类动作，
 * 其余一切一律普通档）；档位到底色的取用走方案的回车两档槽位，
 * 未指定时解析值回落重音键底色、永不透明。
 */
class EnterKeyTierTest {

    @Test fun goSendDoneNextAreAccent() {
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierFor(EditorInfo.IME_ACTION_GO),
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

    @Test fun searchIsNeutral() {
        // m1：搜索跟来源仓走灰档，不是提交类动作。
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierFor(EditorInfo.IME_ACTION_SEARCH),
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

    @Test fun composingKeepsTypeColor_sendStaysAccent() {
        // m4：组字中保持类型色——SEND 字段组字中仍显蓝档，不强制普通档。
        val field = EnterField(
            isMultiLine = false,
            noEnterAction = false,
            action = EnterFieldAction.SEND,
        )
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierForOutcome(EnterOutcome.CommitCandidate, field, empty = false),
        )
        // 同字段不组字时也是蓝档（类型色一致）。
        assertEquals(
            EnterKeyTier.Accent,
            enterKeyTierForOutcome(
                EnterOutcome.PerformAction(EnterFieldAction.SEND),
                field,
                empty = false,
            ),
        )
    }

    @Test fun emptyBoxDisabledTierBeatsTypeColor() {
        // m3：禁用优先于类型色——空框时 SEND 字段也只显普通档（灰底）。
        val field = EnterField(
            isMultiLine = false,
            noEnterAction = false,
            action = EnterFieldAction.SEND,
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierForOutcome(EnterOutcome.CommitCandidate, field, empty = true),
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierForOutcome(
                EnterOutcome.PerformAction(EnterFieldAction.SEND),
                field,
                empty = true,
            ),
        )
    }

    @Test fun composingUnspecifiedFieldStaysNeutral() {
        // 组字中类型色跟字段声明动作：未声明动作为普通档。
        val field = EnterField(
            isMultiLine = false,
            noEnterAction = false,
            action = EnterFieldAction.UNSPECIFIED,
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierForOutcome(EnterOutcome.CommitCandidate, field, empty = false),
        )
    }

    @Test fun insertNewlineAndNoOpAreNeutral() {
        val field = EnterField(
            isMultiLine = true,
            noEnterAction = false,
            action = EnterFieldAction.UNSPECIFIED,
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierForOutcome(EnterOutcome.InsertNewline, field, empty = false),
        )
        assertEquals(
            EnterKeyTier.Neutral,
            enterKeyTierForOutcome(EnterOutcome.NoOp, field, empty = false),
        )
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

    @Test fun tierForegroundFollowsTierBackground() {
        // 断环回归：底色随档位变，前景必须同档决议。普通档取普通键
        // 图标色（回落 keyText），蓝档取重音图标色（回落 accentKeyText）。
        val scheme = baseScheme().copy(
            keyText = 0xFF111111.toInt(),
            accentKeyText = 0xFF222222.toInt(),
        )
        assertEquals(
            scheme.resolvedKeyIcon,
            enterKeyForegroundFor(scheme, EnterKeyTier.Neutral),
        )
        assertEquals(
            scheme.resolvedAccentKeyIcon,
            enterKeyForegroundFor(scheme, EnterKeyTier.Accent),
        )
        // 图标角色优先于文字色回落（与键面 tint 同链）。
        val withIcons = scheme.copy(
            keyIcon = 0xFF333333.toInt(),
            accentKeyIcon = 0xFF444444.toInt(),
        )
        assertEquals(
            0xFF333333.toInt(),
            enterKeyForegroundFor(withIcons, EnterKeyTier.Neutral),
        )
        assertEquals(
            0xFF444444.toInt(),
            enterKeyForegroundFor(withIcons, EnterKeyTier.Accent),
        )
    }

    @Test fun explicitEnterTextRolesWinOverIconFallback() {
        val scheme = baseScheme().copy(
            enterKeyNeutralText = 0xFF555555.toInt(),
            enterKeyAccentText = 0xFF666666.toInt(),
        )
        assertEquals(
            0xFF555555.toInt(),
            enterKeyForegroundFor(scheme, EnterKeyTier.Neutral),
        )
        assertEquals(
            0xFF666666.toInt(),
            enterKeyForegroundFor(scheme, EnterKeyTier.Accent),
        )
    }

    @Test fun caramelTiersMeetIconContrast() {
        // 截图定案色值：普通档旧前景对比度 1.15/1.05（看不见），
        // 档位前景决议后两档均须 >= 3:1（非文本图标门槛）。
        val ember = baseScheme().copy(
            keyText = 0xFFF1DEDC.toInt(),
            accentKeyText = 0xFF561E17.toInt(),
            accentKeyBackground = 0xFFFFB4A8.toInt(),
            enterKeyNeutralBackground = 0xFF423735.toInt(),
            enterKeyAccentBackground = 0xFFFFB4A8.toInt(),
        )
        val dawn = baseScheme().copy(
            keyText = 0xFF231918.toInt(),
            accentKeyText = 0xFFFFFFFF.toInt(),
            accentKeyBackground = 0xFF904A41.toInt(),
            enterKeyNeutralBackground = 0xFFFFF8F6.toInt(),
            enterKeyAccentBackground = 0xFF904A41.toInt(),
        )
        for (scheme in listOf(ember, dawn)) {
            for (tier in EnterKeyTier.entries) {
                val ratio = contrastRatio(
                    enterKeyForegroundFor(scheme, tier),
                    enterKeyBackgroundFor(scheme, tier),
                )
                assertTrue("tier=$tier ratio=$ratio", ratio >= 3.0)
            }
        }
    }

    private fun contrastRatio(fg: Int, bg: Int): Double {
        fun lum(c: Int): Double {
            fun ch(v: Int): Double {
                val s = v / 255.0
                return if (s <= 0.03928) s / 12.92
                else Math.pow((s + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * ch((c shr 16) and 0xFF) +
                0.7152 * ch((c shr 8) and 0xFF) +
                0.0722 * ch(c and 0xFF)
        }
        val a = lum(fg); val b = lum(bg)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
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
