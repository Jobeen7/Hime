// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 按方案记忆键盘（§3.1-20）：纯决策部分的单测。
 *
 * 口径（来源仓-G a0376ae 的 Hime 映射）：按方案记键盘 id、默认开、
 * 纯函数可用性校验、恢复优先级（主题显式选择 > 按方案记忆 >
 * 全局记忆 > 默认）、非文本输入框不干预。
 *
 * 本文件只测纯函数，不触 Android：存储与落盘在
 * KeyboardStateManager 内，验证走 CI staging（本地未跑）。
 */
class SchemeKeyboardMemoryTest {

    private val available = setOf("Qwerty", "T9", "T14", "T15", "T17", "T18", "custom:my-layout")

    // ---------- 可用性校验 ----------

    @Test
    fun usable_nullAndBlankAreUnusable() {
        assertFalse(isRememberedKeyboardUsable(null, available))
        assertFalse(isRememberedKeyboardUsable("", available))
        assertFalse(isRememberedKeyboardUsable("   ", available))
    }

    @Test
    fun usable_builtinMainNameInSet() {
        assertTrue(isRememberedKeyboardUsable("T9", available))
        assertTrue(isRememberedKeyboardUsable("Qwerty", available))
        assertTrue(isRememberedKeyboardUsable("T14", available))
        assertTrue(isRememberedKeyboardUsable("T17", available))
    }

    @Test
    fun usable_existingCustomLayoutInSet() {
        assertTrue(isRememberedKeyboardUsable("custom:my-layout", available))
    }

    @Test
    fun usable_deletedCustomLayoutNotInSet() {
        assertFalse(isRememberedKeyboardUsable("custom:deleted-layout", available))
    }

    @Test
    fun usable_unknownNameNotInSet() {
        assertFalse(isRememberedKeyboardUsable("NoSuchKeyboard", available))
        assertFalse(isRememberedKeyboardUsable("T9", emptySet()))
    }

    // ---------- 恢复优先级 ----------

