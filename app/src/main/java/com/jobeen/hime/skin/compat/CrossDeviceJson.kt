// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.skinReadIssue
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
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
import com.jobeen.hime.base.util.asSafeObject
import com.jobeen.hime.base.util.asSafePrimitive
import kotlinx.serialization.json.jsonObject

/**
 * 跨端布局/外观 JSON 互通（C22）：布局与外观 JSON 按共享 wire format
 * 实现往返一致，与 F10 的直读同一套 schema，不另发明格式。
 *
 * 与 F10 的 [AppearanceJsonReader] 的分工：
 * - F10 只解码、丢未知字段、部分字段不消费（侧栏、候选区、分体、
 *   备注、九键字段、双语 asciiValue、合并键 codes 均丢弃或只记 issue）；
 * - 本编解码器做全字段往返：解码建强类型模型 + 校验 wire 合规，
 *   编码从源树出发覆写已知字段、未知节点原样带回，同一份文档
 *   解码再编码后逐字段一致。
 *
 * Wire 布局文档形状（字段名与取值即 wire 上的写法）：
 * `{id, name, input{schemaID?, builtinLayout?}, rows[{keys[]}],`
 * ` auxiliaryAreas?[{position, role, keys[]}], candidateArea?{candidates, reading},`
 * ` split?{activation, automaticGap?, gapFraction?, rowBreaks?}, note?,`
 * ` longPressDelay?, t9FirstKeyBehavior?, t9QuickSymbols?}`；
 * 键：`{label, secondaryLabel?, width?, action{type, value?, asciiValue?},`
 * ` longPress?[{label, action}], titleMode?, codes?}`。
 * Wire 外观文档形状沿用 [AppearanceJsonReader] 的
 * `{formatVersion, id, name, author?, appearance, skin, candidateBar?}` /
 * 裸皮肤 `{formatVersion, id, name, variants, typography, keycap, spacing}`。
 *
 * 校验口径：照 wire 校验规则（动作种取值、翻页目标、假名行、
 * 候选区 reading 蕴含 candidates、消歧侧栏必须为空、九键字段
 * 只在 9 键布局上、分体拆点在行键数内）；不合规整文件拒收
 * （返回 null），不静默回落。分体校验复用 [SplitConfiguration]。
 * 未知顶层/键级字段不拒收，解码保留、编码带回。
 *
 * 本轮只验 JSON 往返一致；对端（iOS）不在验证范围。本地参考源
 * 只有 wire schema 与既有测试资源，未含对端测试资源目录，
 * 因此验收以本仓测试资源（既有布局/外观 fixture + 手写 9 键
 * fixture）上的往返一致为准。
 */
object CrossDeviceJson {

    /** 布局文档上限，与 F10 直读同口径（1 MB）。 */
    const val MAX_LAYOUT_BYTES = 1024 * 1024
    const val MAX_ROWS = 64
    const val MAX_KEYS_TOTAL = 1024
    const val MAX_KEYS_PER_ROW = 128
    const val MAX_AUX_AREAS = 8
    const val MAX_LONG_PRESS = 32

    /** 外观文档上限（无图 256 KB、带图 2 MB），与 F10 直读同口径。 */
    const val MAX_APPEARANCE_BYTES = 256 * 1024
    const val MAX_APPEARANCE_BYTES_WITH_IMAGE = 2 * 1024 * 1024

    /** 内置布局 wire 名。 */
    val BUILTIN_LAYOUTS: Set<String> = setOf("qwerty26", "merged14", "merged18", "phone9")

    /** 假名 12 键的行 id。 */
    val KANA_ROW_IDS: Set<String> =
        setOf("a", "ka", "sa", "ta", "na", "ha", "ma", "ya", "ra", "wa", "punctuation")

