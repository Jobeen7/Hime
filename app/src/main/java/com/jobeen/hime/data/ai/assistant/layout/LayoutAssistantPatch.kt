/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.skin.compat.LayoutActionJson
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutEditorValidator
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 布局助手的操作补丁（纯函数，JVM 可单测）。
 *
 * 来源是另一输入法的布局 JSON 补丁（LayoutDocument 行列 map、
 * AlphabetKey/MacroKey 等键类型、macro 动作、layer 目标、文本
 * 编辑网格）；Hime 没有那套模型，故按 Hime 模型重写，只保留
 * 操作形状与安全口径：
 * - 操作仍是 update_key / insert_key / delete_key / move_key /
 *   replace_row / insert_row / delete_row / replace_rows /
 *   set_height，1–64 条、整份 ≤256 KiB，失败整批原子回滚（先在
 *   脱离副本上改，非法即抛，调用方保留原草稿）。
 * - 键字段只认 Hime 文件字段（LayoutModelJson 的编解码口径）：
 *   label / width / rowSpan / alignSpanEnd / spanCol / spanColEnd /
 *   landscapeWidthWeight / styleRef / tap / swipeUp / swipeDown /
 *   longPress；动作是 [LayoutActionJson] 的 kind 形状（text /
 *   command / rime_option / snippet / keyboard_type / delay /
 *   combine / send_keys / send_key_event），不另造动作格式。
 * - 没有的口径不补：Hime 键没有类型字段，不做类型校验；没有
 *   layer 目标，switch_layout 只认 [WhitelistAction.isLayoutTarget]；
 *   没有文本编辑网格（Hime 无此布局），rowSpan/spanCol 只按
 *   LayoutModel 的字段规则校验；没有横屏高度字段，set_height
 *   只认 portrait（50–200，沿用 [LayoutEditorValidator] 的域），
 *   landscape 直接拒绝；键不能调 JS 工具栏应用（Hime 键动作里
 *   没有这一路，见去重表），kind "app" 由编解码直接拒掉。
 * - 结果统一过 [LayoutEditorValidator.validate]：行宽和 ≤1.0、
 *   点按必填、长按至多 1 个等编辑器口径，一处说了算。
 * - 新键无 width 时所在行重算均分（编辑器 addKey 后
 *   withEqualWidths 的既有做法），不让插入后行宽和必超 1.0。
 */
object LayoutAssistantPatch {

    data class Result(val model: LayoutModel, val changes: List<String>)

    private val fields = setOf(
        "label", "width", "rowSpan", "alignSpanEnd", "spanCol", "spanColEnd",
        "landscapeWidthWeight", "styleRef", "tap", "swipeUp", "swipeDown", "longPress",
    )
    private val removable = setOf(
        "tap", "swipeUp", "swipeDown", "longPress", "landscapeWidthWeight",
        "styleRef", "spanCol", "spanColEnd", "alignSpanEnd", "rowSpan",
    )

    private fun fail(message: String): Nothing = throw IllegalArgumentException(message)

