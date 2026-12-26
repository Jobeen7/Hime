// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.skin.model.KeyStyleRole

/**
 * 逐键颜色优先级链 + 按输入状态 variants + 布局按方案选面
 * （2026-12-14 补缺批，机制借鉴自解包核查结论，无源码；
 * 只取机制口径，字段名按 Hime 既有词表映射）。
 *
 * 优先级链成文（低→高，后者覆盖前者同角色色）：
 * theme（主题基色）< keyType（键类型/变体色）< 键 colors
 * （逐键样式覆盖）< modifierActive（修饰键激活态）<
 * modifierLocked（修饰键锁定态）< pressed（按压态）。
 * 任一层未指定该角色即跳过，不清低层值。
 */
object KeyColorChain {

    data class Layers(
        val theme: Map<KeyStyleRole, Int> = emptyMap(),
        val keyType: Map<KeyStyleRole, Int> = emptyMap(),
        val key: Map<KeyStyleRole, Int> = emptyMap(),
        val modifierActive: Map<KeyStyleRole, Int> = emptyMap(),
        val modifierLocked: Map<KeyStyleRole, Int> = emptyMap(),
        val pressed: Map<KeyStyleRole, Int> = emptyMap(),
    )

    data class State(
        val modifierActive: Boolean = false,
        val modifierLocked: Boolean = false,
        val pressed: Boolean = false,
    )

    /** 按优先级链解析单角色色；全层未指定返回 null。 */
    fun resolve(role: KeyStyleRole, layers: Layers, state: State = State()): Int? {
        var value: Int? = null
        value = layers.theme[role] ?: value
        value = layers.keyType[role] ?: value
        value = layers.key[role] ?: value
        if (state.modifierActive) value = layers.modifierActive[role] ?: value
        if (state.modifierLocked) value = layers.modifierLocked[role] ?: value
        if (state.pressed) value = layers.pressed[role] ?: value
        return value
    }
}

/** 输入状态快照（variants 条件判定输入；构建键盘时取一次）。 */
data class InputStateSnapshot(
    val composing: Boolean = false,
    val asciiMode: Boolean = false,
    val disabled: Boolean = false,
    /** 已开启的方案选项名集合（如 ascii_mode 以外的开关）。 */
    val options: Set<String> = emptySet(),
    /** Current editor return key token (ENTER/GO/SEARCH/NEXT/SEND/DONE...). */
    val returnKeyType: String? = null,
    val skinStates: Map<String, String> = emptyMap(),
    val splitActive: Boolean = false,
    /** 当前方案显示名（$rimeSchemaName 全路径解析用）。 */
    val schemaName: String = "",
)

/**
 * variant 条件：all_of/any_of/none_of 原子组合。
 * 原子词表：`composing`、`ascii_mode`、`disabled`、
 * `option:<名>`；未知原子恒假（不冒充命中）。
 * 空条件（三组皆空）恒真。
 */
data class VariantCondition(
    val allOf: List<String> = emptyList(),
    val anyOf: List<String> = emptyList(),
    val noneOf: List<String> = emptyList(),
) {
    fun matches(state: InputStateSnapshot): Boolean {
        if (!allOf.all { atom(it, state) }) return false
        if (anyOf.isNotEmpty() && anyOf.none { atom(it, state) }) return false
        if (noneOf.any { atom(it, state) }) return false
        return true
    }

    private fun atom(name: String, state: InputStateSnapshot): Boolean = when {
        name == "composing" -> state.composing
        name == "ascii_mode" -> state.asciiMode
        name == "disabled" -> state.disabled
        name.startsWith("option:") ->
            name.removePrefix("option:") in state.options
        name.startsWith("skin:") -> {
            val body = name.removePrefix("skin:")
            val eq = body.indexOf('=')
            if (eq >= 0) state.skinStates[body.substring(0, eq)] == body.substring(eq + 1)
            else body in state.skinStates
        }
        else -> false
    }
}

/**
 * 按状态换肤的键变体：条件命中时以 [styleOverrides] 覆盖逐键
 * 样式（角色→颜色串，与布局 styleOverrides 同口径）、以 [label]
 * 覆盖展示文本（null＝不改）。多条命中末匹配胜（逐角色合并，
 * 后条同角色覆盖前条）。
 */
data class KeyVariant(
    val condition: VariantCondition = VariantCondition(),
    val styleOverrides: Map<KeyStyleRole, String> = emptyMap(),
    val label: String? = null,
) {
    companion object {
        /** 末匹配胜合并：返回生效的样式覆盖与 label（无命中回原值）。 */
        fun apply(
            variants: List<KeyVariant>,
            state: InputStateSnapshot,
            baseOverrides: Map<KeyStyleRole, String>?,
            baseLabel: String,
        ): Pair<Map<KeyStyleRole, String>?, String> {
            var overrides = baseOverrides
            var label = baseLabel
            for (variant in variants) {
                if (!variant.condition.matches(state)) continue
                if (variant.styleOverrides.isNotEmpty()) {
                    overrides = (overrides ?: emptyMap()) + variant.styleOverrides
                }
                variant.label?.let { label = it }
            }
            return overrides to label
        }
    }
}

/**
 * 布局按方案自动选面：base 为方案默认布局时，按方案 ID →
 * 方案显示名 → default 顺序在可用自创布局里找同名布局；
 * 命中返回布局 id，未命中返回 null（走方案默认面）。
 */
object SchemaLayoutSelector {
    fun select(
        schemaId: String?,
        schemaName: String?,
        availableLayoutIds: Collection<String>,
    ): String? {
        val available = availableLayoutIds.toSet()
        schemaId?.takeIf { it.isNotBlank() && it in available }?.let { return it }
        schemaName?.takeIf { it.isNotBlank() && it in available }?.let { return it }
        return null
    }
}
