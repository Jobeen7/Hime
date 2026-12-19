// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import androidx.annotation.StringRes
import com.jobeen.hime.R
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.data.merge.LayoutImport.ListNode
import com.jobeen.hime.data.merge.LayoutImport.MapNode
import com.jobeen.hime.data.merge.LayoutImport.Scalar
import com.jobeen.hime.data.merge.LayoutImport.YamlNode
import com.jobeen.hime.engine.event.KeyModifier
import com.jobeen.hime.engine.event.KeyModifiers
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.model.parseSkinHexColor
import java.io.File

/**
 * YAML 主题直读：手写节点树（[LayoutImport.parseTree]）→ [SkinSnapshot]。
 *
 * 抽取口径（主题顶层字段）：
 * - `name` → 皮肤名；`colors` + `fallback_colors`（别名链解析，8 步防环）+
 *   `preset_color_schemes.<active>` 的十六进制项 → [SkinStyle.colors]；
 * - `style` 的圆角/字号 → keycap/typography；
 * - `preset_keyboards.<首选>`（`default` 优先）的扁平 `keys` 流表按宽度累计分行
 *   （默认宽 10，行和 100 截行）→ [LayoutModel]；其余键盘记 issue 后跳过；
 * - `preset_keys` 供标签与 `send` 动作回落。
 * 不支持的节点（多文档、标签、合并键 `<<`）记 issue、不静默丢弃；
 * 解析失败返回 null + issue，绝不抛异常。
 * 一期不引 YAML 库：输入上限 2 MB、别名预算 1000 由 [LayoutImport.parseTree] 执行。
 */
object ThemeModelBuilder {

    data class ParsedTheme(
        val name: String,
        val colors: Map<String, String>,
        val style: SkinStyle,
        val layout: CompatLayout,
        val issues: List<SkinIssue>,
        /** Complete static pages are populated only for the multi-page converter. */
        val keyboards: Map<String, CompatLayout> = emptyMap(),
        val defaultKeyboard: String = "default",
    )

    private const val ROW_WIDTH_TARGET = 100.0
    private const val DEFAULT_KEY_WIDTH = 10.0
    private const val MAX_ALIAS_DEPTH = 8
    private const val MAX_KEYS = 1024
    private const val MAX_ROWS = 64
    private const val MAX_PRESET_KEYS = 1024

    /** 顶层字段中一期不消费的（记一条汇总 issue，不逐项刷屏）。 */
    // FMT-m35：`round_corner` 曾列在此又被过滤条件排除——extractStyle
    // 实际消费它（style.round_corner / 顶层 round_corner），不是跳过项；
    // 死条目已删。`key_colors`（逐键配色）仍只记汇总 issue 后丢弃：
    // YAML 主题格式无法携带逐键配色（源格式本身的限制，见格式组 §6.1），不另造字段。
    private val SKIPPED_TOP_KEYS = setOf(
        "liquid_keyboard", "tool_bar", "window", "preedit", "height",
        "key_colors", "config_version", "__build_info",
    )

    /**
     * FMT-m6：返回 null 时已积累的 issues 不再丢弃——调用方传 [issuesOut]
     * 即可在失败时拿到“无键盘”之前的诊断（如未解别名、不支持段），
     * 由调用方展示；成功时 issues 同样进 [issuesOut]（与
     * [ParsedTheme.issues] 一致）。旧的无参调用保持行为不变。
     */
    fun parseTheme(
        text: String,
        fallbackId: String,
        issuesOut: MutableList<SkinIssue>? = null,
    ): ParsedTheme? {
        val root = LayoutImport.parseTree(text) as? MapNode ?: return null
        return parseThemeRoot(root, fallbackId, issuesOut, multiPage = false)
    }

    /** Standard-YAML callers supply an already bounded inert tree; legacy direct reads stay unchanged. */
    internal fun parseStaticTheme(root: MapNode, fallbackId: String): ParsedTheme? =
        parseThemeRoot(root, fallbackId, null, multiPage = true)