    fun apply(base: LayoutModel, operations: JsonArray): Result {
        require(operations.size in 1..64) { "Expected 1–64 operations" }
        require(operations.toString().length <= 256 * 1024) { "Proposal is too large" }
        var rows = base.rows.map { it.toMutableList() }.toMutableList()
        var heightPercent = base.heightPercent
        val changes = mutableListOf<String>()
        operations.forEachIndexed { index, element ->
            val op = element as? JsonObject ?: fail("Operation $index must be an object")
            fun allowed(vararg names: String) =
                require(op.keys.all { it in names || it == "type" }) { "Unknown operation field" }
            fun row(name: String = "row", insert: Boolean = false): Int =
                integer(op[name], name).also {
                    require(it in 0..(rows.size - if (insert) 0 else 1)) { "Row index is outside the current entry" }
                }
            fun column(r: Int, name: String = "column", insert: Boolean = false): Int =
                integer(op[name], name).also {
                    require(it in 0..(rows[r].size - if (insert) 0 else 1)) { "Key index is outside the row" }
                }
            when (val type = string(op["type"], "type")) {
                "update_key" -> {
                    allowed("row", "column", "set", "remove")
                    val r = row()
                    val c = column(r)
                    val old = rows[r][c]
                    require(op["set"] == null || op["set"] is JsonObject) { "set must be an object" }
                    val set = (op["set"] as? JsonObject) ?: JsonObject(emptyMap())
                    require(set.keys.all { it in fields }) { "Unknown key field in set" }
                    val remove = (op["remove"] as? JsonArray)?.map { string(it, "remove") }.orEmpty()
                    require(op["remove"] == null || op["remove"] is JsonArray) { "remove must be an array" }
                    require(remove.all { it in removable } && remove.none { it in set }) { "Invalid remove fields" }
                    var next = old
                    remove.forEach { next = clearField(next, it) }
                    set.forEach { (k, v) -> next = setField(next, k, v) }
                    validateKey(next)
                    rows[r][c] = next
                    changes += "update_key: row " + (r + 1) + ", key " + (c + 1) + " — " +
                        (set.keys + remove).joinToString()
                }
                "insert_key" -> {
                    allowed("row", "column", "key")
                    val r = row()
                    val c = column(r, insert = true)
                    val built = newKey(op["key"], null)
                    rows[r].add(c, built.key)
                    if (!built.explicitWidth) equalize(rows[r])
                    changes += "insert_key: row " + (r + 1) + ", key " + (c + 1)
                }
                "delete_key" -> {
                    allowed("row", "column")
                    val r = row()
                    val c = column(r)
                    rows[r].removeAt(c)
                    changes += "delete_key: row " + (r + 1) + ", key " + (c + 1)
                }
                "move_key" -> {
                    allowed("fromRow", "fromColumn", "toRow", "toColumn")
                    val from = row("fromRow")
                    val source = column(from, "fromColumn")
                    val key = rows[from][source]
                    rows[from].removeAt(source)
                    val to = row("toRow")
                    val dest = column(to, "toColumn", true)
                    rows[to].add(dest, key)
                    changes += "move_key: " + (from + 1) + ":" + (source + 1) + " → " + (to + 1) + ":" + (dest + 1)
                }
                "replace_row", "insert_row" -> {
                    allowed("row", "keys")
                    val r = row(insert = type == "insert_row")
                    val keys = op["keys"] as? JsonArray ?: fail("keys must be an array")
                    require(keys.size in 1..64) { "A row needs 1–64 keys" }
                    val previous = if (type == "replace_row") rows[r] else emptyList()
                    val built = keys.mapIndexed { c, value -> newKey(value, previous.getOrNull(c)) }
                    val next = built.map { it.key }.toMutableList()
                    if (built.any { !it.explicitWidth }) equalize(next)
                    if (type == "replace_row") rows[r] = next else rows.add(r, next)
                    changes += type + ": row " + (r + 1) + ", " + next.size + " keys"
                }
                "delete_row" -> {
                    allowed("row")
                    val r = row()
                    rows.removeAt(r)
                    changes += "delete_row: row " + (r + 1)
                }
                "replace_rows" -> {
                    allowed("rows")
                    val supplied = op["rows"] as? JsonArray ?: fail("rows must be an array")
                    require(supplied.size in 1..64) { "Expected 1–64 rows" }
                    val next = supplied.mapIndexed { r, value ->
                        val keys = value as? JsonArray ?: fail("Each row must be an array")
                        require(keys.size in 1..64) { "A row needs 1–64 keys" }
                        val built = keys.mapIndexed { c, key ->
                            newKey(key, rows.getOrNull(r)?.getOrNull(c))
                        }
                        built.map { it.key }.toMutableList().also {
                            if (built.any { b -> !b.explicitWidth }) equalize(it)
                        }
                    }
                    rows = next.toMutableList()
                    changes += "replace_rows: " + rows.size + " rows"
                }
                "set_height" -> {
                    allowed("orientation", "value")
                    require(string(op["orientation"], "orientation") == "portrait") {
                        "Only portrait height is supported"
                    }
                    require(op.containsKey("value")) { "Missing height value" }
                    val value = op["value"]
                    heightPercent = if (value == JsonNull) {
                        null
                    } else {
                        (value as? JsonPrimitive)?.doubleOrNull?.also {
                            require(it in LayoutEditorValidator.MIN_HEIGHT_PERCENT..LayoutEditorValidator.MAX_HEIGHT_PERCENT) {
                                "Height must be 50–200"
                            }
                        } ?: fail("value must be a number")
                    }
                    changes += "set_height: portrait = $value"
                }
                else -> fail("Unknown layout operation: $type")
            }
            require(rows.isNotEmpty() && rows.all { it.isNotEmpty() }) { "The result cannot have empty rows" }
            require(rows.size <= 64 && rows.all { it.size <= 64 } && rows.sumOf { it.size } <= 1024) {
                "Layout exceeds the size limit"
            }
        }
        val result = base.copy(rows = rows, heightPercent = heightPercent)
        val problems = LayoutEditorValidator.validate(result)
        require(problems.isEmpty()) {
            // 第七遍 G3-P2-3：LayoutIssue 已无直存 message（模板＋参数）；
            // 此处文案进 AI 层错误回传（非界面展示），用 code＋参数保持信息完整。
            "Invalid layout: " + problems.take(3).joinToString("; ") {
                it.code + it.args.joinToString(",", "(", ")")
            }
        }
        require(LayoutModelJson.encode(result).length <= 256 * 1024) {
            "The target layout exceeds the context size limit"
        }
        return Result(result, changes)
    }

