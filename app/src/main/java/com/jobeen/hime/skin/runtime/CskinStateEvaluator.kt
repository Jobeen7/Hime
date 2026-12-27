// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinButtonOverride
import com.jobeen.hime.skin.compat.cskin.CskinStateRule
import com.jobeen.hime.skin.compat.cskin.CskinWhenCondition

/**
 * Pure-function state evaluator for Cskin buttons (Layer 2: Style & State).
 *
 * Precedence (low -> high): base -> matching `states` rules (declaration order)
 * -> `preediting` -> `uppercased` / `capsLocked`.
 * Explicit `clear*` flags reset inherited values instead of falling through.
 */
data class CskinInputState(
    val activeOptions: Set<String> = emptySet(),
    val rimeSchema: String? = null,
    val returnKeyType: Int? = null,
    val returnKeyLabel: String = "换行",
    val returnKeyEnabled: Boolean? = null,
    val hasText: Boolean = false,
    val preediting: Boolean = false,
    val uppercased: Boolean = false,
    val capsLocked: Boolean = false,
    val symbolicKeyboardLocked: Boolean = false,
    val skinStates: Map<String, String> = emptyMap(),
)

object CskinStateEvaluator {

    fun matches(cond: CskinWhenCondition, state: CskinInputState): Boolean {
        cond.rimeOptionName?.let { name ->
            val active = name in state.activeOptions
            if (active != cond.rimeOptionValue) return false
        }
        cond.rimeSchemas?.let { schemas ->
            if (state.rimeSchema == null || state.rimeSchema !in schemas) return false
        }
        cond.returnKeyTypes?.let { types ->
            if (state.returnKeyType == null || state.returnKeyType !in types) return false
        }
        cond.returnKeyEnabled?.let { enabled ->
            if (state.returnKeyEnabled != enabled) return false
        }
        cond.hasText?.let { has ->
            if (state.hasText != has) return false
        }
        cond.preediting?.let { pre ->
            if (state.preediting != pre) return false
        }
        cond.symbolicKeyboardLocked?.let { locked ->
            if (state.symbolicKeyboardLocked != locked) return false
        }
        cond.skinStateKey?.let { key ->
            val actual = state.skinStates[key]
            val values = cond.skinStateValues
            if (values.isNullOrEmpty()) {
                if (actual == null) return false
            } else if (actual == null || actual !in values) {
                return false
            }
        }
        return true
    }

    fun merge(base: CskinButtonOverride, over: CskinButtonOverride): CskinButtonOverride {
        if (over.isEmpty()) return base
        return CskinButtonOverride(
            backgroundStyle = over.backgroundStyle ?: base.backgroundStyle,
            foregroundStyles = when {
                over.clearForeground -> null
                over.foregroundStyles != null -> over.foregroundStyles
                else -> base.foregroundStyles
            },
            clearForeground = over.clearForeground || (base.clearForeground && over.foregroundStyles == null),
            action = over.action ?: base.action,
            repeatAction = over.repeatAction ?: base.repeatAction,
            swipeUpAction = when {
                over.clearSwipeUp -> null
                over.swipeUpAction != null -> over.swipeUpAction
                else -> base.swipeUpAction
            },
            swipeDownAction = when {
                over.clearSwipeDown -> null
                over.swipeDownAction != null -> over.swipeDownAction
                else -> base.swipeDownAction
            },
            clearSwipeUp = over.clearSwipeUp,
            clearSwipeDown = over.clearSwipeDown,
            hintStyle = when {
                over.clearHintStyle -> null
                over.hintStyle != null -> over.hintStyle
                else -> base.hintStyle
            },
            clearHintStyle = over.clearHintStyle,
            hintSymbolsStyle = when {
                over.clearHintSymbolsStyle -> null
                over.hintSymbolsStyle != null -> over.hintSymbolsStyle
                else -> base.hintSymbolsStyle
            },
            clearHintSymbolsStyle = over.clearHintSymbolsStyle,
            disabled = over.disabled ?: base.disabled,
            zPosition = over.zPosition ?: base.zPosition,
            pressedZPosition = over.pressedZPosition ?: base.pressedZPosition,
        )
    }

    fun effectiveOverride(
        button: CskinButtonDef,
        state: CskinInputState,
    ): CskinButtonOverride {
        var acc = button.base
        for (rule in button.states) {
            if (!matches(rule.whenCondition, state)) continue
            acc = applyRule(acc, rule, state)
        }
        if (state.preediting) {
            button.preediting?.let { acc = merge(acc, it) }
        }
        if (state.capsLocked) {
            button.capsLocked?.let { acc = merge(acc, it) }
        } else if (state.uppercased) {
            button.uppercased?.let { acc = merge(acc, it) }
        }
        return acc
    }

    private fun applyRule(
        base: CskinButtonOverride,
        rule: CskinStateRule,
        state: CskinInputState,
    ): CskinButtonOverride {
        var acc = merge(base, rule.overrideData)
        if (state.preediting) {
            rule.preediting?.let { acc = merge(acc, it) }
        }
        if (state.capsLocked) {
            rule.capsLocked?.let { acc = merge(acc, it) }
        } else if (state.uppercased) {
            rule.uppercased?.let { acc = merge(acc, it) }
        }
        return acc
    }
}