    private fun parseThemeRoot(
        root: MapNode, fallbackId: String, issuesOut: MutableList<SkinIssue>?, multiPage: Boolean,
    ): ParsedTheme? {
        val issues = mutableListOf<SkinIssue>()
        // FMT-m6：任一 return null 前先把已积累的 issues 交给调用方。
        fun fail(): ParsedTheme? {
            issuesOut?.addAll(issues)
            return null
        }
        // 第七遍 G3-P2-3：诊断只存模板 id＋参数；去重按 code＋模板＋参数。
        fun issue(
            code: String,
            detail: String = "",
            @StringRes template: Int? = null,
            args: List<Any> = emptyList(),
        ) {
            if (issues.none { it.code == code && it.template == template && it.args == args }) {
                if (issues.size < 50) issues += skinReadIssue(code, detail, fallbackId, args = args, template = template)
            }
        }
        val fields = root.entries.toMap()
        if ("<<" in fields) issue("unsupported_merge_key", "", R.string.skin_issue_unsupported_merge_key)
        val skipped = fields.keys.filter { it in SKIPPED_TOP_KEYS && it !in setOf("round_corner") }
        if (skipped.isNotEmpty()) {
            issue(
                "unsupported_sections_skipped",
                template = R.string.skin_issue_unsupported_sections_skipped,
                args = listOf(skipped.joinToString(",")),
            )
        }

        val name = (fields["name"] as? Scalar)?.text?.takeIf { it.isNotBlank() } ?: fallbackId
        val colors = extractColors(fields, ::issue)
        val style = extractStyle(fields)
        val presetKeys = extractPresetKeys(fields["preset_keys"] as? MapNode)
        val keyboards = fields["preset_keyboards"] as? MapNode
        if (keyboards == null || keyboards.entries.isEmpty()) return fail()
        val candidates = keyboards.entries.filter { (_, value) ->
            val keys = ((value as? MapNode)?.entries?.toMap()?.get("keys") as? ListNode)?.items
            !keys.isNullOrEmpty()
        }
        val chosenName = if ((if (multiPage) candidates else keyboards.entries).any { it.first == "default" }) "default"
            else if (multiPage) candidates.firstOrNull()?.first ?: return fail()
            else keyboards.entries.first().first
        val staticEntries = if (multiPage) candidates.take(64) else keyboards.entries.filter { it.first == chosenName }
        val pageTargets = if (multiPage) staticEntries.associate { it.first to PresetKeyboardsYamlConverter.pageId(it.first) } else emptyMap()
        val layouts = linkedMapOf<String, CompatLayout>()
        for ((keyboardName, value) in staticEntries) {
            val keyboard = (value as? MapNode)?.entries?.toMap() ?: continue
            val keysNode = (keyboard["keys"] as? ListNode)?.items ?: continue
            if (keysNode.isEmpty()) continue
            if (multiPage && ("__include" in keyboard || "__patch" in keyboard)) {
                issue("unsupported_sections_skipped", args = listOf("preset_keyboards.$keyboardName.__include/__patch"),
                    template = R.string.skin_issue_unsupported_sections_skipped)
            }
            val width = (keyboard["width"] as? Scalar)?.text?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it in 0.5..100.0 } ?: DEFAULT_KEY_WIDTH
            val rows = splitRows(keysNode, keyboardName, presetKeys, ::issue, pageTargets, chosenName,
                if (multiPage) width else DEFAULT_KEY_WIDTH, multiPage)
            if (rows.isEmpty()) continue
            if (multiPage && (keysNode.size > 256 || rows.size > 16)) {
                issue("unsupported_sections_skipped", args = listOf("preset_keyboards.$keyboardName: static page limits"),
                    template = R.string.skin_issue_unsupported_sections_skipped)
                continue
            }
            layouts[keyboardName] = CompatLayout(
                layoutId = if (multiPage) pageTargets.getValue(keyboardName) else fallbackId,
                name = (keyboard["name"] as? Scalar)?.text?.takeIf { it.isNotBlank() } ?: keyboardName,
                rows = rows, style = CompatStyleSnapshot(),
            )
        }
        val primary = layouts[chosenName] ?: return fail()
        if (multiPage) {
            val skippedPages = keyboards.entries.map { it.first }.filter { it !in layouts }
            if (skippedPages.isNotEmpty()) issue("unsupported_sections_skipped", args = listOf(
                "preset_keyboards (no explicit static keys or limits): ${skippedPages.joinToString(",")}"),
                template = R.string.skin_issue_unsupported_sections_skipped)
            // Targets are resolved only among pages that actually survived bounds validation.
            val retainedIds = layouts.values.map { it.layoutId }.toSet()
            fun safe(action: SkinAction?): SkinAction? =
                if (action is SkinAction.KeyboardType && action.type !in retainedIds && action.type != "pinyin") {
                    issue("unknown_page_target", template = R.string.skin_issue_unknown_page_target, args = listOf(action.type))
                    SkinAction.Command(WhitelistAction.NONE)
                } else action
            for ((id, layout) in layouts.toMap()) layouts[id] = layout.copy(rows = layout.rows.map { row -> row.map { key ->
                key.copy(tap = safe(key.tap), swipeUp = safe(key.swipeUp), swipeDown = safe(key.swipeDown),
                    swipeLeft = safe(key.swipeLeft), swipeRight = safe(key.swipeRight),
                    longPress = key.longPress?.mapNotNull(::safe))
            } })
        } else if (keyboards.entries.size > 1) {
            issue(
                "extra_keyboards_skipped", "", R.string.skin_issue_extra_keyboards_skipped, listOf(chosenName, keyboards.entries.size - 1),
                )
        }
        val layout = (layouts[chosenName] ?: primary).copy(layoutId = fallbackId, name = name)
        issuesOut?.addAll(issues)
        return ParsedTheme(name, colors, style, layout, issues, if (multiPage) layouts else emptyMap(), chosenName)
    }

    fun build(text: String, skinId: String, assetDir: File, sourceHash: String): SkinSnapshot? {
        val parsed = parseTheme(text, skinId) ?: return null
        val model = CompatLayoutMapper.toLayoutModel(parsed.layout)
        return SkinSnapshot(
            skinId = skinId,
            name = parsed.name,
            source = SkinSource.YAML_THEME,
            sourceHash = sourceHash,
            generation = 1,
            layout = LayoutModel(
                layoutId = skinId,
                name = parsed.layout.name,
                rows = model.rows,
            ),
            style = parsed.style.copy(colors = parsed.colors),
            assetDir = assetDir,
        )
    }

    // ---- 颜色 ----

    private fun extractColors(
        fields: Map<String, YamlNode>,
        issue: (String, String, Int?, List<Any>) -> Unit,
    ): Map<String, String> {
        val out = linkedMapOf<String, String>()
        // FMT-m5：非法色值不再静默丢弃——计数后记一条去重 issue
        //（沿用 issue() 的 50 条上限与去重口径）。
        var invalidColors = 0
        val rawColors = (fields["colors"] as? MapNode)?.entries?.toMap() ?: emptyMap()
        val base = mutableMapOf<String, String>()
        for ((k, v) in rawColors) {
            val text = (v as? Scalar)?.text
            val hex = text?.let { parseSkinHexColor(it)?.let(::formatSkinHexColor) }
            if (hex != null) {
                base[k] = hex
                out[k] = hex
            } else if (text != null) {
                invalidColors++
            }
        }
        var unresolvedAliases = 0
        val fallbacks = (fields["fallback_colors"] as? MapNode)?.entries?.toMap() ?: emptyMap()
        for ((alias, target) in fallbacks) {
            val resolved = resolveAlias((target as? Scalar)?.text, fallbacks, base)
            if (resolved != null) out[alias] = resolved else unresolvedAliases++
        }
        // CI round 4：invalid_color_value 的计数须含 preset_color_schemes
        // 的非法项——此前 issue 在 schemes 循环前已发出，方案里的非法值
        // 只累加不计数（测试期望 3、实得 2）。现移到循环后统一发出。
        if (unresolvedAliases > 0) {
            issue(
                "unresolved_color_alias", "", R.string.skin_issue_unresolved_color_alias, listOf(unresolvedAliases),
                )
        }
        // 激活配色方案的十六进制项（如 back_color）：只补未有的键。
        val schemes = (fields["preset_color_schemes"] as? MapNode)?.entries?.toMap()
        if (schemes != null && schemes.isNotEmpty()) {
            val active = if ("default" in schemes) "default" else schemes.keys.first()
            val scheme = schemes[active] as? MapNode
            scheme?.entries?.forEach { (k, v) ->
                val text = (v as? Scalar)?.text
                val hex = text?.let { parseSkinHexColor(it)?.let(::formatSkinHexColor) }
                if (hex != null && k !in out) {
                    out[k] = hex
                } else if (text != null && hex == null) {
                    invalidColors++
                }
            }
        }
        if (invalidColors > 0) {
            issue(
                "invalid_color_value", "", R.string.skin_issue_invalid_color_value,
                listOf(invalidColors),
            )
        }
        return out
    }

    /** 别名链解析：跟随 fallback_colors，最多 8 步；终点须在 colors 表里有十六进制值。 */
    private fun resolveAlias(
        start: String?,
        fallbacks: Map<String, YamlNode>,
        base: Map<String, String>,
    ): String? {
        var cur = start ?: return null
        repeat(MAX_ALIAS_DEPTH) {
            base[cur]?.let { return it }
            val next = (fallbacks[cur] as? Scalar)?.text ?: return null
            cur = next
        }
        return base[cur]
    }

    private fun extractStyle(fields: Map<String, YamlNode>): SkinStyle {
        val style = (fields["style"] as? MapNode)?.entries?.toMap() ?: emptyMap()
        fun num(key: String): Double? =
            (style[key] as? Scalar)?.text?.toDoubleOrNull()?.takeIf { it.isFinite() }
        fun ranged(key: String, range: ClosedFloatingPointRange<Double>): Double? =
            num(key)?.takeIf { it in range }
        val roundCorner = (num("round_corner")
            ?: (fields["round_corner"] as? Scalar)?.text?.toDoubleOrNull()
                ?.takeIf { it.isFinite() })?.takeIf { it in 0.0..40.0 }
        return SkinStyle(
            colors = emptyMap(),
            typography = SkinStyle.Typography(
                keySize = ranged("key_text_size", 8.0..40.0),
                secondarySize = ranged("symbol_text_size", 6.0..32.0),
                candidateSize = ranged("candidate_text_size", 8.0..40.0),
            ),
            keycap = SkinStyle.Keycap(cornerRadius = roundCorner),
        )
    }

    // ---- 预置键（标签与 send 回落） ----

    data class PresetKey(
        val label: String?, val send: String?, val select: String? = null,
        val hasExternalBehavior: Boolean = false,
    )

    private fun extractPresetKeys(node: MapNode?): Map<String, PresetKey> {
        if (node == null) return emptyMap()
        val out = mutableMapOf<String, PresetKey>()
        for ((name, def) in node.entries.take(MAX_PRESET_KEYS)) {
            val map = (def as? MapNode)?.entries?.toMap() ?: continue
            out[name] = PresetKey(
                label = (map["label"] as? Scalar)?.text,
                send = (map["send"] as? Scalar)?.text,
                select = (map["select"] as? Scalar)?.text,
                hasExternalBehavior = listOf("command", "commit", "text").any {
                    (map[it] as? Scalar)?.text?.isNotBlank() == true
                },
            )
        }
        return out
    }

    // ---- 键盘行切分 ----

    private fun splitRows(
        keys: List<YamlNode>,
        keyboardName: String,
        presetKeys: Map<String, PresetKey>,
        issue: (String, String, Int?, List<Any>) -> Unit,
        pageTargets: Map<String, String> = emptyMap(),
        defaultKeyboard: String? = null,
        defaultWidth: Double = DEFAULT_KEY_WIDTH,
        preserveSpacers: Boolean = false,
    ): List<List<CompatKey>> {
        val rows = mutableListOf<List<CompatKey>>()
        var current = mutableListOf<CompatKey>()
        var widthSum = 0.0
        for ((index, item) in keys.take(MAX_KEYS).withIndex()) {
            val map = (item as? MapNode)?.entries?.toMap() ?: continue
            val click = (map["click"] as? Scalar)?.text ?: if (preserveSpacers && "width" in map) "" else continue
            val width = (map["width"] as? Scalar)?.text?.toDoubleOrNull()
                ?.takeIf { it.isFinite() && it in 0.5..100.0 } ?: defaultWidth
            val label = displayLabel(click, map, presetKeys)
            fun action(value: String): SkinAction = if (value.isEmpty() && preserveSpacers) SkinAction.Command(WhitelistAction.NONE)
                else mapClickAction(value, map, presetKeys, issue, pageTargets, defaultKeyboard)
            val tap = action(click)
            val compat = CompatKey(
                label = label,
                widthWeight = width,
                text = click,
                tap = tap,
                swipeUp = (map["swipe_up"] as? Scalar)?.text?.let(::action),
                swipeDown = (map["swipe_down"] as? Scalar)?.text?.let(::action),
                swipeLeft = (map["swipe_left"] as? Scalar)?.text?.let(::action),
                swipeRight = (map["swipe_right"] as? Scalar)?.text?.let(::action),
                longPress = (map["long_click"] as? Scalar)?.text
                    ?.let(::action)?.let { listOf(it) },
            )
            current.add(compat)
            widthSum += width
            if (widthSum >= ROW_WIDTH_TARGET - 0.001) {
                rows.add(current.toList())
                current = mutableListOf()
                widthSum = 0.0
            }
            if (index == keys.lastIndex && current.isNotEmpty()) {
                rows.add(current.toList())
            }
        }
        if (current.isNotEmpty() && rows.lastOrNull() != current) rows.add(current.toList())
        return rows.filter { it.isNotEmpty() }.take(MAX_ROWS)
    }

    private fun displayLabel(
        click: String,
        keyMap: Map<String, YamlNode>,
        presetKeys: Map<String, PresetKey>,
    ): String {
        friendlyLabel(click)?.let { return it }
        (keyMap["label"] as? Scalar)?.text?.takeIf { it.isNotEmpty() }?.let { return it }
        presetKeys[click]?.label?.takeIf { it.isNotBlank() }?.let { return it }
        return click
    }

    /** 功能键友好显示名（预置键标签多为私用区字形，不直接作显示）。 */
    private fun friendlyLabel(click: String): String? = when (click) {
        "BackSpace" -> "退格"
        "space" -> "空格"
        "Return" -> "回车"
        "Shift_L" -> "Shift"
        "Mode_switch" -> "中/EN"
        "Hide" -> "收起"
        "Keyboard_number", "Keyboard_numberb" -> "123"
        "Keyboard_default", "K_defaultbk", "K_defaultVJ" -> "字母"
        "Keyboard_symbol", "K_symbolsEN", "K_symbolsCN" -> "符号"
        else -> null
    }

    /**
     * 主题 click 名 → 强类型动作。`send` 形（`Control+BackSpace`）走组合键；
     * 跨键盘切换（`Keyboard_*`/`K_*`）一期不支持（目标键盘未导入），记 issue 后落空操作；
     * 未知功能名同理，绝不编造动作。
     */
    /**
     * FMT-m34：本表只用于 YAML 主题格式（click/swipe 名字 → 动作），
     * 不保证跨格式同 token 同义（另四张表见 LayoutYamlCodec.tokenToAction、
     * BdsSkinParser.mapAction、AppearanceJsonReader.mapAction、
     * LayoutPackReader.mapKeyName 各表头注）。
     */
    fun mapClickAction(
        click: String,
        @Suppress("UNUSED_PARAMETER") keyMap: Map<String, YamlNode>,
        presetKeys: Map<String, PresetKey>,
        issue: (String, String, Int?, List<Any>) -> Unit,
        pageTargets: Map<String, String> = emptyMap(),
        defaultKeyboard: String? = null,
    ): SkinAction {
        val preset = presetKeys[click]
        // In the multi-page source contract preset definitions own their token,
        // including normally reserved names such as Return or BackSpace. Legacy
        // direct reads intentionally retain their existing fixed-name behavior.
        if (pageTargets.isNotEmpty() && preset?.hasExternalBehavior == true) {
            issue("action_unsupported", "", R.string.skin_issue_unmapped_click, listOf(click))
            return SkinAction.Command(WhitelistAction.NONE)
        }
        if (pageTargets.isNotEmpty() && preset?.send == "Eisu_toggle") {
            val selected = preset.select
            val target = when (selected) {
                ".default" -> defaultKeyboard?.takeIf { it in pageTargets }?.let { "pinyin" }
                else -> selected?.let(pageTargets::get)
            }
            if (target != null) return SkinAction.KeyboardType(target)
            issue("unknown_page_target", "", R.string.skin_issue_unknown_page_target, listOf(selected ?: click))
            return SkinAction.Command(WhitelistAction.NONE)
        }
        when (click) {
            "BackSpace" -> return SkinAction.Command(WhitelistAction.DELETE)
            "space" -> return SkinAction.Command(WhitelistAction.SPACE)
            "Return" -> return SkinAction.Command(WhitelistAction.ENTER)
            "Shift_L" -> return SkinAction.Command(WhitelistAction.MOMENTARY_SHIFT)
            "Mode_switch" -> return SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)
            "Hide" -> return SkinAction.Command(WhitelistAction.DISMISS_KEYBOARD)
            "Tab" -> return SkinAction.Command(WhitelistAction.TAB)
            "Escape" -> return SkinAction.Command(WhitelistAction.ESCAPE)
            "Left" -> return SkinAction.SendKeyEvent(21)
            "Right" -> return SkinAction.SendKeyEvent(22)
            "Up" -> return SkinAction.SendKeyEvent(19)
            "Down" -> return SkinAction.SendKeyEvent(20)
            "Page_Up" -> return SkinAction.SendKeyEvent(92)
            "Page_Down" -> return SkinAction.SendKeyEvent(93)
            "select_all" -> return SkinAction.Command(WhitelistAction.HASH_SELECT_TEXT)
            "cut" -> return SkinAction.Command(WhitelistAction.HASH_CUT)
            "copy" -> return SkinAction.Command(WhitelistAction.HASH_COPY)
            "paste_clip" -> return SkinAction.Command(WhitelistAction.HASH_PASTE)
            "undo" -> return SkinAction.Command(WhitelistAction.UNDO)
            "redo" -> return SkinAction.Command(WhitelistAction.REDO)
        }
        if (click.startsWith("Keyboard_") || click.startsWith("K_")) {
            issue(
                "page_switch_unsupported", "", R.string.skin_issue_page_switch_cross_keyboard, listOf(click),
                )
            return SkinAction.Command(WhitelistAction.NONE)
        }
        // 预置键 send 回落：`Control+X` → 组合键；单名按同表再映射一次。
        presetKeys[click]?.send?.let { send ->
            mapSendAction(send, issue)?.let { return it }
        }
        if (click.length == 1 || !click.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
            return SkinAction.Text(click)
        }
        issue(
            "unmapped_click", "", R.string.skin_issue_unmapped_click, listOf(click),
            )
        return SkinAction.Command(WhitelistAction.NONE)
    }

    /** `send` 值 → 动作：`Control+X` 组合键；单 token 按键码直送；未知记 issue 落空操作。 */
    private fun mapSendAction(send: String, issue: (String, String, Int?, List<Any>) -> Unit): SkinAction? {
        val parts = send.split('+').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        if (parts.size == 1) {
            val single = parts[0]
            when (single) {
                "BackSpace" -> return SkinAction.Command(WhitelistAction.DELETE)
                "space" -> return SkinAction.Command(WhitelistAction.SPACE)
                "Return" -> return SkinAction.Command(WhitelistAction.ENTER)
                "Tab" -> return SkinAction.Command(WhitelistAction.TAB)
                "Escape" -> return SkinAction.Command(WhitelistAction.ESCAPE)
                "function" -> return null
            }
            keyCodeForToken(single)?.let { return SkinAction.SendKeyEvent(it) }
            return SkinAction.Text(single)
        }
        val mods = parts.dropLast(1)
        val key = parts.last()
        val code = keyCodeForToken(key) ?: run {
            issue(
                "unmapped_send", "", R.string.skin_issue_unmapped_send, listOf(send),
                )
            return SkinAction.Command(WhitelistAction.NONE)
        }
        val modifiers = KeyModifiers(
            *mods.mapNotNull {
                when (it) {
                    "Control" -> KeyModifier.Control
                    "Shift" -> KeyModifier.Shift
                    "Alt" -> KeyModifier.Alt
                    "Meta" -> KeyModifier.Meta
                    else -> null
                }
            }.toTypedArray(),
        )
        return SkinAction.SendKeys(listOf(KeyboardAction.SendKeyCombo(code, modifiers)))
    }

    /** 键名 → Android 键码（小表；未知返回 null）。 */
    private fun keyCodeForToken(token: String): Int? {
        if (token.length == 1) {
            val c = token[0]
            if (c in '0'..'9') return 7 + (c - '0')
            if (c in 'a'..'z') return 29 + (c - 'a')
            if (c in 'A'..'Z') return 29 + (c - 'A')
            return null
        }
        return when (token) {
            "BackSpace" -> 67
            "Delete" -> 112
            "space" -> 62
            "Return" -> 66
            "Tab" -> 61
            "Escape" -> 111
            "Left" -> 21
            "Right" -> 22
            "Up" -> 19
            "Down" -> 20
            "Page_Up" -> 92
            "Page_Down" -> 93
            "Home" -> 122
            "End" -> 123
            else -> null
        }
    }
}
