// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobeen.hime.R
import com.jobeen.hime.skin.layout.LayoutEditorDraft
import com.jobeen.hime.skin.layout.LayoutEditorValidator
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * 布局 YAML 编解码（纯函数，JVM 可单测）。
 *
 * 形状：标准主题文件的 `preset_keyboards`（与 [LayoutModelJson] 的
 * Hime JSON 并列的第二种持久化形状），供“导出布局给他人／别的
 * 主题加载器读”与“从主题文件导回布局”用。本文件即 F10 计划里
 * “YAML 写出”的布局侧实现：F10 的主题侧 YAML 读出落地后，
 * 两侧共享同一手写 YAML 节点口径；合入时以 F10 落地接口为准适配，
 * 本文件的 `hime` 元数据块形状不变。
 *
 * 导出（[encode]）：
 * - 每个布局一个 `preset_keyboards.<id>` 条目（`width: 10` 百分制，
 *   `height: 60` 行高，`keys[]` 含 `label`／`width`／`height` 与
 *   `click`／`long_click`／`swipe_up`／`swipe_down`／`swipe_left`／
 *   `swipe_right`）；另有 `default` 别名指向首个布局。
 * - 动作分两层写：`click` 等字段写主题加载器可读的 token／预置键
 *   id（`preset_keys` 里补齐定义，见 [tokenPresetEntry]）；每键
 *   的 `hime` 节点另写行号、stableId 与 [LayoutActionJson] 编码
 *   的精确动作——本应用导回时以 `hime` 节点为准，精确往返；
 *   没有 `hime` 节点的外来主题文件按 token／预置键尽力解析，
 *   解析不出的动作记 issue 并回落为输入标签文字。
 * - 宽度写百分比（占比 × 100，保留 2 位小数）。
 *
 * 导入（[decode]）：手写 YAML 子集解析器（块映射／块序列／引号与
 * 纯量／`|`／`>` 块标量／`#` 注释；不支持流式 `{}`／`[]` 之外的
 * 写法、不支持 Tab 缩进、不支持多文档／标签／合并键——遇到一律
 * 报诚实错误，不静默跳过）。缩进须为偶数空格（FMT-m33 口径说明：
 * 1 空格缩进的合法 YAML 在此子集里拒收，见 layout_issue_yaml_odd_indent）。
 * 有界：全文 1MB、单布局 ≤4096 键、行号 1–128、嵌套 ≤32 层。
 *
 * 动作 token 口径（导出与导入共用一张表）：
 * - 单字符 token 即输入该字符；`space`／`BackSpace`／`Return`／
 *   `Tab`／`Escape`／`Left`／`Right`／`Delete`／`Shift_L`／
 *   `Mode_switch`／`Eisu_toggle` 为白名单命令的键名；
 * - 多字符文本、带值命令、选项、片段等走 `preset_keys` 预置键。
 */
object LayoutYamlCodec {

    const val FORMAT = "hime-layout-yaml"
    const val FORMAT_VERSION = 1
    const val MAX_TEXT_BYTES = 1024L * 1024L
    const val MAX_KEYS_PER_LAYOUT = 4096
    const val MAX_ROWS = 128
    const val MAX_LAYOUTS = 32
    const val MAX_PRESET_KEYS = 1024
    const val MAX_ISSUES = 100

