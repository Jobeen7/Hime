// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.AuxBar
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutEditorValidator
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import com.jobeen.hime.base.util.asSafeArray
import com.jobeen.hime.base.util.asSafePrimitive
import kotlinx.serialization.json.jsonObject

/**
 * Hime 自有布局 JSON ↔ [LayoutModel]（纯函数，JVM 可单测）。
 *
 * 文件形状（与 [CustomLayoutReader] 的 `rows[].keys[]` 同构，向后兼容）：
 * ```json
 * {"name":"26 键","heightPercent":100,"rows":[
 *   {"keys":[
 *     {"stableId":"a1b2c3d4","label":"q","width":0.1,
 *      "tap":{"kind":"text","value":"q"},
 *      "swipeUp":{"kind":"command","action":"delete"},
 *      "longPress":[{"kind":"text","value":"1"}]}
 *   ]}
 * ]}
 * ```
 * 动作节点形状见 [LayoutActionJson]；`tap`／`swipeUp`／`swipeDown`／
 * `swipeLeft`／`swipeRight`／`preeditTap`／`preeditSwipeUp`／
 * `preeditSwipeDown`／`preeditSwipeLeft`／`preeditSwipeRight`／
 * `uppercasedTap` 为单个动作，`longPress` 为动作数组，`repeat`
 * 为单个动作；`styleRef` 为样式名，`styleOverrides` 为角色名→颜色值。
 *
 * 读入口径（旧文件兼容）：
 * - 旧文件（只有 `label`／`text`／`width`，无 `stableId`／动作）：
 *   stableId 现场生成，tap 回落为 `Text(label)`——与既有
 *   [CustomLayoutStore.keyDefs] 的旧口径一致。
 * - 旧文件的任意权重只在行和 > 1.0 时按行归一成占比（行和为 1.0）；
 *   行和 ≤ 1.0 的占比原样保留：编辑器自有文件行和本就 ≤ 1.0，
 *   读入再归一会静默改宽、破坏往返。非法宽度（≤0／非数字）
 *   记 issue 后按行内均分。
 * - 显式写了却解不出的动作记 issue 后回落为 `Text(label)`；
 *   文件本身在保存前不被改写，issue 由编辑器展示给用户。
 * - 解码失败的字段一律记入 [DecodedLayout.issues]，不抛异常。
 *
 * 写出口径：从 [DecodedLayout.sourceTree] 出发覆写已知字段，
 * 模型未覆盖的未知节点（顶层与单键级）原样带回文件，不剥除。
 */
object LayoutModelJson {

    /** 单文件上限，与 [CustomLayoutStore] 同口径（1MB）。 */
    const val MAX_FILE_BYTES = 1024L * 1024L
    const val MAX_ROWS = 64
    const val MAX_KEYS_TOTAL = 1024
    const val MAX_KEYS_PER_ROW = 128
    const val MAX_LONG_PRESS = 16
    const val MAX_ISSUES = 100

    /**
     * 读入诊断（G3-P2-2）：解码是纯函数、无 Resources，文案不直接拼中文；
     * 只存 strings.xml 模板 id＋参数，由展示方（编辑器页／导入流）按当前
     * 语言解析（与 LayoutEditScreen 的 EditNotice 同款：只存参数，文案
     * 在组合期／有 Context 处解析）。
     */
    data class LayoutDecodeIssue(
        @StringRes val template: Int,
        val args: List<Any> = emptyList(),
    ) {
        fun format(resources: Resources): String =
            resources.getString(template, *args.toTypedArray())
    }

    data class DecodedLayout(
        val model: LayoutModel,
        val sourceTree: JsonObject,
        val issues: List<LayoutDecodeIssue>,
    )

    fun decode(text: String, layoutId: String): DecodedLayout? {
        if (text.isBlank() || text.toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES) return null
        val tree = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return decodeTree(tree, layoutId)
    }

