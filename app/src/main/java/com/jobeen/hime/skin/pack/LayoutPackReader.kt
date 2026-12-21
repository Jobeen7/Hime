// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.layout.AuxBar
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 预置键盘布局包解析器（F05b）。
 *
 * 输入是随包发行的预置布局 JSON：顶层为“键盘名 → 行 → 键”，主键盘取
 * `rime.default`（输入法主键盘），无 `rime` 时回落顶层 `default`，
 * 再无则取首个行数组键盘。解析结果为 Hime 自有 [LayoutModel]，与
 * 唯一键盘渲染大脑同一条构建路径（`LayoutKeyDefBuilder`）。
 *
 * 宽度口径（来源格式语义，原样保留）：
 * - 键宽缺失 → 0.1（固定占行宽 10%）；
 * - 键宽为 0 → 弹性键，平分该行固定键之外的剩余行宽（空格键即此口径）；
 * - 其余键宽按原值入模型，比例只在构建期算。
 *
 * 动作口径：字母／数字／符号键喂组字或字面提交；删除／回车／空格／
 * 大小写／方向／编辑动作（全选／复制／剪切／粘贴／撤销／重做）按白
 * 名单映射；层切换接通“返回上一键盘”、符号／表情／数字／全键盘
 * 目标与回主键盘（中文目标按同名键盘内容翻成出厂类型；一次层
 * `osl` 按 `to` 处理，即粘性切换）；`LayoutSwitchKey` 按
 * label/subLabel 分情况接通：符号板（Symbol）、数字板
 * （?123／123）、回主键盘（ABC）、返回（ResumeAction）。无等价板
 * 的目标（常用语／编缉／test／[公共] symbol 键盘 2）与未列出的
 * 切换键本批未接（键保留显示，点按为空操作，记入
 * [LayoutPack.inertKeys]，不冒充可用）；应用直达与组合快捷键同
 * 样未接。组合态覆盖（`composeOverride`）的点按动作进
 * `preeditTap`。无法映射的点按动作一律落到显式空操作
 * （`Command(NONE)`），绝不回落成提交键面文字。
 */
object LayoutPackReader {

    /** 单个布局文件上限 1 MB（8 套实测最大约 74 KB）。 */
    const val MAX_BYTES: Int = 1024 * 1024

    /** 弹出定义上限 256 KB（实测约 3 KB）。 */
    const val MAX_POPUP_BYTES: Int = 256 * 1024

