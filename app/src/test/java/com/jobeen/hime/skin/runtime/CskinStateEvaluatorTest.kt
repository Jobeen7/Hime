// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinButtonOverride
import com.jobeen.hime.skin.compat.cskin.CskinStateRule
import com.jobeen.hime.skin.compat.cskin.CskinWhenCondition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** CskinStateEvaluator 行为测试：条件匹配、叠片优先级与 `~` 清空继承。 */
class CskinStateEvaluatorTest {

    private fun button(
        base: CskinButtonOverride = CskinButtonOverride(action = "base"),
        uppercased: CskinButtonOverride? = null,
        capsLocked: CskinButtonOverride? = null,
        preediting: CskinButtonOverride? = null,
        states: List<CskinStateRule> = emptyList(),
    ) = CskinButtonDef(
        name = "k",
        base = base,
        uppercased = uppercased,
        capsLocked = capsLocked,
        preediting = preediting,
        states = states,
    )

    @Test fun matchesWhenConditions() {
        val state = CskinInputState(
            activeOptions = setOf("zh_simp"),
            rimeSchema = "wanxiang",
            returnKeyType = 1,
            returnKeyEnabled = true,
            hasText = true,
            preediting = true,
            symbolicKeyboardLocked = false,
            skinStates = mapOf("mode" to "upper"),
        )
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(rimeOptionName = "zh_simp"), state))
        assertFalse(CskinStateEvaluator.matches(
            CskinWhenCondition(rimeOptionName = "zh_simp", rimeOptionValue = false), state))
        assertTrue(CskinStateEvaluator.matches(
            CskinWhenCondition(rimeOptionName = "ascii_mode", rimeOptionValue = false), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(rimeSchemas = setOf("wanxiang")), state))
        assertFalse(CskinStateEvaluator.matches(CskinWhenCondition(rimeSchemas = setOf("other")), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(returnKeyTypes = setOf(0, 1)), state))
        assertFalse(CskinStateEvaluator.matches(CskinWhenCondition(returnKeyTypes = setOf(2)), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(hasText = true), state))
        assertFalse(CskinStateEvaluator.matches(CskinWhenCondition(hasText = false), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(preediting = true), state))
        assertTrue(CskinStateEvaluator.matches(
            CskinWhenCondition(skinStateKey = "mode", skinStateValues = setOf("upper")), state))
        assertFalse(CskinStateEvaluator.matches(
            CskinWhenCondition(skinStateKey = "mode", skinStateValues = setOf("lower")), state))
        assertTrue(CskinStateEvaluator.matches(CskinWhenCondition(symbolicKeyboardLocked = false), state))
    }

    @Test fun mergesOverridesWithClearSemantics() {
        val base = CskinButtonOverride(
            backgroundStyle = "bg",
            foregroundStyles = listOf("fg"),
            action = "tap",
            swipeUpAction = "up",
            swipeDownAction = "down",
            hintStyle = "hint",
            hintSymbolsStyle = "symbols",
        )
        val over = CskinButtonOverride(
            backgroundStyle = "bg2",
            foregroundStyles = null,
            clearForeground = true,
            swipeUpAction = null,
            clearSwipeUp = true,
            hintSymbolsStyle = "symbols2",
        )
        val merged = CskinStateEvaluator.merge(base, over)
        assertEquals("bg2", merged.backgroundStyle)
        assertNull(merged.foregroundStyles)
        assertTrue(merged.clearForeground)
        assertEquals("tap", merged.action)
        assertNull(merged.swipeUpAction)
        assertTrue(merged.clearSwipeUp)
        assertEquals("down", merged.swipeDownAction)
        assertEquals("hint", merged.hintStyle)
        assertEquals("symbols2", merged.hintSymbolsStyle)
    }

    @Test fun priorityOrderBaseStatesPreEditingUppercasedCapsLocked() {
        val b = button(
            base = CskinButtonOverride(backgroundStyle = "base", action = "base"),
            preediting = CskinButtonOverride(backgroundStyle = "pre"),
            uppercased = CskinButtonOverride(backgroundStyle = "upper"),
            capsLocked = CskinButtonOverride(backgroundStyle = "caps"),
            states = listOf(
                CskinStateRule(
                    whenCondition = CskinWhenCondition(hasText = true),
                    overrideData = CskinButtonOverride(backgroundStyle = "state1"),
                ),
                CskinStateRule(
                    whenCondition = CskinWhenCondition(hasText = true),
                    overrideData = CskinButtonOverride(backgroundStyle = "state2"),
                ),
            ),
        )
        // 仅基础态
        assertEquals("base", CskinStateEvaluator.effectiveOverride(b, CskinInputState()).backgroundStyle)
        // states 按声明顺序后者覆盖前者
        assertEquals(
            "state2",
            CskinStateEvaluator.effectiveOverride(b, CskinInputState(hasText = true)).backgroundStyle,
        )
        // preediting 高于 states
        assertEquals(
            "pre",
            CskinStateEvaluator.effectiveOverride(
                b, CskinInputState(hasText = true, preediting = true),
            ).backgroundStyle,
        )
        // uppercased 高于 preediting
        assertEquals(
            "upper",
            CskinStateEvaluator.effectiveOverride(
                b, CskinInputState(hasText = true, preediting = true, uppercased = true),
            ).backgroundStyle,
        )
        // capsLocked 高于 uppercased
        assertEquals(
            "caps",
            CskinStateEvaluator.effectiveOverride(
                b,
                CskinInputState(hasText = true, preediting = true, uppercased = true, capsLocked = true),
            ).backgroundStyle,
        )
    }

    @Test fun stateActionOverrideOnlyAppliesWhenMatched() {
        val comma = mapOf("character" to "，")
        val b = button(
            base = CskinButtonOverride(action = "space"),
            states = listOf(
                CskinStateRule(
                    whenCondition = CskinWhenCondition(hasText = true),
                    overrideData = CskinButtonOverride(action = comma),
                ),
            ),
        )
        assertEquals(
            "space",
            CskinStateEvaluator.effectiveOverride(b, CskinInputState()).action,
        )
        assertEquals(
            comma,
            CskinStateEvaluator.effectiveOverride(b, CskinInputState(hasText = true)).action,
        )
    }

    @Test fun ruleScopedCapsLockedOverrideApplies() {
        val b = button(
            states = listOf(
                CskinStateRule(
                    whenCondition = CskinWhenCondition(hasText = true),
                    overrideData = CskinButtonOverride(action = "lower"),
                    capsLocked = CskinButtonOverride(action = "upper"),
                ),
            ),
        )
        assertEquals(
            "lower",
            CskinStateEvaluator.effectiveOverride(b, CskinInputState(hasText = true)).action,
        )
        assertEquals(
            "upper",
            CskinStateEvaluator.effectiveOverride(
                b, CskinInputState(hasText = true, capsLocked = true),
            ).action,
        )
    }
}