    private val prettyJson = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        explicitNulls = false
    }

    // MARK: - Wire 模型

    data class WireAction(
        val type: String,
        val value: String? = null,
        val asciiValue: String? = null,
    )

    data class WireOption(val label: String, val action: WireAction)

    data class WireKey(
        val label: String,
        val secondaryLabel: String? = null,
        val width: Double? = null,
        val action: WireAction,
        val longPress: List<WireOption>? = null,
        val titleMode: String? = null,
        val codes: String? = null,
        val iconSlot: String? = null,
    ) {
        val widthWeight: Double get() = width ?: 1.0
    }

    data class WireRow(val keys: List<WireKey>)

    data class WireInput(val schemaID: String? = null, val builtinLayout: String? = null)

    data class WireAuxiliaryArea(val position: String, val role: String, val keys: List<WireKey>)

    data class WireCandidateArea(val candidates: Boolean, val reading: Boolean)

    data class WireSplit(
        val activation: String,
        val automaticGap: Boolean? = null,
        val gapFraction: Double? = null,
        val rowBreaks: List<Int>? = null,
    ) {
        // SK-M3 注：保持公开。调用方在 WireSplit 类外（本文件 decode 路）；
        // 成员的 private 是类内可见，不是文件内可见，收窄会断编译
        //（PR #338 首轮 CI 红）。
        fun toSplitConfiguration(): SplitConfiguration = SplitConfiguration(
            activation = when (activation) {
                "off" -> SplitConfiguration.Activation.OFF
                "always" -> SplitConfiguration.Activation.ALWAYS
                else -> SplitConfiguration.Activation.AUTOMATIC
            },
            rowBreaks = rowBreaks ?: emptyList(),
            gapFraction = gapFraction ?: SplitConfiguration.DEFAULT_GAP_FRACTION,
            automaticGap = automaticGap ?: true,
        )
    }

    /**
     * 解码后的 wire 布局文档：强类型字段 + 原始树。
     * [sourceTree] 是往返的真相：编码时从它出发覆写已知字段，
     * 模型未覆盖的未知节点原样带回，不剥除。
     */
    data class CrossDeviceLayout(
        val id: String,
        val name: String,
        val input: WireInput,
        val rows: List<WireRow>,
        val auxiliaryAreas: List<WireAuxiliaryArea>? = null,
        val candidateArea: WireCandidateArea? = null,
        val split: WireSplit? = null,
        val note: String? = null,
        val longPressDelay: Double? = null,
        val t9FirstKeyBehavior: String? = null,
        val t9QuickSymbols: String? = null,
        val sourceTree: JsonObject,
        val issues: List<SkinIssue> = emptyList(),
    ) {
        val keyCount: Int get() = rows.sumOf { it.keys.size }

        /**
         * 主行 → [LayoutModel]（复用 F10 的动作映射）。侧栏不进主行，记 issue。
         * FMT-m15：转换期新产生的 issue（侧栏保留、动作映射）经 [issuesOut]
         * 返回调用方——此前只进局部表，随返回的 LayoutModel 一起丢弃。
         */
        fun toLayoutModel(issuesOut: MutableList<SkinIssue>? = null): LayoutModel {
            val issues = mutableListOf<SkinIssue>()
            val areaKeys = auxiliaryAreas.orEmpty().sumOf { it.keys.size }
            if (areaKeys > 0) {
                issues += skinReadIssue(
                    "auxiliary_area_retained",
                    "",
                    id,
                    template = R.string.skin_issue_auxiliary_area_retained,
                    args = listOf(areaKeys.toString()),
                )
            }
            val rows = rows.mapIndexed { rowIdx, row ->
                row.keys.mapIndexed { colIdx, key ->
                    val tap = AppearanceJsonReader.mapAction(
                        AppearanceJsonReader.LayoutActionDoc(key.action.type, key.action.value, key.action.asciiValue),
                        issues,
                    ) ?: SkinAction.Command(WhitelistAction.NONE)
                    val longPress = key.longPress?.mapNotNull { opt ->
                        AppearanceJsonReader.mapAction(
                            AppearanceJsonReader.LayoutActionDoc(opt.action.type, opt.action.value, opt.action.asciiValue),
                            issues,
                        )
                    }?.ifEmpty { null }
                    LayoutKeyModel(
                        stableId = "r${rowIdx}c${colIdx}",
                        label = key.label,
                        widthWeight = key.widthWeight,
                        rowSpan = 1,
                        alignSpanEnd = false,
                        tap = tap,
                        swipeUp = null,
                        swipeDown = null,
                        longPress = longPress,
                        secondaryLabel = key.secondaryLabel,
                        iconSlot = key.iconSlot,
                    )
                }
            }
            issuesOut?.addAll(issues)
            return LayoutModel(layoutId = id, name = name, rows = rows)
        }

        /** 编码：从源树出发覆写已知字段，未知节点原样带回。 */
        fun encode(): String = encodeLayoutTree(this)
    }

    /**
     * 解码后的 wire 外观文档：[SkinStyle] + 原始树 + 候选栏原节点。
     * [appearance] 为 null 时是裸皮肤文档（无 appearance/candidateBar）。
     */
    data class CrossDeviceAppearance(
        val id: String,
        val name: String,
        val author: String? = null,
        val appearance: String? = null,
        val style: SkinStyle,
        val candidateBar: JsonElement? = null,
        val sourceTree: JsonObject,
        val issues: List<SkinIssue> = emptyList(),
    ) {
        /** 编码：从源树出发覆写样式字段，未知节点原样带回。 */
        fun encode(): String = encodeAppearanceTree(this)
    }

    // MARK: - 布局解码

    /** Wire 布局文档 → 强类型模型；不合规/超预算/非 JSON 返回 null。 */
    fun decodeLayout(text: String): CrossDeviceLayout? {
        if (text.isBlank() || text.toByteArray(Charsets.UTF_8).size > MAX_LAYOUT_BYTES) return null
        val tree = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        return decodeLayoutTree(tree)
    }

    fun decodeLayoutTree(tree: JsonObject): CrossDeviceLayout? {
        val id = tree["id"]?.asSafePrimitive()?.contentOrNull?.trim().orEmpty()
        val name = tree["name"]?.asSafePrimitive()?.contentOrNull.orEmpty()
        if (id.isEmpty() || name.isBlank()) return null
        val inputObj = tree["input"] as? JsonObject ?: return null
        val schemaID = inputObj["schemaID"]?.asSafePrimitive()?.contentOrNull
        val builtinLayout = inputObj["builtinLayout"]?.asSafePrimitive()?.contentOrNull
        if (schemaID != null && schemaID.isBlank()) return null
        if (builtinLayout != null && builtinLayout !in BUILTIN_LAYOUTS) return null
        if (schemaID == null && builtinLayout == null) return null
        val input = WireInput(schemaID, builtinLayout)
        val rowsNode = tree["rows"]?.asSafeArray() ?: return null
        if (rowsNode.isEmpty() || rowsNode.size > MAX_ROWS) return null
        // FMT-m32：issues 表提前建（decodeKey 的宽度 issue 在此收集）。
        val issues = mutableListOf<SkinIssue>()
        val rows = mutableListOf<WireRow>()
        var totalKeys = 0
        for (rowNode in rowsNode) {
            val keysNode = (rowNode as? JsonObject)?.get("keys")?.asSafeArray() ?: return null
            if (keysNode.isEmpty() || keysNode.size > MAX_KEYS_PER_ROW) return null
            totalKeys += keysNode.size
            if (totalKeys > MAX_KEYS_TOTAL) return null
            val keys = mutableListOf<WireKey>()
            for (keyNode in keysNode) {
                keys += decodeKey(keyNode as? JsonObject ?: return null, issues) ?: return null
            }
            rows += WireRow(keys)
        }
        val isPhone = builtinLayout == "phone9"
        val auxiliaryAreas = (tree["auxiliaryAreas"] as? JsonArray)
            ?.takeIf { it.size <= MAX_AUX_AREAS }?.map { areaNode ->
            val area = areaNode as? JsonObject ?: return null
            val position = area["position"]?.asSafePrimitive()?.contentOrNull ?: return null
            val role = area["role"]?.asSafePrimitive()?.contentOrNull ?: return null
            if (position != "leading" && position != "trailing") return null
            if (role != "punctuation" && role != "editing" && role != "disambiguation") return null
            // 消歧侧栏是动态引擎区，静态键不合法。
            val keysNode = area["keys"]?.asSafeArray() ?: return null
            if (keysNode.size > MAX_KEYS_PER_ROW) return null
            totalKeys += keysNode.size
            if (totalKeys > MAX_KEYS_TOTAL) return null
            val keys = mutableListOf<WireKey>()
            for (keyNode in keysNode) {
                keys += decodeKey(keyNode as? JsonObject ?: return null, issues) ?: return null
            }
            if (role == "disambiguation" && keys.isNotEmpty()) return null
            WireAuxiliaryArea(position, role, keys)
        }
        val candidateArea = (tree["candidateArea"] as? JsonObject)?.let { area ->
            val candidates = area["candidates"]?.asSafePrimitive()?.booleanOrNull ?: return null
            val reading = area["reading"]?.asSafePrimitive()?.booleanOrNull ?: return null
            if (reading && !candidates) return null
            WireCandidateArea(candidates, reading)
        }
        val split = (tree["split"] as? JsonObject)?.let { splitObj ->
            val activation = splitObj["activation"]?.asSafePrimitive()?.contentOrNull ?: return null
            if (activation != "off" && activation != "automatic" && activation != "always") return null
            val automaticGap = splitObj["automaticGap"]?.asSafePrimitive()?.booleanOrNull
            val gapFraction = splitObj["gapFraction"]?.asSafePrimitive()?.doubleOrNull
            if (gapFraction != null && (!gapFraction.isFinite() || gapFraction !in 0.0..0.85)) return null
            val rowBreaks = (splitObj["rowBreaks"] as? JsonArray)?.map { item ->
                item.asSafePrimitive()?.intOrNull ?: return null
            }
            val wireSplit = WireSplit(activation, automaticGap, gapFraction, rowBreaks)
            runCatching { wireSplit.toSplitConfiguration().validate(rows.map { it.keys.size }) }
                .getOrNull() ?: return null
            wireSplit
        }
        val note = tree["note"]?.asSafePrimitive()?.contentOrNull
        val longPressDelay = tree["longPressDelay"]?.asSafePrimitive()?.doubleOrNull
        if (longPressDelay != null && (!longPressDelay.isFinite() || longPressDelay <= 0.0)) return null
        val t9FirstKeyBehavior = tree["t9FirstKeyBehavior"]?.asSafePrimitive()?.contentOrNull
        if (t9FirstKeyBehavior != null) {
            if (t9FirstKeyBehavior != "quickSymbols" && t9FirstKeyBehavior != "custom") return null
            if (!isPhone) return null
        }
        val t9QuickSymbols = tree["t9QuickSymbols"]?.asSafePrimitive()?.contentOrNull
        if (t9QuickSymbols != null) {
            if (!isPhone) return null
            // 空串选内置序列；非空须字符互不重复。
            if (t9QuickSymbols.toSet().size != t9QuickSymbols.length) return null
        }
        // FMT-m32 注：wire 的 width 是任意权重（空格 4.0 等），不是占比，
        // 故不在此按行归一（归一是运行时构建期的事）；无效宽度已在
        // decodeKey 里记 issue 并按 1 份计（width = null → 1.0），
        // 即 LayoutModelJson “记 issue + 行内均分”在 wire 语义下的等价口径。
        // issues 表已在行循环前建好（decodeKey 的宽度 issue 在此收集）。
        if (tree["input"]?.asSafeObject()?.containsKey("schemaID") == true && schemaID == null) {
            issues += skinReadIssue(
                "wire_input_empty_schema",
                "",
                id,
                template = R.string.skin_issue_wire_input_empty_schema,
            )
        }
        return CrossDeviceLayout(
            id = id,
            name = name,
            input = input,
            rows = rows,
            auxiliaryAreas = auxiliaryAreas,
            candidateArea = candidateArea,
            split = split,
            note = note,
            longPressDelay = longPressDelay,
            t9FirstKeyBehavior = t9FirstKeyBehavior,
            t9QuickSymbols = t9QuickSymbols,
            sourceTree = tree,
            issues = issues,
        )
    }

    /**
     * FMT-m32：宽度非法与 [LayoutModelJson] 统一——记 issue 后行内均分，
     * 不再整文件拒收（单个坏宽度拒整文件过重）。均分在本函数外做：
     * 本函数只记 issue 并把宽度置 null（= 1 份），调用方
     * [decodeLayoutTree] 在行和 > 1.0 时按行归一。
     */
    private fun decodeKey(
        obj: JsonObject,
        issues: MutableList<SkinIssue>,
    ): WireKey? {
        val label = obj["label"]?.asSafePrimitive()?.contentOrNull.orEmpty()
        if (label.isEmpty()) return null
        val widthRaw = obj["width"]?.asSafePrimitive()?.doubleOrNull
        val width = if (widthRaw != null && (!widthRaw.isFinite() || widthRaw <= 0.0)) {
            issues += skinReadIssue(
                "wire_key_width_invalid", "",
                template = R.string.skin_issue_wire_key_width_invalid, args = listOf(label),
            )
            null
        } else {
            widthRaw
        }
        val action = decodeAction(obj["action"] as? JsonObject ?: return null) ?: return null
        val longPressNode = obj["longPress"] as? JsonArray
        if (longPressNode != null && longPressNode.size > MAX_LONG_PRESS) return null
        val longPress = longPressNode?.map { item ->
            val opt = item as? JsonObject ?: return null
            val optLabel = opt["label"]?.asSafePrimitive()?.contentOrNull.orEmpty()
            if (optLabel.isEmpty()) return null
            val optAction = decodeAction(opt["action"] as? JsonObject ?: return null) ?: return null
            WireOption(optLabel, optAction)
        }
        val titleMode = obj["titleMode"]?.asSafePrimitive()?.contentOrNull
        if (titleMode != null && titleMode != "automatic" && titleMode != "custom") return null
        return WireKey(
            label = label,
            secondaryLabel = obj["secondaryLabel"]?.asSafePrimitive()?.contentOrNull,
            width = width,
            action = action,
            longPress = longPress,
            titleMode = titleMode,
            codes = obj["codes"]?.asSafePrimitive()?.contentOrNull,
            iconSlot = obj["iconSlot"]?.asSafePrimitive()?.contentOrNull
                ?.takeIf { it.isNotBlank() },
        )
    }

    /** 动作校验（wire 规则）：种与取值的组合不合法即整文件拒收。 */
    private fun decodeAction(obj: JsonObject): WireAction? {
        val type = obj["type"]?.asSafePrimitive()?.contentOrNull ?: return null
        val value = obj["value"]?.asSafePrimitive()?.contentOrNull
        val asciiValue = obj["asciiValue"]?.asSafePrimitive()?.contentOrNull
        if (type != "literal" && asciiValue != null) return null
        when (type) {
            "code" -> {
                if (value == null || value.length != 1 || value[0].code !in 33..126) return null
            }
            "literal" -> {
                if (value.isNullOrEmpty()) return null
                if (asciiValue != null && asciiValue.isEmpty()) return null
            }
            "modeSwitch" -> {
                if (value != null && value != "nextLayout") return null
            }
            "pageSwitch" -> {
                if (value != "letters" && value != "numeric" && value != "symbols") return null
            }
            "layoutPageSwitch" -> {
                val parts = value?.split(":") ?: return null
                if (parts.size != 2 || parts[0] !in BUILTIN_LAYOUTS) return null
                if (parts[1] != "numeric" && parts[1] != "symbols") return null
            }
            "languageSwitch" -> {
                if (value != null && value != "symbols" && value != "letters") return null
            }
            "kana" -> {
                if (value == null || value !in KANA_ROW_IDS) return null
            }
            "shift", "symbolLock", "clearInput",
            "space", "backspace", "enter", "globe", "kanaModifier", "cursorLeft" -> {
                if (value != null) return null
            }
            else -> return null
        }
        return WireAction(type, value, asciiValue)
    }

    // MARK: - 布局编码

    /** [LayoutModel] → wire 布局文档（新建，无源树；调用方供 input）。 */
    fun layoutFromModel(
        model: LayoutModel,
        input: WireInput,
        split: WireSplit? = null,
        note: String? = null,
        longPressDelay: Double? = null,
    ): CrossDeviceLayout {
        val issues = mutableListOf<SkinIssue>()
        // 总高分档字段（D 项）同样是 Hime 自有字段：任一在位即记一条诊断。
        if (model.heightPercent != null || model.heightPercentLandscape != null ||
            model.heightPercentTablet != null || model.heightPercentTabletLandscape != null
        ) {
            issues += skinReadIssue(
                "height_percent_not_in_wire",
                "",
                model.layoutId,
                template = R.string.skin_issue_height_percent_not_in_wire,
            )
        }
        if (model.patchOf != null) {
            issues += skinReadIssue(
                "patch_of_not_in_wire",
                "",
                model.layoutId,
                template = R.string.skin_issue_patch_of_not_in_wire,
            )
        }
        // FMT-m16：其余丢弃字段同样记 issue（与 heightPercent/patchOf
        // 同口径，每类至多一条）：auxBar、swipe 四向、preedit*、
        // uppercasedTap、repeat、styleRef、styleOverrides、rowSpan、
        // spanCol/End、landscapeWidthWeight。
        val allKeys = model.rows.flatten()
        fun fieldIssue(field: String) {
            issues += skinReadIssue(
                "layout_field_not_in_wire",
                "",
                model.layoutId,
                template = R.string.skin_issue_layout_field_not_in_wire,
                args = listOf(field),
            )
        }
        if (model.auxBar != null) fieldIssue("auxBar")
        if (allKeys.any { it.swipeUp != null || it.swipeDown != null || it.swipeLeft != null || it.swipeRight != null }) {
            fieldIssue("swipeUp/swipeDown/swipeLeft/swipeRight")
        }
        if (allKeys.any { it.preeditTap != null || it.preeditSwipeUp != null || it.preeditSwipeDown != null || it.preeditSwipeLeft != null || it.preeditSwipeRight != null }) {
            fieldIssue("preeditTap/preeditSwipe*")
        }
        if (allKeys.any { it.uppercasedTap != null }) fieldIssue("uppercasedTap")
        if (allKeys.any { it.repeat != null }) fieldIssue("repeat")
        if (allKeys.any { it.styleRef != null }) fieldIssue("styleRef")
        if (allKeys.any { it.styleOverrides != null }) fieldIssue("styleOverrides")
        if (allKeys.any { it.rowSpan != 1 }) fieldIssue("rowSpan")
        if (allKeys.any { it.spanCol != null || it.spanColEnd != null }) fieldIssue("spanCol/spanColEnd")
        if (allKeys.any { it.landscapeWidthWeight != null }) fieldIssue("landscapeWidthWeight")
        val rows = model.rows.map { row ->
            WireRow(row.map { key -> keyFromModel(key, issues) })
        }
        val layout = CrossDeviceLayout(
            id = model.layoutId,
            name = model.name,
            input = input,
            rows = rows,
            split = split,
            note = note,
            longPressDelay = longPressDelay,
            sourceTree = JsonObject(emptyMap()),
            issues = issues,
        )
        return layout.copy(sourceTree = encodeLayoutTree(layout).let { Json.parseToJsonElement(it).jsonObject })
    }

    private fun keyFromModel(key: LayoutKeyModel, issues: MutableList<SkinIssue>): WireKey {
        val action = actionFromModel(key.tap, key.label, issues)
        val longPress = key.longPress?.map { item ->
            WireOption(label = optionLabel(item, key.label), action = actionFromModel(item, key.label, issues))
        }?.ifEmpty { null }
        return WireKey(
            label = key.label,
            secondaryLabel = key.secondaryLabel,
            width = key.widthWeight.takeIf { it != 1.0 },
            action = action,
            longPress = longPress,
            iconSlot = key.iconSlot,
        )
    }

    private fun optionLabel(action: SkinAction?, fallback: String): String = when (action) {
        is SkinAction.Text -> action.value
        is SkinAction.Command -> action.value ?: fallback
        else -> fallback
    }

    /** 强类型动作 → wire 动作；无等价物时记 issue 后以 label 文本回落（与 F10 同口径）。 */
    private fun actionFromModel(action: SkinAction?, label: String, issues: MutableList<SkinIssue>): WireAction {
        when (action) {
            is SkinAction.Text -> {
                val v = action.value
                return if (v.length == 1 && v[0].code in 33..126) WireAction("code", v)
                else WireAction("literal", v)
            }
            is SkinAction.Command -> when (action.action) {
                WhitelistAction.SPACE -> return WireAction("space")
                WhitelistAction.DELETE -> return WireAction("backspace")
                WhitelistAction.ENTER -> return WireAction("enter")
                WhitelistAction.SWITCH_SYSTEM_IME -> return WireAction("globe")
                WhitelistAction.MOMENTARY_SHIFT -> return WireAction("shift")
                WhitelistAction.CLEAR -> return WireAction("clearInput")
                WhitelistAction.CURSOR_LEFT -> return WireAction("cursorLeft")
                WhitelistAction.COMMIT_DIRECT -> {
                    val v = action.value
                    if (!v.isNullOrEmpty()) return WireAction("literal", v)
                }
                WhitelistAction.SWITCH_LAYOUT -> when (action.value) {
                    "Qwerty" -> return WireAction("pageSwitch", "letters")
                    "Number" -> return WireAction("pageSwitch", "numeric")
                    "Symbol" -> return WireAction("pageSwitch", "symbols")
                }
                else -> Unit
            }
            is SkinAction.SendKeyEvent -> {
                if (action.keyCode == 21 && !action.ctrl && !action.shift && !action.alt && !action.meta) {
                    return WireAction("cursorLeft")
                }
            }
            else -> Unit
        }
        issues += skinReadIssue(
            "action_no_wire_equivalent",
            "",
            template = R.string.skin_issue_action_no_wire_equivalent,
            args = listOf(action?.let { it::class.simpleName }.orEmpty()),
        )
        return WireAction("literal", label)
    }

    private fun encodeLayoutTree(layout: CrossDeviceLayout): String {
        val knownKeys = setOf(
            "id", "name", "input", "rows", "auxiliaryAreas", "candidateArea",
            "split", "note", "longPressDelay", "t9FirstKeyBehavior", "t9QuickSymbols",
        )
        val out = layout.sourceTree.filterKeys { it !in knownKeys }.toMutableMap()
        out["id"] = JsonPrimitive(layout.id)
        out["name"] = JsonPrimitive(layout.name)
        val input = mutableMapOf<String, JsonElement>()
        layout.input.schemaID?.let { input["schemaID"] = JsonPrimitive(it) }
        layout.input.builtinLayout?.let { input["builtinLayout"] = JsonPrimitive(it) }
        out["input"] = JsonObject(input)
        val rowsJson = layout.rows.mapIndexed { rowIdx, row ->
            val keysJson = row.keys.mapIndexed { colIdx, key ->
                encodeKey(key, sourceKeyNode(layout.sourceTree, rowIdx, colIdx, null))
            }
            JsonObject(mapOf("keys" to JsonArray(keysJson)))
        }
        out["rows"] = JsonArray(rowsJson)
        layout.auxiliaryAreas?.let { areas ->
            val areasJson = areas.mapIndexed { areaIdx, area ->
                val keysJson = area.keys.mapIndexed { colIdx, key ->
                    encodeKey(key, sourceKeyNode(layout.sourceTree, areaIdx, colIdx, "auxiliaryAreas"))
                }
                // wire 要求 keys 字段恒写，即使为空。
                JsonObject(
                    mapOf(
                        "position" to JsonPrimitive(area.position),
                        "role" to JsonPrimitive(area.role),
                        "keys" to JsonArray(keysJson),
                    ),
                )
            }
            out["auxiliaryAreas"] = JsonArray(areasJson)
        }
        layout.candidateArea?.let { area ->
            out["candidateArea"] = JsonObject(
                mapOf(
                    "candidates" to JsonPrimitive(area.candidates),
                    "reading" to JsonPrimitive(area.reading),
                ),
            )
        }
        layout.split?.let { split ->
            val splitObj = mutableMapOf<String, JsonElement>()
            splitObj["activation"] = JsonPrimitive(split.activation)
            split.automaticGap?.let { splitObj["automaticGap"] = JsonPrimitive(it) }
            split.gapFraction?.let { value ->
                val sourceGap = (layout.sourceTree["split"] as? JsonObject)?.get("gapFraction")
                splitObj["gapFraction"] = num(value, sourceGap)
            }
            split.rowBreaks?.let { breaks ->
                splitObj["rowBreaks"] = JsonArray(breaks.map { JsonPrimitive(it) })
            }
            out["split"] = JsonObject(splitObj)
        }
        layout.note?.let { out["note"] = JsonPrimitive(it) }
        layout.longPressDelay?.let { out["longPressDelay"] = num(it, layout.sourceTree["longPressDelay"]) }
        layout.t9FirstKeyBehavior?.let { out["t9FirstKeyBehavior"] = JsonPrimitive(it) }
        layout.t9QuickSymbols?.let { out["t9QuickSymbols"] = JsonPrimitive(it) }
        return prettyJson.encodeToString(JsonElement.serializer(), JsonObject(out))
    }

    private fun sourceKeyNode(tree: JsonObject, rowIdx: Int, colIdx: Int, section: String?): JsonObject? {
        val rowsNode = if (section == null) {
            tree["rows"]?.asSafeArray()
        } else {
            tree[section]?.asSafeArray()
        } ?: return null
        val rowObj = rowsNode.getOrNull(rowIdx) as? JsonObject ?: return null
        return rowObj["keys"]?.asSafeArray()?.getOrNull(colIdx) as? JsonObject
    }

    private fun encodeKey(key: WireKey, sourceKey: JsonObject? = null): JsonObject {
        val out = mutableMapOf<String, JsonElement>()
        out["label"] = JsonPrimitive(key.label)
        key.secondaryLabel?.let { out["secondaryLabel"] = JsonPrimitive(it) }
        key.iconSlot?.let { out["iconSlot"] = JsonPrimitive(it) }
        key.width?.let { out["width"] = num(it, sourceKey?.get("width")) }
        val action = mutableMapOf<String, JsonElement>()
        action["type"] = JsonPrimitive(key.action.type)
        key.action.value?.let { action["value"] = JsonPrimitive(it) }
        key.action.asciiValue?.let { action["asciiValue"] = JsonPrimitive(it) }
        out["action"] = JsonObject(action)
        key.longPress?.let { options ->
            val optionsJson = options.map { opt ->
                val optAction = mutableMapOf<String, JsonElement>()
                optAction["type"] = JsonPrimitive(opt.action.type)
                opt.action.value?.let { optAction["value"] = JsonPrimitive(it) }
                opt.action.asciiValue?.let { optAction["asciiValue"] = JsonPrimitive(it) }
                JsonObject(
                    mapOf(
                        "label" to JsonPrimitive(opt.label),
                        "action" to JsonObject(optAction),
                    ),
                )
            }
            out["longPress"] = JsonArray(optionsJson)
        }
        key.titleMode?.let { out["titleMode"] = JsonPrimitive(it) }
        key.codes?.let { out["codes"] = JsonPrimitive(it) }
        return JsonObject(out)
    }

    /**
     * 数值写回：源写法数值与新值完全相等时原样保留写法
     * （整数 `4`、长小数 `0.20000000000000001` 均保形），
     * 否则写最短形式（整数写整数）——往返后 JSON 树逐字段一致。
     * [sourceNode] 须是该字段本身的节点（非父对象）。
     */
    private fun num(value: Double, sourceNode: JsonElement?): JsonPrimitive {
        val source = (sourceNode as? JsonPrimitive)?.takeIf { !it.isString }
        val raw = source?.contentOrNull
        if (raw != null && raw.toDoubleOrNull() == value) return source
        return if (value == value.toLong().toDouble()) {
            JsonPrimitive(value.toLong())
        } else {
            JsonPrimitive(value)
        }
    }

    private fun fieldNode(tree: JsonObject?, section: String, field: String): JsonElement? =
        (tree?.get(section) as? JsonObject)?.get(field)

    // MARK: - 外观解码/编码

    /**
     * Wire 外观/裸皮肤文档 → [SkinStyle] + 源树；布局文档/其他返回 null。
     * 样式校验复用 [AppearanceJsonReader]（非法值拒收整文件）。
     * 上限判定与直读同口径：先解析成树，按 `background.image` 节点定
     * 256 KB / 2 MB，不按 `"image"` 子串扫全文。
     */
    fun decodeAppearance(text: String): CrossDeviceAppearance? {
        if (text.isBlank()) return null
        // FMT-m38：与 AppearanceJsonReader.decode 同口径——先按三档上限的
        // 最大值（带图 2 MB）粗限，再解析成树查精确上限。
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_APPEARANCE_BYTES_WITH_IMAGE) return null
        val tree = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
        val limit = if (AppearanceJsonReader.backgroundImagePresent(tree)) {
            MAX_APPEARANCE_BYTES_WITH_IMAGE
        } else {
            MAX_APPEARANCE_BYTES
        }
        if (bytes.size > limit) return null
        val decoded = AppearanceJsonReader.decode(text) ?: return null
        if (decoded.style == null) return null
        val isAppearance = "skin" in tree
        return CrossDeviceAppearance(
            id = decoded.skinId,
            name = decoded.name,
            author = tree["author"]?.asSafePrimitive()?.contentOrNull
                ?: tree["skin"]?.asSafeObject()?.get("author")?.asSafePrimitive()?.contentOrNull,
            appearance = if (isAppearance) {
                tree["appearance"]?.asSafePrimitive()?.contentOrNull ?: "system"
            } else {
                null
            },
            style = decoded.style,
            candidateBar = tree["candidateBar"],
            sourceTree = tree,
            issues = decoded.issues,
        )
    }

    /** [SkinStyle] → wire 外观/裸皮肤文档（新建，无源树）。 */
    fun appearanceFromStyle(
        style: SkinStyle,
        id: String,
        name: String,
        author: String? = null,
        appearance: String? = "system",
        candidateBar: JsonElement? = null,
    ): CrossDeviceAppearance {
        val appearanceDoc = CrossDeviceAppearance(
            id = id,
            name = name,
            author = author,
            appearance = appearance,
            style = style,
            candidateBar = candidateBar,
            sourceTree = JsonObject(emptyMap()),
        )
        return appearanceDoc.copy(
            sourceTree = Json.parseToJsonElement(encodeAppearanceTree(appearanceDoc)).jsonObject,
        )
    }

    private fun encodeAppearanceTree(doc: CrossDeviceAppearance): String {
        val style = doc.style
        val sourceSkin = doc.sourceTree["skin"]?.asSafeObject()
            ?: if ("variants" in doc.sourceTree) doc.sourceTree else null
        val isAppearance = doc.appearance != null || "skin" in doc.sourceTree
        val skinTree = buildSkinTree(style, sourceSkin, doc.id, doc.name)
        val out: MutableMap<String, JsonElement>
        if (isAppearance) {
            // author 不进过滤集：有值则覆写，无值则沿用源节点。
            val knownKeys = setOf("formatVersion", "id", "name", "appearance", "skin", "candidateBar")
            out = doc.sourceTree.filterKeys { it !in knownKeys }.toMutableMap()
            out["formatVersion"] = JsonPrimitive(sourceFormatVersion(doc.sourceTree))
            out["id"] = JsonPrimitive(doc.id)
            out["name"] = JsonPrimitive(doc.name)
            doc.author?.let { out["author"] = JsonPrimitive(it) }
            out["appearance"] = JsonPrimitive(doc.appearance ?: "system")
            out["skin"] = skinTree
            doc.candidateBar?.let { out["candidateBar"] = it }
        } else {
            val knownKeys = setOf("formatVersion", "id", "name", "variants", "typography", "keycap", "spacing",
                "explicitBackgroundVariants")
            out = doc.sourceTree.filterKeys { it !in knownKeys }.toMutableMap()
            out["formatVersion"] = JsonPrimitive(sourceFormatVersion(doc.sourceTree))
            out["id"] = JsonPrimitive(doc.id)
            out["name"] = JsonPrimitive(doc.name)
            doc.author?.let { out["author"] = JsonPrimitive(it) }
            for ((k, v) in skinTree) {
                if (k !in setOf("formatVersion", "id", "name", "author")) out[k] = v
            }
        }
        return prettyJson.encodeToString(JsonElement.serializer(), JsonObject(out))
    }

    private fun sourceFormatVersion(tree: JsonObject): Int =
        tree["formatVersion"]?.asSafePrimitive()?.intOrNull?.takeIf { it in 1..2 } ?: 1

    /**
     * SkinStyle → skin 节点：只覆写样式建模的字段（颜色/背景/
     * 字号/字重/圆角/间距），其余源节点（如 keyStyles）原样保留；
     * 无源树时按解码默认值写。深浅图片、纯色和渐变均从模型导出。
     */
    private fun buildSkinTree(style: SkinStyle, sourceSkin: JsonObject?, id: String, name: String): JsonObject {
        val source = sourceSkin ?: JsonObject(emptyMap())
        val out = source.toMutableMap()
        out["formatVersion"] = JsonPrimitive(
            source["formatVersion"]?.asSafePrimitive()?.intOrNull?.takeIf { it in 1..2 } ?: 1,
        )
        out["id"] = JsonPrimitive(id)
        out["name"] = JsonPrimitive(name)
        // Hime-only metadata: a missing dark background means no background for
        // independent source variants, rather than inheriting the light image/ramp.
        if (style.explicitBackgroundVariants) out["explicitBackgroundVariants"] = JsonPrimitive(true)
        else out.remove("explicitBackgroundVariants")
        val sourceVariants = source["variants"]?.asSafeObject() ?: JsonObject(emptyMap())
        fun variantTree(
            colors: Map<String, String>,
            backgroundImage: String?,
            backgroundColor: String?,
            gradient: SkinBackgroundGradient?,
            imageAlign: String?,
            sourceVariant: JsonObject?,
        ): JsonObject {
            val variant = mutableMapOf<String, JsonElement>()
            if (colors.isNotEmpty()) {
                variant["colors"] = JsonObject(colors.mapValues { (_, v) -> JsonPrimitive(v) as JsonElement })
            }
            if (backgroundImage != null) {
                variant["background"] = JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("image") as JsonElement,
                        "image" to JsonPrimitive(backgroundImage),
                        "align" to JsonPrimitive(imageAlign ?: "center"),
                    ),
                )
            } else if (gradient != null) {
                variant["background"] = JsonObject(mapOf(
                    "type" to JsonPrimitive("gradient"),
                    "colors" to JsonArray(gradient.colors.map(::JsonPrimitive)),
                    "direction" to JsonPrimitive(gradient.direction),
                ))
            } else if (backgroundColor != null) {
                variant["background"] = JsonObject(
                    mapOf(
                        "type" to JsonPrimitive("solid") as JsonElement,
                        "color" to JsonPrimitive(backgroundColor),
                    ),
                )
            } else {
                sourceVariant?.get("background")?.let { variant["background"] = it }
            }
            return JsonObject(variant)
        }
        val variants = mutableMapOf<String, JsonElement>()
        val lightSource = sourceVariants["light"]?.asSafeObject()
        if (style.colors.isNotEmpty() || style.backgroundImage != null || style.backgroundColor != null || style.backgroundGradient != null) {
            variants["light"] = variantTree(style.colors, style.backgroundImage, style.backgroundColor,
                style.backgroundGradient, style.backgroundImageAlign, lightSource)
        } else if (lightSource != null) {
            variants["light"] = lightSource
        }
        val darkSource = sourceVariants["dark"]?.asSafeObject()
        if (style.darkColors.isNotEmpty() || style.darkBackgroundImage != null || style.darkBackgroundColor != null || style.darkBackgroundGradient != null) {
            variants["dark"] = variantTree(style.darkColors, style.darkBackgroundImage, style.darkBackgroundColor,
                style.darkBackgroundGradient, style.darkBackgroundImageAlign, darkSource)
        } else if (darkSource != null) {
            variants["dark"] = darkSource
        }
        if (variants.isNotEmpty()) out["variants"] = JsonObject(variants)
        val typography = (source["typography"]?.asSafeObject()?.toMutableMap() ?: mutableMapOf())
        style.typography.keySize?.let { typography["keySize"] = num(it, fieldNode(source, "typography", "keySize")) }
        style.typography.secondarySize?.let {
            typography["secondarySize"] = num(it, fieldNode(source, "typography", "secondarySize"))
        }
        style.typography.candidateSize?.let {
            typography["candidateSize"] = num(it, fieldNode(source, "typography", "candidateSize"))
        }
        style.typography.family?.let { typography["family"] = JsonPrimitive(it) }
        style.typography.weight?.let { typography["weight"] = JsonPrimitive(it) }
        if (typography.isNotEmpty()) out["typography"] = JsonObject(typography)
        val keycap = (source["keycap"]?.asSafeObject()?.toMutableMap() ?: mutableMapOf())
        style.keycap.cornerRadius?.let { keycap["cornerRadius"] = num(it, fieldNode(source, "keycap", "cornerRadius")) }
        style.keycap.borderWidth?.let { keycap["borderWidth"] = num(it, fieldNode(source, "keycap", "borderWidth")) }
        style.keycap.shadow?.let { keycap["shadow"] = JsonPrimitive(it) }
        if (keycap.isNotEmpty()) out["keycap"] = JsonObject(keycap)
        val spacing = (source["spacing"]?.asSafeObject()?.toMutableMap() ?: mutableMapOf())
        style.spacing.visualInsetX?.let { spacing["visualInsetX"] = num(it, fieldNode(source, "spacing", "visualInsetX")) }
        style.spacing.visualInsetY?.let { spacing["visualInsetY"] = num(it, fieldNode(source, "spacing", "visualInsetY")) }
        if (spacing.isNotEmpty()) out["spacing"] = JsonObject(spacing)
        if (style.keyStyles.isNotEmpty() && "keyStyles" !in source) {
            // M-I7：keyStyles 是 Hime 自有扩展字段，保留进 wire 皮肤文档
            //（源树已有时沿用源节点；无源节点时按模型编码；解码侧见
            // AppearanceJsonReader.decodeSkin）。encodeToJsonElement 须
            // 显式 serializer（无 reified 重载）。
            out["keyStyles"] = prettyJson.encodeToJsonElement(
                MapSerializer(String.serializer(), SkinStyle.KeyFaceStyle.serializer()),
                style.keyStyles,
            )
        }
        return JsonObject(out)
    }
}