    @Test
    fun resolve_explicitChoiceWinsOverMemory() {
        assertEquals(
            "custom:explicit",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = "custom:explicit",
                rememberedKeyboardId = "Qwerty",
                rememberedUsable = true,
                globalType = "alphabetic",
                asciiMode = true,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_memoryWinsOverGlobalAndDefault() {
        assertEquals(
            "Qwerty",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = "Qwerty",
                rememberedUsable = true,
                globalType = "pinyin",
                asciiMode = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_memorySkippedWhenDisabled() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = "Qwerty",
                rememberedUsable = true,
                globalType = "pinyin",
                asciiMode = false,
                memoryEnabled = false,
            ),
        )
    }

    @Test
    fun resolve_memorySkippedWhenUnusable() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = "custom:deleted-layout",
                rememberedUsable = false,
                globalType = "pinyin",
                asciiMode = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_memorySkippedWhenBlank() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = "  ",
                rememberedUsable = true,
                globalType = "pinyin",
                asciiMode = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_globalAlphabeticWinsOnlyInAsciiMode() {
        assertEquals(
            "Qwerty",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = "alphabetic",
                asciiMode = true,
                memoryEnabled = true,
            ),
        )
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = "alphabetic",
                asciiMode = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_globalPinyinIsSchemeDefault() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = "pinyin",
                asciiMode = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun resolve_toolOrNullGlobalFallsToDefault() {
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = "symbolic",
                asciiMode = true,
                memoryEnabled = true,
            ),
        )
        assertEquals(
            "T9",
            resolveSchemeKeyboardTarget(
                schemeLayout = "T9",
                explicitKeyboardId = null,
                rememberedKeyboardId = null,
                rememberedUsable = false,
                globalType = null,
                asciiMode = true,
                memoryEnabled = true,
            ),
        )
    }

    // ---------- 记 / 忘决策 ----------

    @Test
    fun action_deviationFromSchemeDefaultIsRemembered() {
        assertEquals(
            SchemeKeyboardMemoryAction.Remember("Qwerty"),
            schemeKeyboardMemoryAction(
                keyboardName = "Qwerty",
                keyboardType = "alphabetic",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_customLayoutDeviationIsRemembered() {
        assertEquals(
            SchemeKeyboardMemoryAction.Remember("custom:my-layout"),
            schemeKeyboardMemoryAction(
                keyboardName = "custom:my-layout",
                keyboardType = "alphabetic",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_backToSchemeDefaultForgets() {
        assertEquals(
            SchemeKeyboardMemoryAction.Forget,
            schemeKeyboardMemoryAction(
                keyboardName = "T9",
                keyboardType = "pinyin",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_toolAndNumberBoardsAreNeverRemembered() {
        for (type in listOf("symbolic", "emojis", "numeric", "numberPad", "layoutSwitch", "temp_pinyin")) {
            assertEquals(
                SchemeKeyboardMemoryAction.None,
                schemeKeyboardMemoryAction(
                    keyboardName = "Symbol",
                    keyboardType = type,
                    schemeId = "scheme-a",
                    schemeLayout = "T9",
                    explicitKeyboardId = null,
                    isForcedField = false,
                    memoryEnabled = true,
                ),
            )
        }
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "Symbol",
                keyboardType = null,
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_forcedFieldDoesNotIntervene() {
        // 数字/密码等场景强制字段：既不记偏离，也不忘旧记忆。
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "Qwerty",
                keyboardType = "alphabetic",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = true,
                memoryEnabled = true,
            ),
        )
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "T9",
                keyboardType = "pinyin",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = true,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_explicitCustomLayoutIsNotRecordedAsMemory() {
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "custom:explicit",
                keyboardType = "alphabetic",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = "custom:explicit",
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
    }

    @Test
    fun action_noSchemeOrDisabledIsNone() {
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "Qwerty",
                keyboardType = "alphabetic",
                schemeId = null,
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = true,
            ),
        )
        assertEquals(
            SchemeKeyboardMemoryAction.None,
            schemeKeyboardMemoryAction(
                keyboardName = "Qwerty",
                keyboardType = "alphabetic",
                schemeId = "scheme-a",
                schemeLayout = "T9",
                explicitKeyboardId = null,
                isForcedField = false,
                memoryEnabled = false,
            ),
        )
    }

    // ---------- 对账不得翻回已恢复的记忆 ----------

    @Test
    fun reconcile_rememberedTypeIsNotReconciledAway() {
        // 本方案记过 Qwerty（alphabetic）：重挂对账不得以方案为准翻回 pinyin。
        assertEquals(
            "alphabetic",
            reconcileOpenType("pinyin", "alphabetic", asciiMode = false, rememberedType = "alphabetic"),
        )
    }

    @Test
    fun reconcile_unrememberedTypeStillReconcilesToScheme() {
        assertEquals(
            "pinyin",
            reconcileOpenType("pinyin", "alphabetic", asciiMode = false, rememberedType = "pinyin"),
        )
        assertEquals(
            "pinyin",
            reconcileOpenType("pinyin", "alphabetic", asciiMode = false, rememberedType = null),
        )
    }

    // ---------- 重挂不得翻回已恢复的记忆 ----------

    @Test
    fun reattach_rememberedCustomKeyboardReshows() {
        // 本方案记过 custom:my-layout 且当前正显示它：直接重显，
        // 不按类型解析翻回方案默认 T9。
        assertEquals(
            ReattachAction.Reshow,
            decideReattach("custom:my-layout", "alphabetic", "T9", rememberedKeyboardId = "custom:my-layout"),
        )
    }

    @Test
    fun reattach_unrememberedCustomKeyboardStillCollapses() {
        // 无记忆时沿用既有行为：custom: 名按类型切回方案默认。
        assertEquals(
            ReattachAction.SwitchType("pinyin"),
            decideReattach("custom:pin-lay", "pinyin", "T9", rememberedKeyboardId = null),
        )
        assertEquals(
            ReattachAction.SwitchType("pinyin"),
            decideReattach("custom:pin-lay", "pinyin", "T9", rememberedKeyboardId = "custom:other-lay"),
        )
    }
}
