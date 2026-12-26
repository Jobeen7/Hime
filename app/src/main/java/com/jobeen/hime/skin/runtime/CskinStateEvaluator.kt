// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinButtonOverride
import com.jobeen.hime.skin.compat.cskin.CskinStateRule
import com.jobeen.hime.skin.compat.cskin.CskinWhenCondition

/**
 * 外部皮肤（Cskin）按键状态求值器（M2 数据层）。
 *
 * 叠片优先级（低 → 高）：基础 → 命中的 `states`（按声明顺序）→
 * 预编辑态 `preediting` → 大写/锁定态 `uppercased` / `capsLocked`。
 * 覆盖项里显式写 `~`（解析为 null 并置 clear* 标志）会清空继承值，
 * 而不是继续沿用低优先级的值。
 *
 * 纯函数、无 Android 依赖，便于单元测试与转换器复用。
 */
data class CskinInputState(
    /** 当前开启的 Rime 开关名（如 `ascii_mode` / `zh_simp`）。 */
    val activeOptions: Set<String> = emptySet(),
    val rimeSchema: String? = null,
    val returnKeyType: Int? = null,
    /** $returnKeyType 显示文案（发送/换行/搜索/完成等）；空回落换行。 */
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

    /** 条件是否全部成立；无约束条件视为恒真。 */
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

    /** 高优先级覆盖叠加到低优先级上；`clear*` 清空继承值。 */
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

    /** 计算按键在给定输入状态下的最终覆盖项。 */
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