    /** 模型 → 审阅／上下文 JSON（含 sourceTree 未知节点，见 [LayoutModelJson.encode]）。 */
    fun toJson(model: LayoutModel, sourceTree: JsonObject?): JsonObject =
        Json.parseToJsonElement(LayoutModelJson.encode(model, sourceTree)).jsonObject

    private data class BuiltKey(val key: LayoutKeyModel, val explicitWidth: Boolean)

    // 旧键只在同位替换时传入：stableId 与编辑器不改的槽位
    // （左右滑、预编辑动作、样式覆盖）随旧键保留，不因一次
    // 替换改写键身份；全新键才现场生成 stableId。
    private fun newKey(value: JsonElement?, old: LayoutKeyModel?): BuiltKey {
        val obj = value as? JsonObject ?: fail("A key must be an object")
        require(obj.keys.all { it in fields }) { "Unknown key field" }
        var next = old ?: LayoutEditorDraft.newKey(label = "", tap = null)
        var explicitWidth = old != null
        obj.forEach { (k, v) ->
            if (k == "width") explicitWidth = true
            next = setField(next, k, v)
        }
        if (old == null && next.tap == null) {
            // 新键无点按时沿用编辑器对话框口径：标签非空即默认输入标签文字。
            next = if (next.label.isNotBlank()) next.copy(tap = SkinAction.Text(next.label))
            else fail("A new key needs tap or a label")
        }
        validateKey(next)
        return BuiltKey(next, explicitWidth)
    }

    private fun setField(key: LayoutKeyModel, name: String, value: JsonElement): LayoutKeyModel {
        return when (name) {
            "label" -> key.copy(label = text(value, name).also { require(it.length <= 16384) { "label too long" } })
            "width" -> key.copy(widthWeight = number(value, name, 0.0, 1.0, exclusiveMin = true))
            "rowSpan" -> key.copy(rowSpan = integer(value, name).also { require(it >= 1) { "rowSpan must be at least 1" } })
            "alignSpanEnd" -> key.copy(alignSpanEnd = boolean(value, name))
            "spanCol" -> key.copy(spanCol = integer(value, name).also { require(it >= 0) { "spanCol must be at least 0" } })
            "spanColEnd" -> key.copy(spanColEnd = integer(value, name).also { require(it >= 1) { "spanColEnd must be at least 1" } })
            "landscapeWidthWeight" -> key.copy(
                landscapeWidthWeight = if (value == JsonNull) null
                else number(value, name, 0.0, 1.0, exclusiveMin = true),
            )
            "styleRef" -> key.copy(
                styleRef = if (value == JsonNull) null
                else text(value, name).also { require(it.isNotBlank() && it.length <= 128) { "Invalid styleRef" } },
            )
            "tap", "swipeUp", "swipeDown" -> {
                val action = if (value == JsonNull) null else decodeAction(value, name)
                when (name) {
                    "tap" -> key.copy(tap = action)
                    "swipeUp" -> key.copy(swipeUp = action)
                    else -> key.copy(swipeDown = action)
                }
            }
            "longPress" -> {
                if (value == JsonNull) return key.copy(longPress = null)
                val items = (value as? JsonArray ?: fail("longPress must be an array"))
                    .map { decodeAction(it, "longPress") }
                require(items.size <= 1) { "longPress holds at most one action" }
                key.copy(longPress = items.ifEmpty { null })
            }
            else -> fail("Unknown key field: $name")
        }
    }

    private fun clearField(key: LayoutKeyModel, name: String): LayoutKeyModel = when (name) {
        "tap" -> key.copy(tap = null)
        "swipeUp" -> key.copy(swipeUp = null)
        "swipeDown" -> key.copy(swipeDown = null)
        "longPress" -> key.copy(longPress = null)
        "landscapeWidthWeight" -> key.copy(landscapeWidthWeight = null)
        "styleRef" -> key.copy(styleRef = null)
        "spanCol" -> key.copy(spanCol = null)
        "spanColEnd" -> key.copy(spanColEnd = null)
        "alignSpanEnd" -> key.copy(alignSpanEnd = false)
        "rowSpan" -> key.copy(rowSpan = 1)
        else -> fail("Field cannot be removed: $name")
    }

    private fun validateKey(key: LayoutKeyModel) {
        require(key.label.length <= 16384) { "label too long" }
        require(key.widthWeight > 0.0 && key.widthWeight <= 1.0) { "width must be in (0, 1]" }
        require(key.rowSpan >= 1) { "rowSpan must be at least 1" }
        val spanCol = key.spanCol
        val spanColEnd = key.spanColEnd
        if (spanCol != null && spanColEnd != null) {
            require(spanCol in 0..<spanColEnd) { "spanCol must be below spanColEnd" }
        }
        require((key.longPress?.size ?: 0) <= 1) { "longPress holds at most one action" }
        listOfNotNull(key.tap, key.swipeUp, key.swipeDown).forEach { validateAction(it) }
        key.longPress?.forEach { validateAction(it) }
    }

