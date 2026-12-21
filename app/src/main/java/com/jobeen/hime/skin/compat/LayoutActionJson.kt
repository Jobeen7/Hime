// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.engine.event.KeyModifier
import com.jobeen.hime.engine.event.KeyModifiers
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import com.jobeen.hime.base.util.asSafeArray
import com.jobeen.hime.base.util.asSafeObject
import com.jobeen.hime.base.util.asSafePrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * 强类型动作 ↔ JSON 编解码（纯函数，JVM 可单测）。
 *
 * Hime 自有布局 JSON 里的动作形状（`tap`／`swipeUp`／`longPress[]`
 * 等槽位共用）：
 * - `{"kind":"text","value":"a"}` —— 组字文本
 * - `{"kind":"command","action":"delete"}` —— 白名单命令；
 *   带值命令（`commit_direct`／`switch_layout`／`open_url` 等）
 *   另有 `"value"` 字段
 * - `{"kind":"rime_option","name":"..."}`／`{"kind":"snippet","template":"..."}`
 * - `{"kind":"keyboard_type","type":"..."}`／`{"kind":"delay","ms":100}`
 * - `{"kind":"combine","actions":[...]}`（递归）
 * - `{"kind":"send_keys","keys":[{"code":30,"mods":["Control"]}]}`
 * - `{"kind":"send_key_event","code":61,"ctrl":false,"shift":false,"alt":false,"meta":false}`
 *
 * 解码失败返回 null（调用方记 issue 并按旧文件口径回落为
 * `Text(label)`，不静默编造动作）；`SequencePlaceholder` 是已
 * 删除的历史类型，编解码一律拒绝。
 */
object LayoutActionJson {

    /**
     * M-F9：combine 递归深度上限（与 LayoutYamlCodec.MAX_DEPTH 同口径
     * 32）。无界时 1 MB 文件可容纳约 3 万层嵌套 combine，撑爆线程栈；
     * 超限返回 null（调用方记 issue／丢弃），不用 Error 作控制流。
     */
    const val MAX_COMBINE_DEPTH = 32

    /** 单键动作预算：子动作总数／单层宽度／组合键数／累计停顿上限。 */
    const val MAX_SUB_ACTIONS = 64
    const val MAX_COMBINE_BREADTH = 32
    const val MAX_SEND_KEYS = 32
    const val MAX_TOTAL_DELAY_MS = 5_000

    fun encode(action: SkinAction): JsonElement? = encode(action, depth = 0)

    private fun encode(action: SkinAction, depth: Int): JsonElement? = when (action) {
        is SkinAction.Text -> obj(
            "kind" to "text",
            "value" to action.value,
        )
        is SkinAction.Command -> {
            val value = action.value
            val base = mutableListOf<Pair<String, JsonElement>>(
                "kind" to JsonPrimitive("command"),
                "action" to JsonPrimitive(action.action.formatName),
            )
            if (value != null) base += "value" to JsonPrimitive(value)
            JsonObject(base.toMap())
        }
        is SkinAction.RimeOption -> obj("kind" to "rime_option", "name" to action.name)
        is SkinAction.Snippet -> obj("kind" to "snippet", "template" to action.template)
        is SkinAction.KeyboardType -> obj("kind" to "keyboard_type", "type" to action.type)
        is SkinAction.Delay -> obj("kind" to "delay", "ms" to action.ms)
        is SkinAction.Combine -> {
            if (depth >= MAX_COMBINE_DEPTH || action.actions.size > MAX_COMBINE_BREADTH) return null
            val parts = action.actions.map { encode(it, depth + 1) ?: return null }
            JsonObject(mapOf("kind" to JsonPrimitive("combine"), "actions" to JsonArray(parts)))
        }
        is SkinAction.SendKeys -> {
            if (action.keys.size > MAX_SEND_KEYS) return null
            val keys = action.keys.map { combo ->
                obj(
                    "code" to combo.keyCode,
                    "mods" to JsonArray(
                        KeyModifier.entries
                            .filter { it != KeyModifier.None && combo.modifiers.has(it) }
                            .map { JsonPrimitive(it.name) },
                    ),
                )
            }
            JsonObject(mapOf("kind" to JsonPrimitive("send_keys"), "keys" to JsonArray(keys)))
        }
        is SkinAction.SendKeyEvent -> obj(
            "kind" to "send_key_event",
            "code" to action.keyCode,
            "ctrl" to action.ctrl,
            "shift" to action.shift,
            "alt" to action.alt,
            "meta" to action.meta,
        )
        SkinAction.SequencePlaceholder -> null
    }

    fun decode(node: JsonElement?): SkinAction? = decode(node, depth = 0, budget = Budget())

    private class Budget {
        var subActions = 0
        var totalDelayMs = 0
    }