    /**
     * 解析一包预置布局。缺省取主键盘；[keyboardName] 给定时取指定分键盘
     * （如 `wanxiang_14key`，`rime.<名>` 对象形 `__meta__`＋`default`
     * 行数组，或顶层同名行数组）——分键盘的 `__meta__.aux_bar` 随模型
     * 带出，登记侧按名取模型即带上侧栏。无此键盘返回 Fail。
     */
    fun parse(
        bytes: ByteArray,
        layoutId: String,
        name: String,
        assetPath: String,
        keyboardName: String? = null,
    ): LayoutPackResult {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) return LayoutPackResult.Fail("bad_size")
        val tree = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(
                bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"),
            ) as? JsonObject
        }.getOrNull() ?: return LayoutPackResult.Fail("bad_json")
        val keyboards = keyboardNames(tree)
        val (mainName, rowsNode, metaNode) = selectKeyboard(tree, keyboardName)
            ?: return LayoutPackResult.Fail("no_keyboard")
        var mapped = 0
        var inert = 0
        var skipped = 0
        val notes = ArrayList<String>()
        // 总高分档字段（D 项）：顶层标量，与行数组键盘互不干扰。
        val heightPercent = heightTier(
            tree, "heightPercent", notes, KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentLandscape = heightTier(
            tree, "heightPercentLandscape", notes, KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        val heightPercentTablet = heightTier(
            tree, "heightPercentTablet", notes, KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentTabletLandscape = heightTier(
            tree, "heightPercentTabletLandscape", notes,
            KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        // aux_bar 左侧栏（14 键）：所选键盘 __meta__.aux_bar；无显式 keys
        // 时取默认 7 符号；位置非 left 时忽略并记 note（键盘仍可用）。
        val auxBarNode = metaNode?.get("aux_bar") as? JsonObject
        // FMT-m30：显式 keys 全坏回落默认符号记一条 note（位置非 left 的
        // note 在下行既有口径里，AuxBar.parse 不再重复报）。
        val auxBar = AuxBar.parse(
            auxBarNode,
            // CI 红 round 2：尾随 lambda 恒绑最后一个形参 onIssue，parseKey
            // 须显式具名传参。
            parseKey = { keyObj, index ->
                buildKey(keyObj, layoutId, 0, index)?.copy(stableId = "aux$index")
            },
            onIssue = { code, _ ->
                if (code == "aux_bar_keys_fallback_default") {
                    notes.add("aux_bar 显式 keys 全部无法解析，已回落默认 7 符号")
                }
            },
        )
        if (auxBarNode != null && auxBar == null) notes.add("aux_bar 位置不是 left，已忽略")
        val rows = ArrayList<List<LayoutKeyModel>>()
        for ((rowIndex, rowNode) in rowsNode.withIndex()) {
            val keysNode = rowNode as? JsonArray ?: continue
            val parsedKeys = ArrayList<Pair<LayoutKeyModel, Double>>()
            for ((colIndex, keyNode) in keysNode.withIndex()) {
                val keyObj = keyNode as? JsonObject ?: run { skipped++; continue }
                val built = buildKey(keyObj, layoutId, rowIndex, colIndex)
                if (built == null) {
                    skipped++
                    continue
                }
                if (built.tap is SkinAction.Command && built.tap.action == WhitelistAction.NONE) inert++ else mapped++
                parsedKeys.add(built to rawWeight(keyObj))
            }
            if (parsedKeys.isEmpty()) continue
            val resolved = resolveRowWeights(parsedKeys.map { it.second })
            rows.add(parsedKeys.mapIndexed { index, (key, _) ->
                key.copy(widthWeight = resolved[index])
            })
        }
        if (rows.isEmpty()) return LayoutPackResult.Fail("empty_layout")
        if (inert > 0) notes.add("$inert 个键点按为空操作（层切换／应用动作未接）")
        if (skipped > 0) notes.add("$skipped 个键无法识别已跳过")
        return LayoutPackResult.Ok(
            LayoutPack(
                layoutId = layoutId,
                name = name,
                model = LayoutModel(
                    layoutId = layoutId,
                    name = name,
                    rows = rows,
                    heightPercent = heightPercent,
                    heightPercentLandscape = heightPercentLandscape,
                    heightPercentTablet = heightPercentTablet,
                    heightPercentTabletLandscape = heightPercentTabletLandscape,
                    auxBar = auxBar,
                ),
                assetPath = assetPath,
                mainKeyboard = mainName,
                keyboards = keyboards,
                mappedKeys = mapped,
                inertKeys = inert,
                skippedKeys = skipped,
                notes = notes,
            ),
        )
    }

    /**
     * 弹出定义解析：顶层“键 → 候选字串数组”。格式不对（非对象、值非
     * 全字符串数组、空表）返回 null，调用方按缺失诚实处理。
     */
    fun parsePopupPreset(bytes: ByteArray): Map<String, List<String>>? {
        if (bytes.isEmpty() || bytes.size > MAX_POPUP_BYTES) return null
        val tree = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(
                bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF"),
            ) as? JsonObject
        }.getOrNull() ?: return null
        if (tree.isEmpty()) return null
        val out = LinkedHashMap<String, List<String>>()
        for ((key, value) in tree) {
            val arr = value as? JsonArray ?: return null
            val items = ArrayList<String>()
            for (item in arr) {
                val text = (item as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                    ?: return null
                items.add(text)
            }
            out[key] = items
        }
        return out.ifEmpty { null }
    }

    /**
     * 总高分档字段（D 项）：顶层 heightPercent／heightPercentLandscape／
     * heightPercentTablet／heightPercentTabletLandscape，域 20–200；
     * 缺失／非数字 → null；越界记 note 后忽略。顶层标量不是行数组，
     * 不干扰 [keyboardNames]／[selectKeyboard] 的键盘选取。
     */
    private fun heightTier(
        tree: JsonObject,
        field: String,
        notes: MutableList<String>,
        max: Double,
    ): Double? {
        val raw = (tree[field] as? JsonPrimitive)?.doubleOrNull ?: return null
        // 已落盘旧值自愈（KeyboardHeightTiers.healTier），不要求重导。
        if (raw in 20.0..200.0) return KeyboardHeightTiers.healTier(raw, max)
        notes.add("$field $raw 超出 20–200，已忽略")
        return null
    }

    /** 文件内全部键盘名（顶层行数组键盘 + `rime` 子键盘，含对象形分键盘）。 */
    private fun keyboardNames(tree: JsonObject): List<String> {
        val names = ArrayList<String>()
        for ((key, value) in tree) {
            if (value is JsonArray) {
                names.add(key)
            } else if (key == "rime" && value is JsonObject) {
                for ((sub, subValue) in value) {
                    if (subValue is JsonArray) names.add("rime.$sub")
                    else if (subValue is JsonObject && subValue["default"] is JsonArray) {
                        names.add("rime.$sub")
                    }
                }
            }
        }
        return names
    }

    /**
     * 选键盘，返回（键盘名，行数组，`__meta__` 节点）。
     * 指定名时：`rime.<名>` 对象形（`__meta__`＋`default`）优先，
     * 再取顶层同名行数组；无则 null。
     * 缺省选主键盘：`rime.default` → 顶层 `default` → 首个行数组键盘；
     * 主键盘的 `__meta__` 取 `rime.__meta__`（文件级 meta，行数组本身无处挂）。
     */
    private fun selectKeyboard(
        tree: JsonObject,
        keyboardName: String?,
    ): Triple<String, JsonArray, JsonObject?>? {
        val rime = tree["rime"] as? JsonObject
        if (keyboardName != null) {
            val bare = keyboardName.removePrefix("rime.")
            val modeObj = rime?.get(bare) as? JsonObject
            val modeRows = modeObj?.get("default") as? JsonArray
            if (modeRows != null) {
                return Triple("rime.$bare", modeRows, modeObj?.get("__meta__") as? JsonObject)
            }
            // rime 下直接数组（如 layout_26key.json 的 default／
            // tiger_sentence／虎码）：keyboardNames 把它们登记为
            // rime.X，但旧分支只认“对象套数组”，直接数组到这里就
            // no_keyboard——登记了却选不出来；与对象套数组同口径返回。
            (rime?.get(bare) as? JsonArray)?.let { return Triple("rime.$bare", it, null) }
            (tree[keyboardName] as? JsonArray)?.let { return Triple(keyboardName, it, null) }
            return null
        }
        (rime?.get("default") as? JsonArray)?.let {
            return Triple("rime.default", it, rime?.get("__meta__") as? JsonObject)
        }
        (tree["default"] as? JsonArray)?.let { return Triple("default", it, null) }
        for ((key, value) in tree) {
            if (value is JsonArray) return Triple(key, value, null)
        }
        return null
    }

    /** 原始键宽：缺失 → 0.1；非法 → 0.1；0 保留（弹性键标记）。 */
    private fun rawWeight(keyObj: JsonObject): Double {
        val raw = (keyObj["weight"] as? JsonPrimitive)?.doubleOrNull ?: return 0.1
        if (!raw.isFinite() || raw < 0.0) return 0.1
        return raw
    }

    /**
     * 行内宽度解析：固定键取原值；弹性键（原值 0）平分 `1 - 固定和`，
     * 固定和 ≥ 1 时弹性键各取 0.05 保底。无弹性键时原样返回。
     */
    private fun resolveRowWeights(raw: List<Double>): List<Double> {
        val flex = raw.indices.filter { raw[it] == 0.0 }
        if (flex.isEmpty()) return raw
        val fixedSum = raw.filter { it > 0.0 }.sum()
        val share = ((1.0 - fixedSum) / flex.size).coerceAtLeast(0.05)
        return raw.map { if (it == 0.0) share else it }
    }

    private fun buildKey(
        keyObj: JsonObject,
        layoutId: String,
        row: Int,
        col: Int,
    ): LayoutKeyModel? {
        val type = (keyObj["type"] as? JsonPrimitive)?.contentOrNull ?: return null
        val preeditTap = (keyObj["composeOverride"] as? JsonObject)
            ?.get("tap")?.let { mapMacro(it as? JsonObject) }
        val spanCol = (keyObj["column"] as? JsonPrimitive)?.intOrNull
        val span = (keyObj["columnSpan"] as? JsonPrimitive)?.intOrNull
        val rowSpan = ((keyObj["rowSpan"] as? JsonPrimitive)?.intOrNull ?: 1).coerceIn(1, 3)
        val base = LayoutKeyModel(
            stableId = "r${row}c$col",
            label = "",
            widthWeight = 1.0,
            rowSpan = rowSpan,
            alignSpanEnd = false,
            spanCol = spanCol,
            spanColEnd = if (spanCol != null && span != null && span > 0) spanCol + span else null,
            tap = SkinAction.Command(WhitelistAction.NONE),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
            preeditTap = preeditTap,
            iconSlot = (keyObj["iconSlot"] as? JsonPrimitive)?.contentOrNull
                ?.takeIf { it.isNotBlank() },
        )
        return when (type) {
            "AlphabetKey" -> {
                val main = (keyObj["main"] as? JsonPrimitive)?.contentOrNull ?: return null
                val alt = (keyObj["alt"] as? JsonPrimitive)?.contentOrNull
                base.copy(label = main, secondaryLabel = alt, tap = SkinAction.Text(main))
            }
            "MacroKey" -> {
                val label = (keyObj["displayText"] as? JsonPrimitive)?.contentOrNull
                    ?: (keyObj["label"] as? JsonPrimitive)?.contentOrNull ?: return null
                // m7：上划提示字读 `swipeUpLabel`（转换后布局的字段），
                // 无则回落旧 `altLabel`（layout_26key.json 等仍用它）；
                // 旧口径只读 altLabel，转换后布局的上划提示字全丢了。
                val alt = (keyObj["swipeUpLabel"] as? JsonPrimitive)?.contentOrNull
                    ?: (keyObj["altLabel"] as? JsonPrimitive)?.contentOrNull
                base.copy(
                    label = label,
                    secondaryLabel = alt,
                    tap = mapMacro(keyObj["tap"] as? JsonObject)
                        ?: SkinAction.Command(WhitelistAction.NONE),
                    swipeUp = swipeUpOf(keyObj),
                    swipeDown = swipeDownOf(keyObj),
                    swipeLeft = swipeLeftOf(keyObj),
                    swipeRight = swipeRightOf(keyObj),
                    longPress = mapMacro(keyObj["longPress"] as? JsonObject)?.let { listOf(it) },
                )
            }
            "BackspaceKey" -> base.copy(
                label = "删除",
                tap = SkinAction.Command(WhitelistAction.DELETE),
                swipeUp = swipeUpOf(keyObj),
                swipeDown = swipeDownOf(keyObj),
                swipeLeft = swipeLeftOf(keyObj),
                swipeRight = swipeRightOf(keyObj),
            )
            "ReturnKey" -> base.copy(
                label = "回车",
                tap = SkinAction.Command(WhitelistAction.ENTER),
                swipeUp = swipeUpOf(keyObj),
                swipeDown = swipeDownOf(keyObj),
                swipeLeft = swipeLeftOf(keyObj),
                swipeRight = swipeRightOf(keyObj),
            )
            "SpaceKey", "MiniSpaceKey" -> {
                val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull ?: "空格"
                base.copy(
                    label = label,
                    tap = SkinAction.Command(WhitelistAction.SPACE),
                    swipeUp = swipeUpOf(keyObj),
                    swipeDown = swipeDownOf(keyObj),
                    swipeLeft = swipeLeftOf(keyObj),
                    swipeRight = swipeRightOf(keyObj),
                )
            }
            "CapsKey" -> base.copy(
                label = "大写",
                tap = SkinAction.Command(WhitelistAction.CAPS),
                swipeUp = swipeUpOf(keyObj),
                swipeDown = swipeDownOf(keyObj),
                swipeLeft = swipeLeftOf(keyObj),
                swipeRight = swipeRightOf(keyObj),
            )
            "CommaKey" -> base.copy(label = "，", tap = SkinAction.Text("，"))
            "LanguageKey" -> base.copy(
                label = "中/英",
                tap = SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE),
            )
            "LayoutSwitchKey" -> {
                val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull ?: return null
                val sub = (keyObj["subLabel"] as? JsonPrimitive)?.contentOrNull
                // 仅 subLabel == "Symbol" 的键切符号板（与 layer 宏 to → Symbol 同口径）。
                // 本批：?123/123（各 subLabel，label 须 trim，26 键的 label 带首尾空格）→ 数字板；
                // ABC → 回主键盘（label 即目的地，不走 RETURN_LAST，见研究报告 §4）；
                // 返回 → ResumeAction（与出厂数字板返回键同动作）。
                val tap = when {
                    sub == "Symbol" -> SkinAction.KeyboardType("symbolic")
                    label.trim() in setOf("?123", "123") -> SkinAction.KeyboardType("numeric")
                    label == "ABC" -> SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD)
                    label == "返回" -> SkinAction.Command(WhitelistAction.RESUME)
                    else -> null
                }
                if (tap != null) base.copy(label = label, secondaryLabel = sub, tap = tap)
                else base.copy(label = label, secondaryLabel = sub)
            }
            "SymbolKey" -> {
                val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull ?: return null
                base.copy(
                    label = label,
                    tap = SkinAction.Command(WhitelistAction.SYMBOL, label),
                    swipeUp = swipeUpOf(keyObj),
                    swipeDown = swipeDownOf(keyObj),
                    swipeLeft = swipeLeftOf(keyObj),
                    swipeRight = swipeRightOf(keyObj),
                )
            }
            "NumPadKey" -> {
                val label = (keyObj["label"] as? JsonPrimitive)?.contentOrNull ?: return null
                val sym = (keyObj["sym"] as? JsonPrimitive)?.contentOrNull
                base.copy(label = label, secondaryLabel = sym, tap = SkinAction.Text(label))
            }
            "PlaceholderKey" -> base.copy(label = "")
            else -> null
        }
    }

    /**
     * 四向滑动读取：上滑读新键名 `swipeUp`，无则回落旧键名 `swipe`
     *（水彩／9+18+26 键两套内置布局用 `swipeUp` 写上滑，旧口径
     * 只读 `swipe` 会静默丢动作）；其余三向各读本名，无回落。
     */
    private fun swipeUpOf(keyObj: JsonObject): SkinAction? =
        mapMacro(keyObj["swipeUp"] as? JsonObject)
            ?: mapMacro(keyObj["swipe"] as? JsonObject)

    private fun swipeDownOf(keyObj: JsonObject): SkinAction? =
        mapMacro(keyObj["swipeDown"] as? JsonObject)

    private fun swipeLeftOf(keyObj: JsonObject): SkinAction? =
        mapMacro(keyObj["swipeLeft"] as? JsonObject)

    private fun swipeRightOf(keyObj: JsonObject): SkinAction? =
        mapMacro(keyObj["swipeRight"] as? JsonObject)

    /**
     * 宏映射：`{"macro": [步骤…]}` → 单个动作（单步直出，多步组合，
     * 空步／全不可映射 → null）。步骤类型只认 text／tap／edit／
     * layer／command 五种，其余（应用直达、组合快捷键）返回 null。
     * tap 步骤的键对象形如 `{"key": "Q"}`（键名为按键符号名，
     * 如 "Q"／"KP_1"／"Shift_L"）；旧文件单字段键名由下方兜底读取（S6 旧文件兼容口径）。
     * command 步骤形如 `{"type":"command","action":"toggle_ascii_mode"}`
     *（m6：与 LayoutActionJson.decode 的 command 口径一致——
     * fromFormatName 白名单 + ValueRule 校验；运行时不新增分支，
     * SkinAction.Command 已由 KeyActionMapping 执行）。
     */
    private fun mapMacro(node: JsonObject?): SkinAction? {
        val steps = node?.get("macro") as? JsonArray ?: return null
        val mapped = steps.mapNotNull { (it as? JsonObject)?.let(::mapStep) }
        if (mapped.isEmpty()) return null
        return if (mapped.size == 1) mapped[0] else SkinAction.Combine(mapped)
    }

    private fun mapStep(step: JsonObject): SkinAction? {
        return when ((step["type"] as? JsonPrimitive)?.contentOrNull) {
            "text" -> {
                val text = (step["text"] as? JsonPrimitive)?.contentOrNull
                if (text.isNullOrEmpty()) null else SkinAction.Text(text)
            }
            "tap" -> {
                val keys = step["keys"] as? JsonArray ?: return null
                if (keys.isEmpty()) return null
                val mapped = keys.mapNotNull { keyNode ->
                    val keyObj = keyNode as? JsonObject ?: return@mapNotNull null
                    val name = keyNameOf(keyObj) ?: return@mapNotNull null
                    mapKeyName(name)
                }
                if (mapped.size != keys.size || mapped.isEmpty()) return null
                if (mapped.size == 1) mapped[0] else SkinAction.Combine(mapped)
            }
            "edit" -> when ((step["action"] as? JsonPrimitive)?.contentOrNull) {
                "selectAll" -> SkinAction.Command(WhitelistAction.HASH_SELECT_TEXT)
                "copy" -> SkinAction.Command(WhitelistAction.HASH_COPY)
                "cut" -> SkinAction.Command(WhitelistAction.HASH_CUT)
                "paste" -> SkinAction.Command(WhitelistAction.HASH_PASTE)
                "undo" -> SkinAction.Command(WhitelistAction.UNDO)
                "redo" -> SkinAction.Command(WhitelistAction.REDO)
                else -> null
            }
            "layer" -> when ((step["mode"] as? JsonPrimitive)?.contentOrNull) {
                "back" -> SkinAction.Command(WhitelistAction.RETURN_LAST_KEYBOARD)
                "to", "osl" -> layerTargetAction((step["target"] as? JsonPrimitive)?.contentOrNull)
                else -> null
            }
            // m6：command 步骤（与 LayoutActionJson.decode 同口径）。
            "command" -> {
                val name = (step["action"] as? JsonPrimitive)?.contentOrNull ?: return null
                val action = WhitelistAction.fromFormatName(name) ?: return null
                val value = (step["value"] as? JsonPrimitive)?.contentOrNull
                if (action.valueRule == WhitelistAction.ValueRule.REQUIRED && value.isNullOrEmpty()) return null
                if (action.valueRule == WhitelistAction.ValueRule.FORBIDDEN && value != null) return null
                SkinAction.Command(action, value)
            }
            else -> null
        }
    }

    /**
     * layer 目标映射（`"to"` 与 `"osl"` 共用一张表；研究报告 §3.1）：
     * 中文目标按文件内同名键盘的实际内容翻成出厂键盘类型／回主键盘，
     * 与英文目标（Symbol／Emoji／Kaomoji）走同一运行时路径，不新增
     * 运行时分支。无等价板的目标（`常用语`／`编缉`／`test`／
     * `[公共] symbol 键盘 2`）返回 null，键保持空操作，不接错板。
     * `osl` 是一次层，Hime 无一次层机制，按 `"to"` 处理即变粘性切换
     * （符号／表情板均有返回路径；见研究报告 §3.3）。
     */
    private fun layerTargetAction(target: String?): SkinAction? = when (target) {
        "Symbol", "符号", "[公共] 中符键盘", "[公共] 英符键盘", "[公共] symbol 键盘", "symbol" ->
            SkinAction.KeyboardType("symbolic")
        "Emoji", "表情" -> SkinAction.KeyboardType("emojis")
        "Kaomoji" -> SkinAction.KeyboardType("kaomoji")
        "数字", "[公共] 数字键盘", "Number", "rime:数字" -> SkinAction.KeyboardType("numeric")
        "rime", "rime:中文九键" -> SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD)
        "full_26", "临时26" -> SkinAction.KeyboardType("alphabetic")
        else -> null
    }

    /**
     * 宏 tap 步骤的键名读取：新格式 `{"key": "Q"}`；旧文件单字段键名由下方兜底读取（S6：旧用户布局的宏不得静默失效）；无键名时取对象唯一字段的值（未知单字段形状兜底）。新旧字段同在时新键优先。
     */
    private fun keyNameOf(keyObj: JsonObject): String? {
        val named = keyObj["key"]
        (named as? JsonPrimitive)?.contentOrNull?.let { return it }
        return keyObj.values.firstOrNull()
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
    }

    /**
     * 键名映射：单字符直送组字；小键盘键名换算为对应字符；具名功能
     * 键按白名单映射；虎整句18键双字母键自定义码（0x0100e100–
     * 0x0100e107）按双字母喂组字；上下翻页无白名单动作 → null
     * （上层落空操作）。
     */
    /**
     * FMT-m34：本表只用于预置包 JSON 格式（键名 → 动作），
     * 不保证跨格式同 token 同义（另四张表见 ThemeModelBuilder.mapClickAction、
     * LayoutYamlCodec.tokenToAction、BdsSkinParser.mapAction、
     * AppearanceJsonReader.mapAction 各表头注）。
     */
    private fun mapKeyName(name: String): SkinAction? {
        if (name.length == 1) return SkinAction.Text(name)
        when (name) {
            "Back", "BackSpace", "Delete" -> return SkinAction.Command(WhitelistAction.DELETE)
            "Left" -> return SkinAction.Command(WhitelistAction.CURSOR_LEFT)
            "Right" -> return SkinAction.Command(WhitelistAction.CURSOR_RIGHT)
            "Home" -> return SkinAction.Command(WhitelistAction.HOME)
            "End" -> return SkinAction.Command(WhitelistAction.END)
            "Tab" -> return SkinAction.Command(WhitelistAction.TAB)
            "Escape" -> return SkinAction.Command(WhitelistAction.ESCAPE)
            "Space", "space" -> return SkinAction.Command(WhitelistAction.SPACE)
            "Return" -> return SkinAction.Command(WhitelistAction.ENTER)
            "Caps_Lock" -> return SkinAction.Command(WhitelistAction.CAPS)
            "Shift_L", "Shift_R" -> return SkinAction.Command(WhitelistAction.MOMENTARY_SHIFT)
            "apostrophe" -> return SkinAction.Text("'")
            "asciicircum" -> return SkinAction.Text("^")
            "asciitilde" -> return SkinAction.Text("~")
            "asterisk" -> return SkinAction.Text("*")
            "at" -> return SkinAction.Text("@")
            "backslash" -> return SkinAction.Text("\\")
            "braceleft" -> return SkinAction.Text("{")
            "braceright" -> return SkinAction.Text("}")
            "bracketleft" -> return SkinAction.Text("[")
            "bracketright", "Bracket_R" -> return SkinAction.Text("]")
            "colon" -> return SkinAction.Text(":")
            "comma" -> return SkinAction.Text(",")
            "equal" -> return SkinAction.Text("=")
            "ellipsis" -> return SkinAction.Text("...")
            "exclam" -> return SkinAction.Text("!")
            "grave" -> return SkinAction.Text("`")
            "greater" -> return SkinAction.Text(">")
            "less" -> return SkinAction.Text("<")
            "minus" -> return SkinAction.Text("-")
            "numbersign" -> return SkinAction.Text("#")
            "parenleft" -> return SkinAction.Text("(")
            "parenright" -> return SkinAction.Text(")")
            "percent" -> return SkinAction.Text("%")
            "period" -> return SkinAction.Text(".")
            "plus" -> return SkinAction.Text("+")
            "question" -> return SkinAction.Text("?")
            "quotedbl" -> return SkinAction.Text("\"")
            "semicolon" -> return SkinAction.Text(";")
            "slash" -> return SkinAction.Text("/")
            "underscore" -> return SkinAction.Text("_")
            "Multiply" -> return SkinAction.Text("*")
            "KP_Add" -> return SkinAction.Text("+")
            "KP_Subtract" -> return SkinAction.Text("-")
            "KP_Multiply" -> return SkinAction.Text("*")
            "KP_Divide" -> return SkinAction.Text("/")
            "KP_Decimal" -> return SkinAction.Text(".")
            "KP_Equal" -> return SkinAction.Text("=")
            "KP_Separator" -> return SkinAction.Text(",")
            // 虎整句18键中文板双字母键自定义码（XKB 口径 = Unicode 私用区
            // U+E100-U+E107，无标准键名）：点按喂双字母进组字，与连打两键
            // 等价（Text 经 KeySequenceAction → simulateKeySequence 逐键喂引擎）。
            "0x0100e100" -> return SkinAction.Text("qw")
            "0x0100e101" -> return SkinAction.Text("er")
            "0x0100e102" -> return SkinAction.Text("yu")
            "0x0100e103" -> return SkinAction.Text("as")
            "0x0100e104" -> return SkinAction.Text("fg")
            "0x0100e105" -> return SkinAction.Text("kl")
            "0x0100e106" -> return SkinAction.Text("zx")
            "0x0100e107" -> return SkinAction.Text("vb")
        }
        if (name.startsWith("KP_") && name.length == 4 && name[3].isDigit()) {
            return SkinAction.Text(name[3].toString())
        }
        return null
    }
}

/** 单套预置布局包：解析产物（[LayoutModel]）＋登记信息＋映射统计。 */
data class LayoutPack(
    val layoutId: String,
    /** 显示名：来源布局名（原文件名去前后缀），不由 ASCII 资产文件名现算。 */
    val name: String,
    val model: LayoutModel,
    val assetPath: String,
    /** 实际取用的键盘（8 套为 `rime.default`；4 套恢复布局为顶层 `default`；回落时为所取键盘名）。 */
    val mainKeyboard: String,
    /** 文件内全部键盘名（主键盘之外各分板，供后续多键盘包扩展参考）。 */
    val keyboards: List<String>,
    /** 点按动作已映射的键数。 */
    val mappedKeys: Int,
    /** 点按为空操作的键数（层切换／应用动作未接，键保留显示）。 */
    val inertKeys: Int,
    /** 未知类型／畸形而跳过的键数。 */
    val skippedKeys: Int,
    /** 人读诊断（空操作／跳过键的汇总说明）。 */
    val notes: List<String>,
)

sealed interface LayoutPackResult {
    data class Ok(val pack: LayoutPack) : LayoutPackResult
    data class Fail(val reason: String) : LayoutPackResult
}