    fun decodeTree(tree: JsonObject, layoutId: String): DecodedLayout? {
        val issues = CappedIssues()
        val name = tree["name"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() } ?: layoutId
        /**
         * 总高分档字段（D 项）：域 20–200，越界记 issue 后忽略
         * （null）；远超方向上限的已落盘旧值解析即自愈
         * （KeyboardHeightTiers.healTier），不要求删包重导。
         */
        fun heightTier(field: String, template: Int, max: Double): Double? =
            tree[field]?.asSafePrimitive()?.doubleOrNull?.let { h ->
                if (h in 20.0..200.0) KeyboardHeightTiers.healTier(h, max) else {
                    issues += LayoutDecodeIssue(template, listOf(h))
                    null
                }
            }
        val heightPercent = heightTier(
            "heightPercent", R.string.layout_issue_height_percent,
            KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentLandscape = heightTier(
            "heightPercentLandscape",
            R.string.layout_issue_height_percent_landscape,
            KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        val heightPercentTablet = heightTier(
            "heightPercentTablet",
            R.string.layout_issue_height_percent_tablet,
            KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentTabletLandscape = heightTier(
            "heightPercentTabletLandscape",
            R.string.layout_issue_height_percent_tablet_landscape,
            KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        val patchOf = tree["patchOf"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() }
        // aux_bar 左侧栏（14 键）：顶层 __meta__.aux_bar；无则 null。
        // 栏键不参与行宽归一：缺 stableId／宽度时就地补 `aux<下标>`／0.1，
        // 不走 decodeKey 的现场生成口径（不记无谓的 issue、不产随机 id）。
        // FMT-m30：AuxBar 两处静默（非 left 位置、显式 keys 全坏回落默认）
        // 经 onIssue 记入本文件的 issues 表。
        val auxBar = AuxBar.parse(
            (tree["__meta__"] as? JsonObject)?.get("aux_bar") as? JsonObject,
            // CI 红 round 2：尾随 lambda 恒绑最后一个形参 onIssue，parseKey
            // 须显式具名传参（此前尾随写法使 parseKey 缺值、onIssue 类型推断失败）。
            parseKey = { keyObj, index ->
            // CI round 4：无文案（label/text 皆空）又无点按动作的键
            // 在栏里既无可显示又无可提交，属“不可解析”——返回 null，
            // 使显式 keys 全坏时 AuxBar.parse 回落默认 7 符号并经
            // onIssue 上报；decodeKey 本身永不返回 null（行内空标签键
            // 保留为空白键是行路径的既有口径），故此处须显式判空。
            val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull
                ?: (keyObj["text"] as? JsonPrimitive)?.contentOrNull
            if (label.isNullOrBlank() && keyObj["tap"] == null) {
                null
            } else {
                val patched = keyObj.toMutableMap().apply {
                    if ((this["stableId"] as? JsonPrimitive)?.contentOrNull.isNullOrBlank()) {
                        this["stableId"] = JsonPrimitive("aux$index")
                    }
                    if ((this["width"] as? JsonPrimitive)?.doubleOrNull == null) {
                        this["width"] = JsonPrimitive(0.1)
                    }
                }
                val raw = decodeKey(JsonObject(patched), issues, 0)
                raw.model.copy(widthWeight = if (raw.widthWeight > 0) raw.widthWeight else 0.1)
            }
            },
            onIssue = { code, arg ->
                when (code) {
                    "aux_bar_position_unsupported" -> issues += LayoutDecodeIssue(
                        R.string.layout_issue_aux_bar_position_unsupported, listOf(arg),
                    )
                    "aux_bar_keys_fallback_default" -> issues += LayoutDecodeIssue(
                        R.string.layout_issue_aux_bar_keys_fallback_default, emptyList(),
                    )
                }
            },
        )
        val rowsNode = tree["rows"]?.asSafeArray() ?: return null
        if (rowsNode.size > MAX_ROWS) return null
        val rawRows = mutableListOf<List<RawKey>>()
        var totalKeys = 0
        for ((rowIdx, rowNode) in rowsNode.withIndex()) {
            val rowObj = rowNode as? JsonObject ?: continue
            val keysNode = rowObj["keys"]?.asSafeArray() ?: continue
            if (keysNode.size > MAX_KEYS_PER_ROW) return null
            totalKeys += keysNode.size
            if (totalKeys > MAX_KEYS_TOTAL) return null
            val rawKeys = mutableListOf<RawKey>()
            for ((colIdx, keyNode) in keysNode.withIndex()) {
                val keyObj = keyNode as? JsonObject ?: continue
                rawKeys += decodeKey(keyObj, issues, rowIdx, colIdx)
            }
            if (rawKeys.isNotEmpty()) rawRows += rawKeys
        }
        if (rawRows.isEmpty()) return null
        val rowHeightWeights = decodeRowHeightWeights(tree["rowHeightWeights"], rawRows.size)
        // 宽度口径：行和 > 1.0 说明是旧文件的任意权重，按行归一成占比；
        // 行和 ≤ 1.0 已是占比，原样保留——编辑器自有文件往返不改宽。
        // 非法宽度在 decodeKey 里记 issue 并置哨兵 -1.0，此处先按
        // 1 份计（行内均分），再按同一规则处理。
        val rows = rawRows.map { rawRow ->
            val units = rawRow.map { raw -> if (raw.widthWeight < 0) 1.0 else raw.widthWeight }
            val sum = units.sum()
            if (sum > LayoutEditorValidator.MAX_ROW_SUM + LayoutEditorValidator.EPSILON) {
                val total = sum.takeIf { it > 0 } ?: rawRow.size.toDouble()
                rawRow.mapIndexed { idx, raw ->
                    raw.model.copy(widthWeight = (units[idx] / total).coerceIn(0.01, 1.0))
                }
            } else {
                rawRow.mapIndexed { idx, raw -> raw.model.copy(widthWeight = units[idx]) }
            }
        }
        return DecodedLayout(
            model = LayoutModel(
                layoutId = layoutId,
                name = name,
                rows = rows,
                heightPercent = heightPercent,
                heightPercentLandscape = heightPercentLandscape,
                heightPercentTablet = heightPercentTablet,
                heightPercentTabletLandscape = heightPercentTabletLandscape,
                patchOf = patchOf,
                auxBar = auxBar,
                rowHeightWeights = rowHeightWeights,
            ),
            sourceTree = tree,
            issues = issues,
        )
    }

    private data class RawKey(val model: LayoutKeyModel, val widthWeight: Double)

    /** Invalid/misaligned row heights are ignored so legacy layouts remain equal-height. */
    private fun decodeRowHeightWeights(node: JsonElement?, rowCount: Int): List<Double>? {
        val array = node as? JsonArray ?: return null
        if (array.size != rowCount) return null
        val weights = array.map { item ->
            (item as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it > 0.0 }
                ?: return null
        }
        val total = weights.sum()
        if (!total.isFinite() || total <= 0.0) return null
        return weights.map { it / total }
    }

    private fun decodeKey(
        keyObj: JsonObject,
        issues: MutableList<LayoutDecodeIssue>,
        rowIdx: Int,
        colIdx: Int = 0,
    ): RawKey {
        val label = keyObj["label"]?.asSafePrimitive()?.contentOrNull
            ?: keyObj["text"]?.asSafePrimitive()?.contentOrNull
            ?: ""
        val text = keyObj["text"]?.asSafePrimitive()?.contentOrNull ?: label
        // M-F7：缺 stableId 时按行列确定性派生（r{行}c{列}，与
        // CrossDeviceJson.toLayoutModel 同口径），不再现场生成随机 id；
        // 两次解码同一文件得到同一组 id，覆写／补丁／诊断去重不错配。
        val stableId = keyObj["stableId"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "r${rowIdx}c$colIdx".also {
                issues += LayoutDecodeIssue(
                    R.string.layout_issue_missing_stable_id,
                    listOf(rowIdx + 1),
                )
            }
        val widthRaw = keyObj["width"]?.asSafePrimitive()?.doubleOrNull
        val width = if (widthRaw == null || widthRaw <= 0.0) {
            issues += LayoutDecodeIssue(
                R.string.layout_issue_key_width_invalid,
                listOf(rowIdx + 1, label),
            )
            -1.0 // 哨兵：归一前由调用方按行均分
        } else {
            widthRaw
        }
        fun action(field: String): SkinAction? {
            val node = keyObj[field] ?: return null
            return LayoutActionJson.decode(node) ?: run {
                issues += LayoutDecodeIssue(
                    R.string.layout_issue_action_unparsable,
                    listOf(rowIdx + 1, label, field),
                )
                null
            }
        }
        fun actionList(field: String): List<SkinAction>? {
            val node = keyObj[field] ?: return null
            val arr = node as? JsonArray ?: run {
                issues += LayoutDecodeIssue(
                    R.string.layout_issue_action_not_array,
                    listOf(rowIdx + 1, label, field),
                )
                return null
            }
            val out = mutableListOf<SkinAction>()
            for (item in arr.take(MAX_LONG_PRESS)) {
                val decoded = LayoutActionJson.decode(item)
                if (decoded == null) issues += LayoutDecodeIssue(
                    R.string.layout_issue_action_item_unparsable,
                    listOf(rowIdx + 1, label, field),
                )
                else out += decoded
            }
            // FMT-m22：长按多项与校验器对齐——运行时取 Combine，编辑器只保留
            // 首个；解码期记一条 issue（数据本身保留，不截断）。
            if (field == "longPress" && out.size > 1) {
                issues += LayoutDecodeIssue(
                    R.string.layout_issue_long_press_too_many,
                    listOf(rowIdx + 1, label, out.size),
                )
            }
            return out.ifEmpty { null }
        }
        val tap = action("tap") ?: SkinAction.Text(text)
        val styleOverrides = (keyObj["styleOverrides"] as? JsonObject)?.entries?.mapNotNull { (roleName, value) ->
            val role = runCatching { KeyStyleRole.valueOf(roleName) }.getOrNull()
            if (role == null) {
                issues += LayoutDecodeIssue(
                    R.string.layout_issue_style_role_unknown,
                    listOf(rowIdx + 1, label, roleName),
                )
                null
            } else {
                role to (value.asSafePrimitive()?.contentOrNull ?: return@mapNotNull null)
            }
        }?.toMap()?.ifEmpty { null }
        // FMT-m21：rowSpan/spanCol 按 LayoutModel 文档回落，但不再静默——
        // rowSpan 非法（缺失/非整数/<1）回落 1；spanCol/spanColEnd 任一缺失、
        // spanCol < 0 或 spanColEnd <= spanCol 时双双回落 null（旧口径）。
        val rowSpanRaw = keyObj["rowSpan"]?.asSafePrimitive()?.intOrNull
        if (keyObj["rowSpan"] != null && (rowSpanRaw == null || rowSpanRaw < 1)) {
            issues += LayoutDecodeIssue(
                R.string.layout_issue_row_span_invalid,
                listOf(rowIdx + 1, label, rowSpanRaw?.toString() ?: "?"),
            )
        }
        val spanColRaw = keyObj["spanCol"]?.asSafePrimitive()?.intOrNull
        val spanColEndRaw = keyObj["spanColEnd"]?.asSafePrimitive()?.intOrNull
        val spanRaw = if (keyObj["spanCol"] != null || keyObj["spanColEnd"] != null) {
            "[$spanColRaw, $spanColEndRaw)"
        } else {
            null
        }
        val spanValid = spanColRaw != null && spanColEndRaw != null &&
            spanColRaw >= 0 && spanColRaw < spanColEndRaw
        if (spanRaw != null && !spanValid) {
            issues += LayoutDecodeIssue(
                R.string.layout_issue_span_invalid,
                listOf(rowIdx + 1, label, spanRaw),
            )
        }
        val spanStartRaw = keyObj["spanStart"]?.asSafePrimitive()?.doubleOrNull
        val spanStart = spanStartRaw?.takeIf { it.isFinite() && it in 0.0..1.0 }
        if (keyObj["spanStart"] != null && spanStart == null) {
            issues += LayoutDecodeIssue(
                R.string.layout_issue_span_invalid,
                listOf(rowIdx + 1, label, "spanStart=$spanStartRaw"),
            )
        }
        val model = LayoutKeyModel(
            stableId = stableId,
            label = label,
            widthWeight = 0.0, // 占位：归一后由调用方填回
            rowSpan = rowSpanRaw?.takeIf { it >= 1 } ?: 1,
            alignSpanEnd = keyObj["alignSpanEnd"]?.asSafePrimitive()?.booleanOrNull ?: false,
            spanCol = spanColRaw.takeIf { spanValid },
            spanColEnd = spanColEndRaw.takeIf { spanValid },
            spanStart = spanStart,
            tap = tap,
            swipeUp = action("swipeUp"),
            swipeDown = action("swipeDown"),
            longPress = actionList("longPress"),
            swipeLeft = action("swipeLeft"),
            swipeRight = action("swipeRight"),
            preeditTap = action("preeditTap"),
            preeditSwipeUp = action("preeditSwipeUp"),
            preeditSwipeDown = action("preeditSwipeDown"),
            preeditSwipeLeft = action("preeditSwipeLeft"),
            preeditSwipeRight = action("preeditSwipeRight"),
            uppercasedTap = action("uppercasedTap"),
            repeat = action("repeat"),
            landscapeWidthWeight = keyObj["landscapeWidthWeight"]?.asSafePrimitive()?.doubleOrNull,
            splitWidthWeight = keyObj["splitWidthWeight"]?.asSafePrimitive()?.doubleOrNull
                ?.takeIf { it.isFinite() && it in 0.001..1.0 },
            styleRef = keyObj["styleRef"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() },
            iconSlot = keyObj["iconSlot"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() },
            secondaryLabel = keyObj["secondaryLabel"]?.asSafePrimitive()?.contentOrNull?.takeIf { it.isNotBlank() },
            styleOverrides = styleOverrides,
            variants = decodeVariants(keyObj["variants"]),
        )
        return RawKey(model, width)
    }

    /**
     * variants 解码（补缺批）：`[{all_of:[],any_of:[],none_of:[],
     * styleOverrides:{角色:色串},label:""}]`；坏条目逐条丢弃，
     * 不拒整键。角色名与 styleOverrides 同口径（枚举名）。
     */
    private fun decodeVariants(
        node: JsonElement?,
    ): List<com.jobeen.hime.skin.runtime.KeyVariant> {
        val arr = node as? JsonArray ?: return emptyList()
        fun atoms(obj: JsonObject, field: String): List<String> =
            (obj[field] as? JsonArray)?.mapNotNull {
                it.asSafePrimitive()?.contentOrNull?.takeIf { s -> s.isNotBlank() }
            }?.take(16).orEmpty()
        return arr.take(16).mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val overrides = (obj["styleOverrides"] as? JsonObject)?.entries
                ?.mapNotNull { (roleName, value) ->
                    val role = runCatching { KeyStyleRole.valueOf(roleName) }
                        .getOrNull() ?: return@mapNotNull null
                    role to (value.asSafePrimitive()?.contentOrNull
                        ?: return@mapNotNull null)
                }?.toMap().orEmpty()
            com.jobeen.hime.skin.runtime.KeyVariant(
                condition = com.jobeen.hime.skin.runtime.VariantCondition(
                    allOf = atoms(obj, "all_of"),
                    anyOf = atoms(obj, "any_of"),
                    noneOf = atoms(obj, "none_of"),
                ),
                styleOverrides = overrides,
                label = obj["label"]?.asSafePrimitive()?.contentOrNull,
            )
        }
    }

    private fun encodeVariants(
        variants: List<com.jobeen.hime.skin.runtime.KeyVariant>,
    ): JsonArray = JsonArray(variants.map { variant ->
        val out = mutableMapOf<String, JsonElement>()
        fun putAtoms(field: String, atoms: List<String>) {
            if (atoms.isNotEmpty()) {
                out[field] = JsonArray(atoms.map { JsonPrimitive(it) })
            }
        }
        putAtoms("all_of", variant.condition.allOf)
        putAtoms("any_of", variant.condition.anyOf)
        putAtoms("none_of", variant.condition.noneOf)
        if (variant.styleOverrides.isNotEmpty()) {
            out["styleOverrides"] = JsonObject(
                variant.styleOverrides.entries.associate { (role, value) ->
                    role.name to JsonPrimitive(value)
                },
            )
        }
        variant.label?.let { out["label"] = JsonPrimitive(it) }
        JsonObject(out)
    })

    fun encode(model: LayoutModel, baseTree: JsonObject? = null): String {
        val root = (baseTree?.toMutableMap() ?: mutableMapOf()).toMutableMap()
        root["name"] = JsonPrimitive(model.name)
        if (model.heightPercent != null) root["heightPercent"] = JsonPrimitive(model.heightPercent)
        else root.remove("heightPercent")
        if (model.heightPercentLandscape != null) root["heightPercentLandscape"] = JsonPrimitive(model.heightPercentLandscape)
        else root.remove("heightPercentLandscape")
        if (model.heightPercentTablet != null) root["heightPercentTablet"] = JsonPrimitive(model.heightPercentTablet)
        else root.remove("heightPercentTablet")
        if (model.heightPercentTabletLandscape != null) root["heightPercentTabletLandscape"] = JsonPrimitive(model.heightPercentTabletLandscape)
        else root.remove("heightPercentTabletLandscape")
        if (model.patchOf != null) root["patchOf"] = JsonPrimitive(model.patchOf)
        else root.remove("patchOf")
        val rowHeights = model.rowHeightWeights?.takeIf { weights ->
            weights.size == model.rows.size && weights.all { it.isFinite() && it > 0.0 } &&
                weights.sum().isFinite() && weights.sum() > 0.0
        }
        if (rowHeights != null) {
            val total = rowHeights.sum()
            root["rowHeightWeights"] = JsonArray(rowHeights.map { JsonPrimitive(it / total) })
        } else {
            root.remove("rowHeightWeights")
        }
        // aux_bar：模型有栏时写回 __meta__.aux_bar（与原树 __meta__ 其余字段合并，
        // 不剥除）；模型无栏时原树 __meta__ 原样保留（未知节点不剥除口径）。
        if (model.auxBar != null) {
            val bar = model.auxBar
            val meta = (root["__meta__"] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            meta["aux_bar"] = JsonObject(
                mapOf(
                    "position" to JsonPrimitive(bar.position),
                    "size_percent" to JsonPrimitive(bar.sizePercent),
                    "keys" to JsonArray(bar.keys.map { encodeKey(it, null) }),
                ),
            )
            root["__meta__"] = JsonObject(meta)
        }
        // 单键级未知节点：按 stableId 从原树找回，原样带回。
        val baseKeys = mutableMapOf<String, JsonObject>()
        baseTree?.get("rows")?.asSafeArray()?.forEach { rowNode ->
            (rowNode as? JsonObject)?.get("keys")?.asSafeArray()?.forEach { keyNode ->
                val keyObj = keyNode as? JsonObject ?: return@forEach
                keyObj["stableId"]?.asSafePrimitive()?.contentOrNull?.let { baseKeys[it] = keyObj }
            }
        }
        root["rows"] = JsonArray(
            model.rows.map { row ->
                JsonObject(
                    mapOf(
                        "keys" to JsonArray(row.map { key -> encodeKey(key, baseKeys[key.stableId]) }),
                    ),
                )
            },
        )
        return Json.encodeToString(JsonElement.serializer(), JsonObject(root))
    }

    private fun encodeKey(key: LayoutKeyModel, base: JsonObject?): JsonObject {
        val known = setOf(
            "stableId", "label", "text", "width", "tap", "swipeUp", "swipeDown",
            "swipeLeft", "swipeRight", "longPress", "preeditTap", "preeditSwipeUp",
            "preeditSwipeDown", "preeditSwipeLeft", "preeditSwipeRight",
            "uppercasedTap", "repeat", "rowSpan", "alignSpanEnd", "spanCol",
            "spanColEnd", "spanStart", "landscapeWidthWeight", "splitWidthWeight", "styleRef", "styleOverrides", "iconSlot", "variants",
            "secondaryLabel",
        )
        val out = (base?.filterKeys { it !in known } ?: emptyMap()).toMutableMap()
        out["stableId"] = JsonPrimitive(key.stableId)
        out["label"] = JsonPrimitive(key.label)
        val tapText = (key.tap as? SkinAction.Text)?.value ?: key.label
        out["text"] = JsonPrimitive(tapText)
        out["width"] = JsonPrimitive(key.widthWeight)
        fun putAction(field: String, action: SkinAction?) {
            val encoded = action?.let { LayoutActionJson.encode(it) }
            if (encoded != null) out[field] = encoded else out.remove(field)
        }
        putAction("tap", key.tap)
        putAction("swipeUp", key.swipeUp)
        putAction("swipeDown", key.swipeDown)
        putAction("swipeLeft", key.swipeLeft)
        putAction("swipeRight", key.swipeRight)
        putAction("preeditTap", key.preeditTap)
        putAction("preeditSwipeUp", key.preeditSwipeUp)
        putAction("preeditSwipeDown", key.preeditSwipeDown)
        putAction("preeditSwipeLeft", key.preeditSwipeLeft)
        putAction("preeditSwipeRight", key.preeditSwipeRight)
        putAction("uppercasedTap", key.uppercasedTap)
        putAction("repeat", key.repeat)
        if (key.longPress != null) {
            val items = key.longPress.mapNotNull { LayoutActionJson.encode(it) }
            if (items.isNotEmpty()) out["longPress"] = JsonArray(items) else out.remove("longPress")
        } else {
            out.remove("longPress")
        }
        out["rowSpan"] = JsonPrimitive(key.rowSpan)
        out["alignSpanEnd"] = JsonPrimitive(key.alignSpanEnd)
        key.spanCol?.let { out["spanCol"] = JsonPrimitive(it) } ?: out.remove("spanCol")
        key.spanColEnd?.let { out["spanColEnd"] = JsonPrimitive(it) } ?: out.remove("spanColEnd")
        key.spanStart?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?.let { out["spanStart"] = JsonPrimitive(it) } ?: out.remove("spanStart")
        key.landscapeWidthWeight?.let { out["landscapeWidthWeight"] = JsonPrimitive(it) }
            ?: out.remove("landscapeWidthWeight")
        key.splitWidthWeight?.let { out["splitWidthWeight"] = JsonPrimitive(it) }
            ?: out.remove("splitWidthWeight")
        key.styleRef?.let { out["styleRef"] = JsonPrimitive(it) } ?: out.remove("styleRef")
        key.iconSlot?.let { out["iconSlot"] = JsonPrimitive(it) } ?: out.remove("iconSlot")
        key.secondaryLabel?.let { out["secondaryLabel"] = JsonPrimitive(it) }
            ?: out.remove("secondaryLabel")
        if (key.styleOverrides != null) {
            out["styleOverrides"] = JsonObject(
                key.styleOverrides.entries.associate { (role, value) -> role.name to JsonPrimitive(value) },
            )
        } else {
            out.remove("styleOverrides")
        }
        if (key.variants.isNotEmpty()) {
            out["variants"] = encodeVariants(key.variants)
        } else {
            out.remove("variants")
        }
        return JsonObject(out)
    }

    /** issue 收集上限：超限后丢弃新 issue，不让诊断表随键数膨胀。 */
    private class CappedIssues(
        private val delegate: MutableList<LayoutDecodeIssue> = mutableListOf(),
    ) : MutableList<LayoutDecodeIssue> by delegate {
        override fun add(element: LayoutDecodeIssue): Boolean =
            if (delegate.size >= MAX_ISSUES) false else delegate.add(element)

        override fun addAll(elements: Collection<LayoutDecodeIssue>): Boolean {
            var changed = false
            for (e in elements) changed = add(e) || changed
            return changed
        }
    }

}