    /**
     * 编解码之外的补丁级动作校验：编解码只认形状，这里补长度、
     * 目标与组合规模上限（来源 macro 的 1–64 步口径）。
     */
    /** 一次按键动作树的总预算：叶子动作数与累计延迟。 */
    private class ActionBudget {
        var leafActions = 0
        var totalDelayMs = 0L
    }

    private fun validateAction(
        action: SkinAction,
        depth: Int = 0,
        budget: ActionBudget = ActionBudget(),
    ) {
        require(depth <= 3) { "Action nesting is too deep" }
        // 只限每层扇出与深度时，嵌套 combine 可展开成数千个
        // 叶子动作（每层 64、深 3 层），一次按键占满动作管线
        // 或向宿主灌数千事件。按整棵树封顶：叶子 ≤64、累计
        // 延迟 ≤1000ms（与单动作延迟上限同量级）。
        if (action !is SkinAction.Combine) {
            budget.leafActions++
            require(budget.leafActions <= 64) { "Too many actions in one key slot" }
        }
        when (action) {
            is SkinAction.Text -> require(action.value.length <= 16384) { "Action text too long" }
            is SkinAction.Command -> {
                require((action.value?.length ?: 0) <= 16384) { "Action value too long" }
                when (action.action) {
                    WhitelistAction.SWITCH_LAYOUT -> require(
                        WhitelistAction.isLayoutTarget(action.value),
                    ) { "Unknown layout target" }
                    WhitelistAction.OPEN_URL -> require(
                        action.value != null &&
                            (action.value.startsWith("http://") || action.value.startsWith("https://")),
                    ) { "open_url needs an http(s) URL" }
                    else -> Unit
                }
            }
            is SkinAction.RimeOption -> require(action.name.isNotBlank() && action.name.length <= 256) {
                "Invalid option name"
            }
            is SkinAction.Snippet -> require(action.template.length <= 16384) { "Snippet too long" }
            is SkinAction.KeyboardType -> require(action.type.isNotBlank() && action.type.length <= 256) {
                "Invalid keyboard type"
            }
            is SkinAction.Delay -> {
                require(action.ms in 0..LayoutActionJson.SkinActionDelayMax) {
                    "Invalid delay"
                }
                budget.totalDelayMs += action.ms
                require(budget.totalDelayMs <= 1000L) { "Total delay too long" }
            }
            is SkinAction.Combine -> {
                require(action.actions.size in 1..64) { "A combined action needs 1–64 parts" }
                action.actions.forEach { validateAction(it, depth + 1, budget) }
            }
            is SkinAction.SendKeys -> {
                require(action.keys.size in 1..16) { "Expected 1–16 key references" }
                action.keys.forEach { require(it.keyCode in 1..304) { "Invalid key code" } }
            }
            is SkinAction.SendKeyEvent -> require(action.keyCode in 1..304) { "Invalid key code" }
            SkinAction.SequencePlaceholder -> fail("Unsupported action")
        }
    }

    private fun decodeAction(value: JsonElement, name: String): SkinAction =
        LayoutActionJson.decode(value) ?: fail("Invalid action in $name")

    /** 行内均分（编辑器 withEqualWidths 口径：末键吸收余数，行和精确为 1.0）。 */
    private fun equalize(row: MutableList<LayoutKeyModel>) {
        if (row.isEmpty()) return
        val share = 1.0 / row.size
        for (i in row.indices) {
            val weight = if (i == row.lastIndex) 1.0 - share * (row.size - 1) else share
            row[i] = row[i].copy(widthWeight = weight)
        }
    }

    private fun number(value: JsonElement, name: String, min: Double, max: Double, exclusiveMin: Boolean = false): Double {
        val n = (value as? JsonPrimitive)?.doubleOrNull ?: fail("$name must be numeric")
        require(n.isFinite() && (if (exclusiveMin) n > min else n >= min) && n <= max) { "$name is outside its range" }
        return n
    }

    private fun integer(value: JsonElement?, name: String): Int =
        (value as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: fail("$name must be an integer")

    private fun boolean(value: JsonElement, name: String): Boolean =
        (value as? JsonPrimitive)?.booleanOrNull ?: fail("$name must be boolean")

    private fun string(value: JsonElement?, name: String): String =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: fail("$name must be text")

    private fun text(value: JsonElement, name: String): String =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull ?: fail("$name must be text")
}