    private fun decode(node: JsonElement?, depth: Int, budget: Budget): SkinAction? {
        if (++budget.subActions > MAX_SUB_ACTIONS) return null
        val obj = node as? JsonObject ?: return null
        return when (obj["kind"]?.asSafePrimitive()?.contentOrNull) {
            "text" -> {
                val value = obj["value"]?.asSafePrimitive()?.contentOrNull ?: return null
                SkinAction.Text(value)
            }
            "command" -> {
                val name = obj["action"]?.asSafePrimitive()?.contentOrNull ?: return null
                val action = WhitelistAction.fromFormatName(name) ?: return null
                val value = obj["value"]?.asSafePrimitive()?.contentOrNull
                if (action.valueRule == WhitelistAction.ValueRule.REQUIRED && value.isNullOrEmpty()) return null
                if (action.valueRule == WhitelistAction.ValueRule.FORBIDDEN && value != null) return null
                // delay 命令与 delay 种类同上限；send_keys 值长与组合数上限对齐。
                if (action == WhitelistAction.DELAY) {
                    val ms = value?.toIntOrNull() ?: return null
                    if (ms < 0 || ms > SkinActionDelayMax) return null
                    budget.totalDelayMs += ms
                    if (budget.totalDelayMs > MAX_TOTAL_DELAY_MS) return null
                }
                if (action == WhitelistAction.SEND_KEYS && (value?.length ?: 0) > 512) return null
                if (action == WhitelistAction.SEND_KEY_EVENT && (value?.length ?: 0) > 64) return null
                SkinAction.Command(action, value)
            }
            "rime_option" -> {
                val name = obj["name"]?.asSafePrimitive()?.contentOrNull
                if (name.isNullOrEmpty()) null else SkinAction.RimeOption(name)
            }
            "snippet" -> {
                val template = obj["template"]?.asSafePrimitive()?.contentOrNull ?: return null
                SkinAction.Snippet(template)
            }
            "keyboard_type" -> {
                val type = obj["type"]?.asSafePrimitive()?.contentOrNull
                if (type.isNullOrEmpty()) null else SkinAction.KeyboardType(type)
            }
            "delay" -> {
                val ms = obj["ms"]?.asSafePrimitive()?.intOrNull ?: return null
                if (ms < 0 || ms > SkinActionDelayMax) return null
                budget.totalDelayMs += ms
                if (budget.totalDelayMs > MAX_TOTAL_DELAY_MS) null else SkinAction.Delay(ms)
            }
            "combine" -> {
                if (depth >= MAX_COMBINE_DEPTH) return null
                val items = obj["actions"]?.asSafeArray() ?: return null
                if (items.isEmpty() || items.size > MAX_COMBINE_BREADTH) return null
                val actions = items.map { decode(it, depth + 1, budget) ?: return null }
                SkinAction.Combine(actions)
            }
            "send_keys" -> {
                val items = obj["keys"]?.asSafeArray() ?: return null
                if (items.isEmpty() || items.size > MAX_SEND_KEYS) return null
                val keys = items.map { item ->
                    val keyObj = item.asSafeObject() ?: return null
                    val code = keyObj["code"]?.asSafePrimitive()?.intOrNull ?: return null
                    val mods = keyObj["mods"]?.asSafeArray()
                        ?.mapNotNull { runCatching { KeyModifier.valueOf(it.jsonPrimitive.content) }.getOrNull() }
                        .orEmpty()
                    KeyboardAction.SendKeyCombo(code, KeyModifiers(*mods.toTypedArray()))
                }
                SkinAction.SendKeys(keys)
            }
            "send_key_event" -> {
                val code = obj["code"]?.asSafePrimitive()?.intOrNull ?: return null
                SkinAction.SendKeyEvent(
                    keyCode = code,
                    ctrl = obj["ctrl"]?.asSafePrimitive()?.booleanOrNull ?: false,
                    shift = obj["shift"]?.asSafePrimitive()?.booleanOrNull ?: false,
                    alt = obj["alt"]?.asSafePrimitive()?.booleanOrNull ?: false,
                    meta = obj["meta"]?.asSafePrimitive()?.booleanOrNull ?: false,
                )
            }
            else -> null
        }
    }

    /** Delay 上限与解析器口径一致（子动作间停顿 0–1000ms）。 */
    const val SkinActionDelayMax: Int = 1000

    private fun obj(vararg pairs: Pair<String, Any>): JsonObject =
        JsonObject(
            pairs.associate { (k, v) ->
                k to when (v) {
                    is String -> JsonPrimitive(v)
                    is Int -> JsonPrimitive(v)
                    is Boolean -> JsonPrimitive(v)
                    is JsonElement -> v
                    else -> JsonPrimitive(v.toString())
                }
            },
        )
}