    /** Hime 布局 id 口径，与 [CustomLayoutStore] 的白名单同值。 */
    private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,64}")

    /**
     * 读入诊断（G3-P2-2）：与 [LayoutModelJson.LayoutDecodeIssue] 同款——
     * 解码是纯函数，文案只存模板 id＋参数，由展示方按当前语言解析。
     * 未抽资源的旧站位仍用 [message] 直存；带 [template] 时以模板为准。
     */
    data class YamlIssue(
        val line: Int?,
        val message: String,
        @StringRes val template: Int? = null,
        val args: List<Any> = emptyList(),
    ) {
        fun text(resources: Resources): String =
            template?.let { resources.getString(it, *args.toTypedArray()) } ?: message
    }
    data class DecodedYaml(val layouts: Map<String, LayoutModel>, val issues: List<YamlIssue>)
    /**
     * 解码／导出失败（第七遍 G3-P2-3）：只存 strings.xml 模板 id＋参数，
     * 由展示方按当前语言解析；[message] 仅供日志（模板 id＋参数），
     * 不直接展示。
     */
    /**
     * FMT-m6：全键盘非法时抛出的异常不再丢弃已积累的 issues——[issues]
     * 随异常带给调用方展示；无积累时为空表。旧的双参调用保持行为不变。
     */
    class YamlException(
        @StringRes val template: Int,
        val args: List<Any> = emptyList(),
        val issues: List<YamlIssue> = emptyList(),
    ) : IllegalArgumentException("YamlException(template=$template, args=$args)") {
        fun format(resources: Resources): String =
            resources.getString(template, *args.toTypedArray())
    }

    // ------------------------------------------------------------------
    // 导出
    // ------------------------------------------------------------------

    fun encode(layouts: Map<String, LayoutModel>): String {
        if (layouts.isEmpty()) throw YamlException(R.string.layout_issue_yaml_no_layout_selected)
        layouts.values.forEach { model ->
            val issues = LayoutEditorValidator.validate(model)
            if (issues.isNotEmpty()) {
                throw YamlException(
                    R.string.layout_issue_export_blocked,
                    listOf(model.name, issues.size),
                )
            }
        }
        val presets = linkedMapOf<String, JsonElement>()
        var presetCounter = 0
        fun presetId(kind: String): String = "hime_${kind}_${presetCounter++}"
        // click 等字段引用的 token：能直写的单字符／键名直接写，
        // 其余动作先在 preset_keys 里登记，click 写预置键 id。
        fun actionToken(action: SkinAction): String {
            when (action) {
                is SkinAction.Text -> if (action.value.length == 1) return action.value
                is SkinAction.Command -> keyNameFor(action)?.let { return it }
                else -> Unit
            }
            val id = presetId(
                when (action) {
                    is SkinAction.Text -> "text"
                    is SkinAction.Command -> "cmd"
                    is SkinAction.RimeOption -> "option"
                    is SkinAction.Snippet -> "snippet"
                    is SkinAction.KeyboardType -> "type"
                    else -> "action"
                },
            )
            presets[id] = tokenPresetEntry(action) ?: JsonObject(
                mapOf("command" to JsonPrimitive("none")),
            )
            return id
        }
        val keyboardNodes = linkedMapOf<String, JsonElement>()
        keyboardNodes["default"] = obj("import_preset" to layouts.keys.first())
        layouts.forEach { (id, model) ->
            val keys = mutableListOf<JsonElement>()
            model.rows.forEachIndexed { rowIdx, row ->
                row.forEach { key ->
                    val data = linkedMapOf<String, JsonElement>(
                        "label" to JsonPrimitive(key.label),
                        // FMT-m10：宽度写全精度（与 JSON 侧 JsonPrimitive(widthWeight)
                        // 同口径）。旧口径截断到 2 位小数（0.333333→33.33），
                        // 一次性精度损失；全精度往返后 widthOf 再 /100 还原。
                        "width" to JsonPrimitive(key.widthWeight * 100.0),
                        "height" to JsonPrimitive(60),
                    )
                    key.tap?.let { data["click"] = JsonPrimitive(actionToken(it)) }
                    key.longPress?.firstOrNull()?.let { data["long_click"] = JsonPrimitive(actionToken(it)) }
                    key.swipeUp?.let { data["swipe_up"] = JsonPrimitive(actionToken(it)) }
                    key.swipeDown?.let { data["swipe_down"] = JsonPrimitive(actionToken(it)) }
                    key.swipeLeft?.let { data["swipe_left"] = JsonPrimitive(actionToken(it)) }
                    key.swipeRight?.let { data["swipe_right"] = JsonPrimitive(actionToken(it)) }
                    val meta = linkedMapOf<String, JsonElement>(
                        "row" to JsonPrimitive(rowIdx + 1),
                        "stable_id" to JsonPrimitive(key.stableId),
                    )
                    fun putMetaAction(field: String, action: SkinAction?) {
                        action?.let { LayoutActionJson.encode(it)?.let { encoded -> meta[field] = encoded } }
                    }
                    putMetaAction("tap", key.tap)
                    putMetaAction("swipe_up", key.swipeUp)
                    putMetaAction("swipe_down", key.swipeDown)
                    putMetaAction("swipe_left", key.swipeLeft)
                    putMetaAction("swipe_right", key.swipeRight)
                    key.longPress?.let { list ->
                        meta["long_press"] = JsonArray(list.mapNotNull { LayoutActionJson.encode(it) })
                    }
                    putMetaAction("preedit_tap", key.preeditTap)
                    putMetaAction("preedit_swipe_up", key.preeditSwipeUp)
                    putMetaAction("preedit_swipe_down", key.preeditSwipeDown)
                    putMetaAction("preedit_swipe_left", key.preeditSwipeLeft)
                    putMetaAction("preedit_swipe_right", key.preeditSwipeRight)
                    putMetaAction("uppercased_tap", key.uppercasedTap)
                    putMetaAction("repeat", key.repeat)
                    data["hime"] = JsonObject(meta)
                    keys += JsonObject(data)
                }
            }
            val kbMeta = linkedMapOf<String, JsonElement>(
                "layout_id" to JsonPrimitive(id),
            )
            model.heightPercent?.let { kbMeta["height_percent"] = JsonPrimitive(it) }
            model.heightPercentLandscape?.let { kbMeta["height_percent_landscape"] = JsonPrimitive(it) }
            model.heightPercentTablet?.let { kbMeta["height_percent_tablet"] = JsonPrimitive(it) }
            model.heightPercentTabletLandscape?.let { kbMeta["height_percent_tablet_landscape"] = JsonPrimitive(it) }
            keyboardNodes[id] = obj(
                "name" to model.name,
                "width" to 10,
                "height" to 60,
                "columns" to -1,
                "keyboard_height" to 240,
                "keyboard_height_land" to 180,
                "vertical_gap" to 4,
                "horizontal_gap" to 4,
                "ascii_mode" to 0,
                "reset_ascii_mode" to false,
                "lock" to false,
                "landscape_split_percent" to 0,
                "label_transform" to "none",
                "hime" to JsonObject(kbMeta),
                "keys" to JsonArray(keys),
            )
        }
        val root = obj(
            "name" to if (layouts.size == 1) layouts.values.first().name else "自定义布局合集",
            "config_version" to "1.0",
            "hime" to obj("format" to FORMAT, "version" to FORMAT_VERSION),
            "style" to obj(
                "color_scheme" to "default",
                "keyboard_height" to 240,
                "keyboard_height_land" to 180,
                "key_width" to 10,
                "key_height" to 60,
            ),
            "preset_keys" to JsonObject(presets),
            "preset_keyboards" to JsonObject(keyboardNodes),
        )
        val out = StringBuilder()
        out.append("# Hime 自定义布局：可手动修改的 .yaml\n")
        out.append("# preset_keyboards 下只包含本次导出的布局；default 仅为首个布局的别名。\n")
        out.append("# 修改 label/click/long_click/swipe_up 等绑定，width 为百分比，height 为行高(dp)。\n")
        out.append("# hime.row 从 1 开始，用于保留行分组；hime.stable_id 是按键的稳定身份，重排不改 id。\n")
        out.append("# hime.tap 等节点是本应用导回时的精确动作；普通主题加载器只读取标准字段。\n")
        out.append("# preset_keys 里 {\"command\": \"none\"} 的条目是 Hime 内部占位：\n")
        out.append("# Combine / SendKeys / SendKeyEvent / Delay 四类动作在主题层无对应字段，\n")
        out.append("# 精确动作只写在 hime 节点里；本应用导回时 none 读作无操作（WhitelistAction.NONE），\n")
        out.append("# 外部加载器可忽略此类条目。\n")
        out.writeYaml(root, 0)
        val bytes = out.toString().toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_TEXT_BYTES) throw YamlException(R.string.layout_issue_yaml_export_too_large)
        return out.toString()
    }

    /** 白名单命令 → 直写键名（无预置键开销）；不能直写的返回 null。 */
    private fun keyNameFor(action: SkinAction.Command): String? = when (action.action) {
        WhitelistAction.DELETE -> "BackSpace"
        WhitelistAction.DELETE_FORWARD -> "Delete"
        WhitelistAction.SPACE -> "space"
        WhitelistAction.ENTER, WhitelistAction.LITERAL_NEWLINE -> "Return"
        WhitelistAction.TAB -> "Tab"
        WhitelistAction.ESCAPE -> "Escape"
        WhitelistAction.CURSOR_LEFT -> "Left"
        WhitelistAction.CURSOR_RIGHT -> "Right"
        WhitelistAction.CAPS, WhitelistAction.MOMENTARY_SHIFT -> "Shift_L"
        WhitelistAction.TOGGLE_ASCII_MODE -> "Mode_switch"
        WhitelistAction.SWITCH_SYSTEM_IME -> "Eisu_toggle"
        else -> null
    }

    /**
     * 动作 → preset_keys 条目（主题加载器可读的最佳近似；精确动作在 hime 节点里）。
     * FMT-m9：无对应字段的动作（Combine / SendKeys / SendKeyEvent / Delay）
     * 返回 null，调用方写 `{"command": "none"}` 占位——"none" 是本仓标准惰性
     * 命令名（WhitelistAction.NONE.formatName），导回时 resolvePresetKey 经
     * fromFormatName 读作无操作；导出文件头注亦有说明，外部加载器可忽略此类条目。
     */
    private fun tokenPresetEntry(action: SkinAction): JsonElement? = when (action) {
        is SkinAction.Text -> obj("commit" to action.value)
        is SkinAction.Command -> when (action.action) {
            WhitelistAction.COMMIT_DIRECT -> action.value?.let { obj("commit" to it) }
            WhitelistAction.SYMBOL -> action.value?.let { obj("commit" to it) }
            WhitelistAction.SWITCH_LAYOUT -> action.value?.let {
                obj("send" to "Eisu_toggle", "select" to it)
            }
            WhitelistAction.SWITCH_SCHEMA -> action.value?.let {
                obj("command" to "switch_schema", "text" to it)
            }
            WhitelistAction.OPEN_URL -> action.value?.let {
                obj("command" to "open_url", "text" to it)
            }
            else -> obj("command" to action.action.formatName)
        }
        is SkinAction.RimeOption -> obj("option" to action.name)
        is SkinAction.Snippet -> obj("commit" to action.template)
        is SkinAction.KeyboardType -> obj("command" to "keyboard_type", "text" to action.type)
        else -> null // Combine / SendKeys / SendKeyEvent / Delay：主题层无对应字段，只写 hime 节点
    }

    // ------------------------------------------------------------------
    // 导入
    // ------------------------------------------------------------------

    fun decode(text: String): DecodedYaml {
        if (text.toByteArray(Charsets.UTF_8).size > MAX_TEXT_BYTES) {
            throw YamlException(R.string.layout_issue_yaml_too_large)
        }
        val root = YamlSubsetParser.parse(text)
        val rootMap = root as? JsonObject ?: throw YamlException(R.string.layout_issue_yaml_root_not_map)
        val keyboardsNode = rootMap["preset_keyboards"] as? JsonObject
            ?: throw YamlException(R.string.layout_issue_yaml_missing_keyboards)
        val presetKeys = (rootMap["preset_keys"] as? JsonObject)?.entries
            ?.take(MAX_PRESET_KEYS)?.associate { (id, node) ->
                id to resolvePresetKey(node)
            } ?: emptyMap()
        val issues = CappedIssues()
        val layouts = linkedMapOf<String, LayoutModel>()
        for ((id, raw) in keyboardsNode.entries.take(MAX_LAYOUTS + 1)) {
            if (id == "default") continue
            if (!ID_PATTERN.matches(id)) {
                issues += YamlIssue(null, "", R.string.layout_issue_yaml_bad_id, listOf(id))
                continue
            }
            val node = raw as? JsonObject
            if (node == null) {
                issues += YamlIssue(null, "", R.string.layout_issue_yaml_not_map, listOf(id))
                continue
            }
            decodeKeyboard(id, node, presetKeys, issues)?.let { layouts[id] = it }
        }
        if (layouts.isEmpty()) throw YamlException(R.string.layout_issue_yaml_no_layouts, issues = issues)
        return DecodedYaml(layouts, issues)
    }

    private fun decodeKeyboard(
        id: String,
        node: JsonObject,
        presetKeys: Map<String, SkinAction?>,
        issues: MutableList<YamlIssue>,
    ): LayoutModel? {
        val name = node["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
        val himeMeta = node["hime"] as? JsonObject
        /**
         * FMT-m7：总高分档字段（D 项）：hime.height_percent_*，域 20–200，
         * 越界记 issue 后忽略——与 LayoutModelJson 同口径。旧口径“静默忽略”
         *（注释还称“与 height_percent 同口径”，实际并不相同）已作废；
         * LayoutPackReader 的越界记 note 是其自有诊断通道，同样不静默。
         */
        fun heightTier(field: String, template: Int, max: Double): Double? =
            himeMeta?.get(field)?.jsonPrimitive?.doubleOrNull?.let { h ->
                if (h in 20.0..200.0) KeyboardHeightTiers.healTier(h, max) else {
                    issues += YamlIssue(null, "", template, listOf(h))
                    null
                }
            }
        val heightPercent = heightTier(
            "height_percent", R.string.layout_issue_height_percent,
            KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentLandscape = heightTier(
            "height_percent_landscape", R.string.layout_issue_height_percent_landscape,
            KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        val heightPercentTablet = heightTier(
            "height_percent_tablet", R.string.layout_issue_height_percent_tablet,
            KeyboardHeightTiers.MAX_PORTRAIT,
        )
        val heightPercentTabletLandscape = heightTier(
            "height_percent_tablet_landscape",
            R.string.layout_issue_height_percent_tablet_landscape,
            KeyboardHeightTiers.MAX_LANDSCAPE,
        )
        // CI round 4：此处须用 as? JsonArray——`?.jsonArray` 在 keys
        // 为非数组标量（如 `keys: not-a-map`）时抛 IllegalArgumentException，
        // 绕过本函数的 YamlException 口径；as? 则走下面的缺 keys issue。
        val items = node["keys"] as? JsonArray
        if (items == null) {
            issues += YamlIssue(null, "", R.string.layout_issue_yaml_missing_keys, listOf(id))
            return null
        }
        if (items.size > MAX_KEYS_PER_LAYOUT) {
            issues += YamlIssue(null, "", R.string.layout_issue_yaml_too_many_keys, listOf(id, MAX_KEYS_PER_LAYOUT))
            return null
        }
        // 行分组：有 hime.row 的按键按行号分组；全无行号时整表为单行。
        data class RawKey(val row: Int, val key: LayoutKeyModel, val width: Double)
        val rawKeys = mutableListOf<RawKey>()
        var maxRow = 0
        var anyRowMeta = false
        // M-F7：行内列号（行内出现顺序，0 起）——缺 stableId 时按行列派生。
        val colByRow = mutableMapOf<Int, Int>()
        for (item in items) {
            val keyObj = item as? JsonObject
            if (keyObj == null) {
                issues += YamlIssue(null, "", R.string.layout_issue_yaml_key_not_map, listOf(id))
                continue
            }
            val meta = keyObj["hime"] as? JsonObject
            val row = meta?.get("row")?.jsonPrimitive?.intOrNull?.takeIf { it in 1..MAX_ROWS }
            if (row != null) {
                anyRowMeta = true
                maxRow = maxOf(maxRow, row)
            }
            val rowNo = row ?: 1
            val col = colByRow.getOrDefault(rowNo, 0)
            colByRow[rowNo] = col + 1
            rawKeys += RawKey(rowNo, decodeKey(id, keyObj, meta, presetKeys, issues, rowNo, col), widthOf(keyObj, issues, id))
        }
        if (rawKeys.isEmpty()) {
            issues += YamlIssue(null, "", R.string.layout_issue_yaml_no_keys, listOf(id))
            return null
        }
        if (!anyRowMeta) {
            issues += YamlIssue(null, "", R.string.layout_issue_yaml_no_rows, listOf(id))
            maxRow = 1
        }
        val grouped = (1..maxRow).map { rowNo ->
            val inRow = rawKeys.filter { it.row == rowNo }
            if (inRow.isEmpty()) return@map emptyList<LayoutKeyModel>()
            // 宽度口径（与 LayoutModelJson 同值）：widthOf 已把百分比换成
            // 占比；行和 > 1.0（外来主题行宽超 100% 或非法宽度占 1 份）
            // 才按行归一，行和 ≤ 1.0 原样保留，不静默改宽。
            // 非法宽度在 widthOf 里记 issue 并置哨兵 -1.0，此处先按 1 份计。
            val units = inRow.map { if (it.width < 0) 1.0 else it.width }
            val sum = units.sum()
            val normalize = sum > LayoutEditorValidator.MAX_ROW_SUM + LayoutEditorValidator.EPSILON
            inRow.mapIndexed { idx, raw ->
                raw.key.copy(
                    widthWeight = if (normalize) (units[idx] / sum).coerceIn(0.01, 1.0) else units[idx],
                )
            }
        }.filter { it.isNotEmpty() }
        return LayoutModel(
            layoutId = id,
            name = name,
            rows = grouped,
            heightPercent = heightPercent,
            heightPercentLandscape = heightPercentLandscape,
            heightPercentTablet = heightPercentTablet,
            heightPercentTabletLandscape = heightPercentTabletLandscape,
        )
    }

    private fun widthOf(keyObj: JsonObject, issues: MutableList<YamlIssue>, layoutId: String): Double {
        val w = keyObj["width"]?.jsonPrimitive?.doubleOrNull
        if (w == null || w <= 0.0 || w > 100.0) {
            issues += YamlIssue(null, "", R.string.layout_issue_yaml_bad_width, listOf(layoutId))
            return -1.0
        }
        return w / 100.0
    }

    private fun decodeKey(
        layoutId: String,
        keyObj: JsonObject,
        meta: JsonObject?,
        presetKeys: Map<String, SkinAction?>,
        issues: MutableList<YamlIssue>,
        rowNo: Int,
        colIdx: Int,
    ): LayoutKeyModel {
        val label = keyObj["label"]?.jsonPrimitive?.contentOrNull ?: ""
        // M-F7：与 JSON 侧同口径——缺 stableId 按行列确定性派生
        //（r{行}c{列}，行列均 0 起；文件行号 1 起故行号减 1），并记 issue
        //（此前现场生成随机 id 且不记 issue）。
        val stableId = meta?.get("stable_id")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: "r${rowNo - 1}c$colIdx".also {
                issues += YamlIssue(
                    null, "",
                    R.string.layout_issue_missing_stable_id, listOf(rowNo),
                )
            }
        fun metaAction(field: String): SkinAction? {
            val node = meta?.get(field) ?: return null
            return LayoutActionJson.decode(node) ?: run {
                issues += YamlIssue(
                    null,
                    "",
                    R.string.layout_issue_yaml_hime_field,
                    listOf(layoutId, label, field),
                )
                null
            }
        }
        fun tokenAction(field: String): SkinAction? {
            val token = keyObj[field]?.jsonPrimitive?.contentOrNull ?: return null
            return resolveToken(token, presetKeys) ?: run {
                issues += YamlIssue(
                    null,
                    "",
                    R.string.layout_issue_yaml_token,
                    listOf(layoutId, label, field, token),
                )
                null
            }
        }
        fun longPress(): List<SkinAction>? {
            val metaList = (meta?.get("long_press") as? JsonArray)?.take(16)?.mapNotNull {
                LayoutActionJson.decode(it)
            }?.ifEmpty { null }
            if (metaList != null) return metaList
            val token = keyObj["long_click"]?.jsonPrimitive?.contentOrNull ?: return null
            return resolveToken(token, presetKeys)?.let { listOf(it) }
        }
        val tap = metaAction("tap") ?: tokenAction("click") ?: SkinAction.Text(label)
        return LayoutKeyModel(
            stableId = stableId,
            label = label,
            widthWeight = 0.1, // 占位：调用方按行归一后填回
            rowSpan = 1,
            alignSpanEnd = false,
            tap = tap,
            swipeUp = metaAction("swipe_up") ?: tokenAction("swipe_up"),
            swipeDown = metaAction("swipe_down") ?: tokenAction("swipe_down"),
            longPress = longPress(),
            swipeLeft = metaAction("swipe_left") ?: tokenAction("swipe_left"),
            swipeRight = metaAction("swipe_right") ?: tokenAction("swipe_right"),
            preeditTap = metaAction("preedit_tap"),
            preeditSwipeUp = metaAction("preedit_swipe_up"),
            preeditSwipeDown = metaAction("preedit_swipe_down"),
            preeditSwipeLeft = metaAction("preedit_swipe_left"),
            preeditSwipeRight = metaAction("preedit_swipe_right"),
            uppercasedTap = metaAction("uppercased_tap"),
            repeat = metaAction("repeat"),
        )
    }

    /** preset_keys 条目 → 动作；解不出的条目记为 null（引用时再报 issue）。 */
    private fun resolvePresetKey(node: JsonElement): SkinAction? {
        val obj = node as? JsonObject ?: return null
        obj["select"]?.jsonPrimitive?.contentOrNull?.let { select ->
            return SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, select)
        }
        obj["option"]?.jsonPrimitive?.contentOrNull?.let { return SkinAction.RimeOption(it) }
        obj["toggle"]?.jsonPrimitive?.contentOrNull?.let { return SkinAction.RimeOption(it) }
        obj["commit"]?.jsonPrimitive?.contentOrNull?.let { return SkinAction.Text(it) }
        obj["text"]?.jsonPrimitive?.contentOrNull?.let { return SkinAction.Text(it) }
        val send = obj["send"]?.jsonPrimitive?.contentOrNull
        if (send != null) return tokenToAction(send)
        obj["command"]?.jsonPrimitive?.contentOrNull?.let { name ->
            val action = WhitelistAction.fromFormatName(name) ?: return null
            val value = obj["text"]?.jsonPrimitive?.contentOrNull
            if (action.valueRule == WhitelistAction.ValueRule.REQUIRED && value.isNullOrEmpty()) return null
            return SkinAction.Command(action, value)
        }
        return null
    }

    /** click 等字段的 token → 动作：先查 preset_keys，再查键名表，最后单字符。 */
    private fun resolveToken(token: String, presetKeys: Map<String, SkinAction?>): SkinAction? {
        if (token in presetKeys) return presetKeys.getValue(token)
        tokenToAction(token)?.let { return it }
        if (token.length == 1) return SkinAction.Text(token)
        return null
    }

    /**
     * FMT-m34：本表只用于 YAML 布局格式（action token → 动作），
     * 不保证跨格式同 token 同义（另四张表见 ThemeModelBuilder.mapClickAction、
     * BdsSkinParser.mapAction、AppearanceJsonReader.mapAction、
     * LayoutPackReader.mapKeyName 各表头注）。
     */
    private fun tokenToAction(token: String): SkinAction? = when (token) {
        "space", " " -> SkinAction.Command(WhitelistAction.SPACE)
        "BackSpace" -> SkinAction.Command(WhitelistAction.DELETE)
        "Delete" -> SkinAction.Command(WhitelistAction.DELETE_FORWARD)
        "Return" -> SkinAction.Command(WhitelistAction.ENTER)
        "Tab" -> SkinAction.Command(WhitelistAction.TAB)
        "Escape" -> SkinAction.Command(WhitelistAction.ESCAPE)
        "Left" -> SkinAction.Command(WhitelistAction.CURSOR_LEFT)
        "Right" -> SkinAction.Command(WhitelistAction.CURSOR_RIGHT)
        "Shift_L", "Shift_R" -> SkinAction.Command(WhitelistAction.MOMENTARY_SHIFT)
        "Caps_Lock" -> SkinAction.Command(WhitelistAction.CAPS)
        "Mode_switch" -> SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)
        "Eisu_toggle" -> SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)
        else -> null
    }

    // ------------------------------------------------------------------
    // YAML 写出（JsonElement 树 → 文本；标量用 JSON 引号，合法 YAML）
    // ------------------------------------------------------------------

    private fun obj(vararg pairs: Pair<String, Any>): JsonObject =
        JsonObject(
            pairs.associate { (k, v) ->
                k to when (v) {
                    is String -> JsonPrimitive(v)
                    is Int -> JsonPrimitive(v)
                    is Double -> JsonPrimitive(v)
                    is Boolean -> JsonPrimitive(v)
                    is JsonElement -> v
                    else -> JsonPrimitive(v.toString())
                }
            },
        )

    private fun StringBuilder.writeYaml(value: JsonElement, indent: Int) {
        val pad = " ".repeat(indent)
        fun isScalar(v: JsonElement) = v is JsonPrimitive ||
            (v is JsonArray && v.isEmpty()) || (v is JsonObject && v.isEmpty())
        when (value) {
            is JsonObject -> value.forEach { (key, child) ->
                append(pad).append(
                    if (key.matches(Regex("[A-Za-z_][A-Za-z0-9_.-]*"))) key
                    else JsonPrimitive(key).toString(),
                ).append(':')
                if (isScalar(child)) append(' ').append(child.toString()).append('\n')
                else {
                    append('\n')
                    writeYaml(child, indent + 2)
                }
            }
            is JsonArray -> value.forEach { child ->
                append(pad).append('-')
                if (isScalar(child)) append(' ').append(child.toString()).append('\n')
                else {
                    append('\n')
                    writeYaml(child, indent + 2)
                }
            }
            else -> append(pad).append(value.toString()).append('\n')
        }
    }

    // ------------------------------------------------------------------
    // YAML 子集解析器（文本 → JsonElement 树）
    // ------------------------------------------------------------------

    private object YamlSubsetParser {
        private const val MAX_DEPTH = 32

        private data class Line(val indent: Int, val text: String, val lineNo: Int)

        fun parse(text: String): JsonElement {
            val lines = mutableListOf<Line>()
            text.lines().forEachIndexed { index, raw ->
                if (raw.isBlank()) return@forEachIndexed
                val stripped = raw.trimStart()
                if (stripped.startsWith("#")) return@forEachIndexed
                if (raw.startsWith("\t") || raw.firstOrNull() == '\t') {
                    throw YamlException(R.string.layout_issue_yaml_tab_indent, listOf(index + 1))
                }
                val indent = raw.length - stripped.length
                if (indent % 2 != 0) throw YamlException(R.string.layout_issue_yaml_odd_indent, listOf(index + 1))
                lines += Line(indent, stripped, index + 1)
            }
            if (lines.isEmpty()) throw YamlException(R.string.layout_issue_yaml_empty_file)
            val (node, next) = parseBlock(lines, 0, lines[0].indent, 0)
            if (next != lines.size) throw YamlException(R.string.layout_issue_yaml_unresolved_indent, listOf(lines[next].lineNo))
            return node
        }

        private fun parseBlock(lines: List<Line>, pos: Int, indent: Int, depth: Int): Pair<JsonElement, Int> {
            if (depth > MAX_DEPTH) throw YamlException(R.string.layout_issue_yaml_too_deep, listOf(MAX_DEPTH))
            if (pos >= lines.size) return JsonNull to pos
            val first = lines[pos]
            if (first.indent < indent) return JsonNull to pos
            if (first.indent > indent) throw YamlException(R.string.layout_issue_yaml_unresolved_indent, listOf(first.lineNo))
            return if (first.text == "-" || first.text.startsWith("- ")) {
                parseSequence(lines, pos, indent, depth)
            } else {
                parseMap(lines, pos, indent, depth)
            }
        }

        private fun parseSequence(lines: List<Line>, pos: Int, indent: Int, depth: Int): Pair<JsonElement, Int> {
            val items = mutableListOf<JsonElement>()
            var i = pos
            while (i < lines.size) {
                val line = lines[i]
                if (line.indent != indent || !(line.text == "-" || line.text.startsWith("- "))) break
                val rest = if (line.text == "-") "" else line.text.removePrefix("- ").trimStart()
                if (rest.isEmpty()) {
                    if (i + 1 < lines.size && lines[i + 1].indent > indent) {
                        val (child, next) = parseBlock(lines, i + 1, lines[i + 1].indent, depth + 1)
                        items += child
                        i = next
                    } else {
                        items += JsonNull
                        i++
                    }
                } else if (isMapEntry(rest)) {
                    // "- key: value" 行内映射首项：后续更深缩进的行同属该映射。
                    val synthetic = Line(indent + 2, rest, line.lineNo)
                    val sub = listOf(synthetic) + lines.subList(i + 1, lines.size)
                        .takeWhile { it.indent > indent }
                    val (child, consumed) = parseMap(sub, 0, indent + 2, depth + 1)
                    items += child
                    i += 1 + consumed - 1
                } else {
                    items += parseScalar(rest, line.lineNo)
                    i++
                }
            }
            return JsonArray(items) to i
        }

        private fun parseMap(lines: List<Line>, pos: Int, indent: Int, depth: Int): Pair<JsonElement, Int> {
            val entries = linkedMapOf<String, JsonElement>()
            var i = pos
            while (i < lines.size) {
                val line = lines[i]
                if (line.indent != indent || line.text == "-" || line.text.startsWith("- ")) break
                val (key, valueText) = splitEntry(line.text, line.lineNo)
                if (key in entries) throw YamlException(R.string.layout_issue_yaml_dup_key, listOf(line.lineNo, key))
                if (valueText == null) {
                    // 空值：后续更深缩进为嵌套块，否则为 null。
                    if (i + 1 < lines.size && lines[i + 1].indent > indent) {
                        val (child, next) = parseBlock(lines, i + 1, lines[i + 1].indent, depth + 1)
                        entries[key] = child
                        i = next
                    } else {
                        entries[key] = JsonNull
                        i++
                    }
                } else if (valueText == "|" || valueText == ">" || valueText.startsWith("|") || valueText.startsWith(">")) {
                    val literal = valueText.startsWith("|")
                    val blockLines = mutableListOf<String>()
                    var j = i + 1
                    while (j < lines.size && lines[j].indent > indent) {
                        blockLines += lines[j].text
                        j++
                    }
                    entries[key] = JsonPrimitive(
                        if (literal) blockLines.joinToString("\n")
                        else blockLines.joinToString(" ").trim(),
                    )
                    i = j
                } else {
                    entries[key] = parseScalar(valueText, line.lineNo)
                    i++
                }
            }
            return JsonObject(entries) to i
        }

        private fun isMapEntry(text: String): Boolean {
            val idx = findKeyColon(text) ?: return false
            return idx > 0
        }

        /** 找映射键后的冒号（引号内的冒号不算；无空格分隔的 `a:b` 不是映射）。 */
        private fun findKeyColon(text: String): Int? {
            var inSingle = false
            var inDouble = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (inDouble) {
                    if (c == '\\') i++
                    else if (c == '"') inDouble = false
                } else if (inSingle) {
                    if (c == '\'') inSingle = false
                } else {
                    when (c) {
                        '"' -> inDouble = true
                        '\'' -> inSingle = true
                        ':' -> if (i + 1 >= text.length || text[i + 1] == ' ') return i
                    }
                }
                i++
            }
            return null
        }

        private fun splitEntry(text: String, lineNo: Int): Pair<String, String?> {
            val idx = findKeyColon(text) ?: throw YamlException(R.string.layout_issue_yaml_unparsable, listOf(lineNo, text))
            val rawKey = text.substring(0, idx).trim()
            val key = parseScalar(rawKey, lineNo).jsonPrimitive.contentOrNull ?: rawKey
            val rest = text.substring(idx + 1).trim()
            if (rest.isEmpty()) return key to null
            return key to stripComment(rest)
        }

        /** 去行尾注释（引号内的 # 不算）。 */
        private fun stripComment(text: String): String {
            var inSingle = false
            var inDouble = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (inDouble) {
                    if (c == '\\') i++
                    else if (c == '"') inDouble = false
                } else if (inSingle) {
                    if (c == '\'') inSingle = false
                } else {
                    when (c) {
                        '"' -> inDouble = true
                        '\'' -> inSingle = true
                        '#' -> if (i > 0 && text[i - 1] == ' ') return text.substring(0, i).trimEnd()
                    }
                }
                i++
            }
            return text
        }

        private fun parseScalar(text: String, lineNo: Int): JsonElement {
            val t = text.trim()
            if (t.startsWith("{") || t.startsWith("[")) {
                if (t == "{}") return JsonObject(emptyMap())
                if (t == "[]") return JsonArray(emptyList())
                throw YamlException(R.string.layout_issue_yaml_flow, listOf(lineNo, t))
            }
            if (t.startsWith("\"")) {
                if (t.length < 2 || !t.endsWith("\"")) throw YamlException(R.string.layout_issue_yaml_unclosed_double, listOf(lineNo))
                return JsonPrimitive(unescapeDoubleQuoted(t.substring(1, t.length - 1), lineNo))
            }
            if (t.startsWith("'")) {
                if (t.length < 2 || !t.endsWith("'")) throw YamlException(R.string.layout_issue_yaml_unclosed_single, listOf(lineNo))
                return JsonPrimitive(t.substring(1, t.length - 1).replace("''", "'"))
            }
            return when (t) {
                "", "~", "null", "Null", "NULL" -> JsonNull
                "true", "True", "TRUE" -> JsonPrimitive(true)
                "false", "False", "FALSE" -> JsonPrimitive(false)
                else -> t.toLongOrNull()?.let { JsonPrimitive(it) }
                    ?: t.toDoubleOrNull()?.let { JsonPrimitive(it) }
                    ?: JsonPrimitive(t)
            }
        }

        private fun unescapeDoubleQuoted(body: String, lineNo: Int): String {
            val out = StringBuilder()
            var i = 0
            while (i < body.length) {
                val c = body[i]
                if (c != '\\') {
                    out.append(c)
                    i++
                    continue
                }
                if (i + 1 >= body.length) throw YamlException(R.string.layout_issue_yaml_escape_unclosed, listOf(lineNo))
                when (val e = body[i + 1]) {
                    'n' -> out.append('\n')
                    't' -> out.append('\t')
                    'r' -> out.append('\r')
                    '"' -> out.append('"')
                    '\\' -> out.append('\\')
                    'u' -> {
                        if (i + 5 >= body.length) throw YamlException(R.string.layout_issue_yaml_unicode_incomplete, listOf(lineNo))
                        val code = body.substring(i + 2, i + 6).toIntOrNull(16)
                            ?: throw YamlException(R.string.layout_issue_yaml_unicode_invalid, listOf(lineNo))
                        out.append(code.toChar())
                        i += 4
                    }
                    else -> throw YamlException(R.string.layout_issue_yaml_bad_escape, listOf(lineNo, e))
                }
                i += 2
            }
            return out.toString()
        }
    }

    /** issue 收集上限：超限后丢弃新 issue。 */
    private class CappedIssues(
        private val delegate: MutableList<YamlIssue> = mutableListOf(),
    ) : MutableList<YamlIssue> by delegate {
        override fun add(element: YamlIssue): Boolean =
            if (delegate.size >= MAX_ISSUES) false else delegate.add(element)

        override fun addAll(elements: Collection<YamlIssue>): Boolean {
            var changed = false
            for (e in elements) changed = add(e) || changed
            return changed
        }
    }

}
