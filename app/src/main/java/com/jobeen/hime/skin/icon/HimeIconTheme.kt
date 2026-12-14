// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.res.Resources
import androidx.annotation.StringRes
import com.jobeen.hime.R
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * 图标主题校验问题（第七遍 G3-P2-3）：只存 strings.xml 模板 id＋参数，
 * 由展示方按当前语言解析。
 */
data class IconThemeIssue(@StringRes val template: Int, val args: List<Any> = emptyList()) {
    fun format(resources: Resources): String =
        resources.getString(template, *args.toTypedArray())
}

/**
 * 图标主题（C25，B1.6）：一个具名图标映射。
 *
 * 槽位名沿用参考实现的 keys./toolbar./system./text_editor. 四组
 * （机制照搬、名字为槽位键而非来源仓名）；Hime 侧的生效子集：
 * - [launcherIcon]：42 项桌面 Alias 登记中的一个 slug（见
 *   LauncherIcon.SLUGS），应用时经 LauncherIcon.setSelected
 *   切换，桌面图标随之变化；空串 = 不改当前桌面图标。
 * - `toolbar.*`：工具栏与展开菜单网格的替换图标。槽位名是
 *   随包主题的按钮名，经 [TOOLBAR_SLOT_CANDIDATES]／
 *   [MENU_SLOT_CANDIDATES] 同义映射到 Hime 池钮／菜单 id 后，
 *   由 ToolbarRenderer centerIconOverrides 与 MenuGridView
 *   消费；值可为内联 SVG／Vector／PNG data URI、内置资产 id
 *   或 Material Symbols 注册表名（短文本会被校验拒绝，
 *   不留空白按钮）。
 * - `keys.*`：已接键盘键面绘制——KeyIconSlotMap 做键动作→
 *   槽位中央映射，KeyIconResolver 按活动主题取图，预览键盘
 *   同口径绘制；无对应键动作的槽位（keys.unicode）只校验
 *   并原样保留（往返不丢）。
 * - `system.*` / `text_editor.*`：system.voice_input／
 *   system.settings 经菜单同义映射消费，system.back／
 *   system.hide_keyboard 经固定槽映射消费（[FIXED_SLOT_CANDIDATES]），
 *   text_editor.select_all／copy／paste 经池钮同义映射消费；
 *   其余槽位无消费方（29 槽逐槽核查登记），不编造映射。
 *
 * 校验（[validate]）是纯函数：未知前缀槽位、超长值、键槽位值不在
 * 注册表、工具栏值既非资产 id 又不在注册表，一律返回错误文案、
 * 拒绝保存与导入，绝不静默丢弃或回落。M-F4：槽位按前缀校验
 * （[isKnownSlot]），可渲染图标值（内联 SVG／Vector／PNG data URI）
 * 任何槽位都接受，与渲染侧口径一致。
 *
 * 分类与缩放（§3.2-10，来源仓-D 同提交 b65bdfcd 的 IconTheme
 * 补丁口径照搬，名字为 Hime 槽位键而非来源仓名）：
 * - 4 分类：function_keys / toolbar / system / letters，由槽位
 *   前缀定（[categoryForSlot]）；`disabledCategories` 关掉整类，
 *   已配槽位保留在 [icons] 内不删除，重开即恢复（往返不丢）。
 * - 3 个缩放值：toolbar_icon_scale / key_icon_scale /
 *   space_icon_scale（空 = 跟 key_icon_scale）；取用时按来源仓
 *   口径夹到 [MIN_ICON_SCALE, MAX_ICON_SCALE]，非有限值取 1。
 * - 缩放已接通：工具栏／菜单取 toolbar_icon_scale，键面经
 *   KeyIconResolver 取 key_icon_scale／space_icon_scale。
 */
@Serializable
data class HimeIconTheme(
    @SerialName("name")
    val name: String,
    @SerialName("author")
    val author: String = "",
    @SerialName("version")
    val version: Int = 1,
    /** 桌面图标 slug（LauncherIcon.SLUGS 之一），空串 = 不改。 */
    @SerialName("launcher_icon")
    val launcherIcon: String = "",
    /** 槽位 → 图标值：Material 名／内置资产 id（system 槽另可为短文本）。 */
    @SerialName("icons")
    val icons: Map<String, String> = emptyMap(),
    /** 工具栏图标缩放（默认 1）。 */
    @SerialName("toolbar_icon_scale")
    val toolbarIconScale: Float = 1f,
    /** 按键图标缩放（默认 1）。 */
    @SerialName("key_icon_scale")
    val keyIconScale: Float = 1f,
    /** 空格图标缩放（空 = 跟 keyIconScale）。 */
    @SerialName("space_icon_scale")
    val spaceIconScale: Float? = null,
    /** 禁用的图标分类（分类名见 companion 常量）。 */
    @SerialName("disabled_categories")
    val disabledCategories: Set<String> = emptySet(),
) {
    companion object {
        const val MAX_NAME_CHARS = 64
        /**
         * M-F4：内置 15 套图标主题实测——最多 125 图标（shuicai）、
         * 值最长 18370 字符（zhijianshenghua 的内联 SVG）。
         * 决定书按 pulan 单文件定的 8192 仍拒 2 套，取 32768。
         */
        const val MAX_VALUE_CHARS = 32768
        const val MAX_ICONS = 256
        const val MAX_SYSTEM_TEXT_CHARS = 32

        /** 图标缩放双 clamp（解包坐实）：主题 [0.6,1.8] × 用户 [70,160]%，乘积上限 2.0，见 IconScales.effectiveScale。 */
        const val MIN_ICON_SCALE = 0.6f
        const val MAX_ICON_SCALE = 1.8f

        /**
         * 随包三套缺 toolbar.random_theme 槽登记（水彩/普蓝/四色）：
         * 对端无源或异版槽集，不编造图标补槽；其余 11 套均含该槽。
         * 该槽当前无消费方，登记只保词表与素材完整性口径如实。
         */
        val MISSING_RANDOM_THEME_BUNDLED_IDS: Set<String> = setOf("shuicai", "pulan", "sise")

        /** 功能键分类（keys.* 除字母键外，含空格／退格／回车等）。 */
        const val CATEGORY_FUNCTION_KEYS = "function_keys"
        /** 工具栏分类（toolbar.*）。 */
        const val CATEGORY_TOOLBAR = "toolbar"
        /** 系统按钮分类（system.*）。 */
        const val CATEGORY_SYSTEM = "system"
        /** 字母键分类（keys.letter.*）。 */
        const val CATEGORY_LETTERS = "letters"

        /** 全部 4 个分类名。 */
        val ALL_CATEGORIES: Set<String> = setOf(
            CATEGORY_FUNCTION_KEYS,
            CATEGORY_TOOLBAR,
            CATEGORY_SYSTEM,
            CATEGORY_LETTERS,
        )

        /** 槽位所属分类（按前缀定；未命中前缀一律归功能键）。 */
        fun categoryForSlot(slot: String): String = when {
            slot.startsWith("keys.letter.") -> CATEGORY_LETTERS
            slot.startsWith("toolbar.") -> CATEGORY_TOOLBAR
            slot.startsWith("system.") -> CATEGORY_SYSTEM
            else -> CATEGORY_FUNCTION_KEYS
        }

        /** 键盘键槽位（KeyIconSlotMap 以此表为准）。共 28 个。 */
        val KEY_SLOTS: List<String> = listOf(
            "keys.capslock.none",
            "keys.capslock.once",
            "keys.capslock.lock",
            "keys.backspace",
            "keys.return.default",
            "keys.return.go",
            "keys.return.search",
            "keys.return.send",
            "keys.return.next",
            "keys.return.previous",
            "keys.return.done",
            "keys.language",
            // FMT-m26：随包图标主题自带的两个槽位补进登记表（此前文件里有、
            // 登记表里无）：ascii 切换、数字层回主键盘的 ABC 键。
            "keys.language_ascii",
            "keys.space",
            "keys.numpad",
            "keys.numpad.layout",
            "keys.emoji",
            "keys.symbols",
            "keys.unicode",
            "keys.pageup",
            "keys.pagedown",
            "keys.quickphrase",
            "keys.cursor_up",
            "keys.cursor_down",
            "keys.cursor_left",
            "keys.cursor_right",
            "keys.home",
            "keys.end",
        )

        /** 工具栏槽位词表：与随包主题实测 29 槽逐名一致（2026-12-13 实测）；校验走前缀，本表作编辑器／文档口径。 */
        val TOOLBAR_SLOTS: List<String> = listOf(
            "toolbar.add_word",
            "toolbar.ai_assistant",
            "toolbar.browse_user_data",
            "toolbar.chinese_conversion.simplified",
            "toolbar.chinese_conversion.traditional",
            "toolbar.clipboard",
            "toolbar.cursor_move",
            "toolbar.edit_fontset",
            "toolbar.edit_layout",
            "toolbar.floating_toggle",
            "toolbar.icon_theme",
            "toolbar.input_method_options",
            "toolbar.js_tools",
            "toolbar.language_switch",
            "toolbar.more",
            "toolbar.one_handed_keyboard",
            "toolbar.random_theme",
            "toolbar.redo",
            "toolbar.reload_config",
            "toolbar.rime_schema_menu",
            "toolbar.settings_global",
            "toolbar.settings_ime",
            "toolbar.split_keyboard",
            "toolbar.switch_input_method",
            "toolbar.theme",
            "toolbar.theme_toggle",
            "toolbar.translation",
            "toolbar.undo",
            "toolbar.virtual_keyboard",
        )

        /** 系统按钮槽位词表：与随包主题实测 8 槽逐名一致（2026-12-13 实测）；校验走前缀。 */
        val SYSTEM_SLOTS: List<String> = listOf(
            "system.back",
            "system.clipboard_delete",
            "system.clipboard_search",
            "system.editor_info",
            "system.hide_keyboard",
            "system.settings",
            "system.toolbar_toggle",
            "system.voice_input",
        )

        /** 字母键槽位（keys.letter.a–z，字母键分类；随包水彩套在位）。 */
        val LETTER_SLOTS: List<String> by lazy { ('a'..'z').map { "keys.letter.$it" } }

        /** 数字键盘槽位（功能按键分类内单列一节；随包水彩套在位）。 */
        val NUMPAD_KEY_SLOTS: List<String> by lazy {
            ('0'..'9').map { "keys.numpad.$it" } + listOf(
                "keys.numpad.add",
                "keys.numpad.subtract",
                "keys.numpad.multiply",
                "keys.numpad.divide",
                "keys.numpad.equal",
                "keys.numpad.decimal",
                "keys.numpad.at",
                "keys.numpad.percent",
                "keys.numpad.space",
                "keys.numpad.layout",
            )
        }

        /**
         * 文本编辑槽位（功能按键分类；随包主题实测在位）。
         * categoryForSlot 未命中前缀一律归功能键，与来源仓同口径。
         */
        val TEXT_EDITOR_SLOTS: List<String> = listOf(
            "text_editor.up",
            "text_editor.down",
            "text_editor.left",
            "text_editor.right",
            "text_editor.backspace",
            "text_editor.return",
            "text_editor.clipboard",
            "text_editor.select_all",
            "text_editor.select",
            "text_editor.select_locked",
            "text_editor.cut",
            "text_editor.copy",
            "text_editor.paste",
            "text_editor.home",
            "text_editor.end",
            "text_editor.space",
            "text_editor.layout",
        )

        /**
         * M-F4：已知槽位前缀。内置 15 套图标主题实测含约 90 个槽位
         * （keys.letter.a–z、keys.numpad.*、标点键、text_editor.*、
         * toolbar.js_app.* 等），显式白名单每增一键即失效（pulan
         * 25 个、shuicai 83 个不在旧表内），故校验改前缀校验；
         * 值规则仍按前缀分流（见 [validate]）。`KEY_SLOTS` 等三表
         * 保留作槽位词表（KeyIconSlotMap 以 `KEY_SLOTS` 为准），
         * 不再是校验口径。
         */
        val KNOWN_SLOT_PREFIXES: List<String> =
            listOf("keys.", "toolbar.", "system.", "text_editor.")

        fun isKnownSlot(slot: String): Boolean =
            KNOWN_SLOT_PREFIXES.any { slot.startsWith(it) }

        /** Hime 工具栏可换图标的池钮 id（ToolbarConfig.POOL）。 */
        val HIME_TOOLBAR_ICON_IDS: List<String> = listOf(
            "emoji", "symbol", "select_all", "copy", "paste", "clipboard",
            "phrases", "voice", "cursor", "undo", "redo", "palette",
            "traditional_chinese", "command_panel", "assistant_panel", "voice_plugin",
            "kb_screenshot", "random_theme",
        )

        /**
         * 工具栏覆盖值合法的内置资产 id（与 ToolbarRenderer
         * drawableForIconId 的 when 分支同源；改分支时须同步改此处，
         * 否则校验与绘制口径分裂）。
         */
        val TOOLBAR_ASSET_IDS: Set<String> = setOf(
            "emoji", "select_all", "copy", "paste", "clipboard", "symbol",
            "phrases", "voice", "cursor", "undo", "redo", "palette",
            "traditional_chinese", "command_panel", "assistant_panel", "voice_plugin",
            "random_theme", "menu", "arrow", "expand", "clear", "search",
        )

        fun default(): HimeIconTheme = HimeIconTheme(name = "默认")

        /** 槽位是否为键槽位（只接受 Material 名，不接受短文本）。 */
        fun isKeySlot(slot: String): Boolean = slot.startsWith("keys.")
    }

    /** 该分类是否启用（不在禁用集合内即启用）。 */
    fun isCategoryEnabled(category: String): Boolean = category !in disabledCategories

    /**
     * 取槽位生效的图标值：槽位所在分类被禁用或值为空时返回 null，
     * 调用方保留默认图标；禁用不删除 [icons] 内的配置。
     */
    fun resolveEnabledIcon(slot: String): String? =
        icons[slot]?.takeIf { isCategoryEnabled(categoryForSlot(slot)) && it.isNotEmpty() }

    /**
     * 槽位图标缩放（来源仓口径）：空格取 spaceIconScale（空则跟
     * keyIconScale），其余键槽位取 keyIconScale，其余取
     * toolbarIconScale；非有限值取 1，夹到 0.25–2。
     */
    fun iconScaleFor(slot: String, userIconScalePercent: Int = 100): Float {
        val raw = when {
            slot == "keys.space" -> spaceIconScale ?: keyIconScale
            slot.startsWith("keys.") -> keyIconScale
            else -> toolbarIconScale
        }
        return IconScales.effectiveScale(raw, userIconScalePercent)
    }

    /**
     * 校验：返回 null 表示合法，否则返回结构化问题（模板 id＋参数）。
     * [launcherSlugs] 为 42 项桌面 Alias slug 全集；
     * [knownMaterialNames] 为 MaterialSymbols.NAMES.keys。
     * 空值条目视为未设置（调用方在保存前已过滤，此处仍按
     * 非法计——解码侧先过滤空值再调本函数）。
     * 缩放值不在此拒绝：来源仓口径是取用时夹取（[iconScaleFor]），
     * 超范围／非有限值取用即回落，不因一个数值拒掉整个主题。
     */
    fun validate(launcherSlugs: Set<String>, knownMaterialNames: Set<String>): IconThemeIssue? {
        if (name.isBlank()) return IconThemeIssue(R.string.icon_theme_name_blank)
        if (name.length > MAX_NAME_CHARS) return IconThemeIssue(R.string.icon_theme_name_too_long)
        if (version < 1) return IconThemeIssue(R.string.icon_theme_version_invalid)
        if (launcherIcon.isNotEmpty() && launcherIcon !in launcherSlugs) {
            return IconThemeIssue(R.string.icon_theme_launcher_unknown, listOf(launcherIcon))
        }
        for (category in disabledCategories) {
            if (category !in ALL_CATEGORIES) {
                return IconThemeIssue(R.string.icon_theme_unknown_category, listOf(category))
            }
        }
        if (icons.size > MAX_ICONS) return IconThemeIssue(R.string.icon_theme_too_many_icons)
        for ((slot, value) in icons) {
            iconValueIssue(slot, value, knownMaterialNames)?.let { return it }
        }
        return null
    }

    /** 单槽校验问题（null＝合法）；[validate] 与 [sanitized] 共用同一口径。 */
    private fun iconValueIssue(
        slot: String,
        value: String,
        knownMaterialNames: Set<String>,
    ): IconThemeIssue? {
        if (!isKnownSlot(slot)) {
            return IconThemeIssue(R.string.icon_theme_unknown_slot, listOf(slot))
        }
        if (value.isBlank()) {
            return IconThemeIssue(R.string.icon_theme_value_blank, listOf(slot))
        }
        if (value.length > MAX_VALUE_CHARS) {
            return IconThemeIssue(R.string.icon_theme_value_too_long, listOf(slot))
        }
        // M-F4：可渲染图标值（内联 SVG／Vector／PNG data URI）任何槽位
        // 都接受——内置 15 套全是这种值；判定只看前缀（与
        // KeyIconValueParser 同口径，不解码），坏内容渲染侧回落默认图标。
        if (isRenderableIconValue(value)) return null
        // 四修放行：file: 文件图标任何槽位接受（规范相对形，
        // 路径穿越拒）；toolbar/system/text_editor 短文本/表情
        // 值按文本图标接受（来源仓文本值直接上屏）。keys. 键面
        // 无文本图标渲染路，仍只认注册表名。
        if (KeyIconValueParser.isFileIconValue(value)) return null
        if (!isKeySlot(slot) &&
            KeyIconValueParser.textIconValue(value) != null &&
            value !in TOOLBAR_ASSET_IDS &&
            IconAlias.resolve(value, knownMaterialNames) !in knownMaterialNames
        ) {
            return null
        }
        return when {
            isKeySlot(slot) || slot.startsWith("text_editor.") -> {
                val resolved = IconAlias.resolve(value, knownMaterialNames)
                if (resolved == null || resolved !in knownMaterialNames) {
                    IconThemeIssue(
                        R.string.icon_theme_key_not_registered, listOf(slot, value),
                    )
                } else null
            }
            slot.startsWith("toolbar.") -> {
                if (value in TOOLBAR_ASSET_IDS) null
                else {
                    val resolved = IconAlias.resolve(value, knownMaterialNames)
                    if (resolved == null || resolved !in knownMaterialNames) {
                        IconThemeIssue(
                            R.string.icon_theme_toolbar_unknown, listOf(slot, value),
                        )
                    } else null
                }
            }
            slot.startsWith("system.") -> {
                if (value.length > MAX_SYSTEM_TEXT_CHARS &&
                    IconAlias.resolve(value, knownMaterialNames) !in knownMaterialNames
                ) {
                    IconThemeIssue(
                        R.string.icon_theme_system_value_too_long, listOf(slot),
                    )
                } else null
            }
            else -> null
        }
    }

    /**
     * 逐槽丢弃的宽容形（三修，加载侧用）：一槽未知/素材未登记只丢
     * 该槽回落内置图，不整套作废回默认——对照来源仓 D
     * IconTheme.resolveEnabledIcon 逐槽回落（坏槽只丢该槽）。
     * 未知分类丢弃、未知桌面 slug 清空；保存/导入仍走 [validate]
     * 严格口径诚实报错，不静默改用户数据。
     */
    fun sanitized(
        launcherSlugs: Set<String>,
        knownMaterialNames: Set<String>,
    ): HimeIconTheme = copy(
        launcherIcon = launcherIcon.takeIf { it in launcherSlugs } ?: "",
        icons = icons.filter { (slot, value) ->
            iconValueIssue(slot, value, knownMaterialNames) == null
        },
        disabledCategories = disabledCategories.filter { it in ALL_CATEGORIES }
            .toSet(),
    )

    /**
     * M-F4：值是否为可渲染图标值（内联 SVG／Android Vector／PNG
     * data URI）。只看前缀，与 [KeyIconValueParser] 的分类口径一致，
     * 不解码、不验像素：校验只拦结构性坏数据，坏内容渲染侧回落。
     */
    private fun isRenderableIconValue(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("data:image/png;") ||
            trimmed.startsWith("<svg") ||
            (trimmed.startsWith("<?xml") && "<svg" in trimmed) ||
            // M-F4：`svg:` 方案前缀 + 内联 SVG（与 KeyIconValueParser 同口径）。
            (trimmed.startsWith("svg:") && trimmed.removePrefix("svg:").trimStart().startsWith("<svg")) ||
            trimmed.startsWith("<vector") ||
            (trimmed.startsWith("<?xml") && "<vector" in trimmed)
    }

    /** 去空值后的规范形（保存／导出前调用）。 */
    fun normalized(): HimeIconTheme =
        copy(icons = icons.filterValues { it.isNotBlank() })
}

/**
 * 工具栏池钮 id → 图标主题槽位候选（按序取第一个在位且分类启用的）：
 * 随包主题的槽位名与 Hime 池钮 id 并不一一同名（表情在 keys.emoji、
 * 全选／复制／粘贴在 text_editor.*、光标在 toolbar.cursor_move 等），
 * 只认 toolbar.<池钮 id> 时随包主题的工具栏图标几乎全落空。显式
 * toolbar.<池钮 id>（编辑器自建主题）优先，其后是同义槽位。
 * 无同义槽位的池钮（语音插件／截屏）不硬映射，保留默认图标。
 */
val TOOLBAR_SLOT_CANDIDATES: Map<String, List<String>> = mapOf(
    "emoji" to listOf("toolbar.emoji", "keys.emoji"),
    "symbol" to listOf("toolbar.symbol", "keys.symbols"),
    "select_all" to listOf("toolbar.select_all", "text_editor.select_all"),
    "copy" to listOf("toolbar.copy", "text_editor.copy"),
    "paste" to listOf("toolbar.paste", "text_editor.paste"),
    "clipboard" to listOf("toolbar.clipboard"),
    "phrases" to listOf("toolbar.phrases", "keys.quickphrase"),
    "voice" to listOf("toolbar.voice", "toolbar.voice_input", "system.voice_input"),
    "cursor" to listOf("toolbar.cursor", "toolbar.cursor_move"),
    "undo" to listOf("toolbar.undo"),
    "redo" to listOf("toolbar.redo"),
    "palette" to listOf("toolbar.palette", "toolbar.theme", "toolbar.icon_theme", "toolbar.theme_toggle"),
    "traditional_chinese" to listOf(
        "toolbar.traditional_chinese",
        "toolbar.chinese_conversion.traditional",
    ),
    "command_panel" to listOf("toolbar.command_panel", "toolbar.js_tools"),
    "assistant_panel" to listOf("toolbar.assistant_panel", "toolbar.ai_assistant", "toolbar.translation"),
    "voice_plugin" to listOf("toolbar.voice_plugin"),
    "kb_screenshot" to listOf("toolbar.kb_screenshot"),
    "random_theme" to listOf("toolbar.random_theme"),
)

/**
 * 简繁钮候选（状态换图）：繁体态取 traditional 槽、简体态取
 * simplified 槽，另一态槽作回落（缺一态素材时不回落内置图）；
 * 显式 toolbar.traditional_chinese（编辑器自建）恒优先。
 */
private fun traditionalCandidates(traditionalEnabled: Boolean): List<String> =
    if (traditionalEnabled) {
        listOf(
            "toolbar.traditional_chinese",
            "toolbar.chinese_conversion.traditional",
            "toolbar.chinese_conversion.simplified",
        )
    } else {
        listOf(
            "toolbar.traditional_chinese",
            "toolbar.chinese_conversion.simplified",
            "toolbar.chinese_conversion.traditional",
        )
    }

/**
 * 活动主题中可交给 ToolbarRenderer 的覆盖（纯函数）：池钮 id → 图标值，
 * 按 [TOOLBAR_SLOT_CANDIDATES] 取同义槽位；分类被禁用时该槽位不取用，
 * 继续找下一个候选（禁用不删除配置，重开即恢复）。
 * 简繁钮按 [traditionalEnabled] 状态换图；另一态的值以
 * `traditional_chinese_alt` 附带，渲染器在开关翻转时换图不重建主题。
 */
fun toolbarOverridesOf(
    theme: HimeIconTheme,
    traditionalEnabled: Boolean = false,
): Map<String, String> {
    val candidates = TOOLBAR_SLOT_CANDIDATES +
        ("traditional_chinese" to traditionalCandidates(traditionalEnabled)) +
        ("traditional_chinese_alt" to traditionalCandidates(!traditionalEnabled))
    return overridesOf(candidates, theme)
}

/**
 * 工具栏固定槽 id → 图标主题槽位候选：左固定菜单、文本编辑／
 * 剪贴板态返回、右固定收起、剪贴板常用语新增。固定槽此前不查
 * 图标主题恒画内置图（真机 .20 左右两钮与中央主题图混排），
 * 现与中央池钮同走覆盖链；分类禁用时回落内置图。
 */
val FIXED_SLOT_CANDIDATES: Map<String, List<String>> = mapOf(
    "menu" to listOf("toolbar.more"),
    "back" to listOf("system.back"),
    "close" to listOf("system.hide_keyboard"),
    "add_phrase" to listOf("toolbar.add_word"),
    // 剪贴板条搜索/清空与复制药丸此前恒画内置图（素材在位未接线）：
    // 显式 toolbar.*（编辑器自建）优先，其后随包 system.* 同义槽。
    "clipboard_search" to listOf(
        "toolbar.clipboard_search", "system.clipboard_search",
    ),
    "clipboard_clear" to listOf(
        "toolbar.clipboard_clear", "toolbar.clipboard_delete",
        "system.clipboard_delete",
    ),
    "clipboard_pill" to listOf("toolbar.clipboard"),
)

/**
 * 活动主题中可交给 ToolbarRenderer 固定槽的覆盖（纯函数）：
 * 固定槽 id → 图标值，口径与 [toolbarOverridesOf] 一致。
 */
fun fixedOverridesOf(theme: HimeIconTheme): Map<String, String> =
    overridesOf(FIXED_SLOT_CANDIDATES, theme)

/**
 * 展开菜单入口 id → 图标主题槽位候选（按序取第一个在位且分类
 * 启用的）：与工具栏条同口径，菜单网格不再画静态图标。槽位名
 * 均为随包主题实测在位；无同义槽位的菜单项（prediction／
 * candidate_comment／emoji_input／performance）不硬映射，
 * 保持默认图标。显式 toolbar.<菜单 id>（编辑器自建主题）优先。
 */
val MENU_SLOT_CANDIDATES: Map<String, List<String>> = mapOf(
    "emoji" to listOf("toolbar.emoji", "keys.emoji"),
    "symbol" to listOf("toolbar.symbol", "keys.symbols"),
    "traditional_chinese" to listOf(
        "toolbar.traditional_chinese",
        "toolbar.chinese_conversion.traditional",
    ),
    "ascii_mode" to listOf(
        "toolbar.language_switch_ascii", "keys.language_ascii",
        "toolbar.language_switch",
    ),
    "voice" to listOf("toolbar.voice", "toolbar.voice_input", "system.voice_input"),
    "clipboard" to listOf("toolbar.clipboard"),
    "phrases" to listOf("toolbar.phrases", "keys.quickphrase"),
    "cursor" to listOf("toolbar.cursor", "toolbar.cursor_move"),
    "schema_settings" to listOf("toolbar.rime_schema_menu", "toolbar.input_method_options"),
    "settings" to listOf(
        "toolbar.settings_global", "toolbar.settings_ime", "system.settings",
    ),
    "theme" to listOf(
        "toolbar.theme", "toolbar.palette",
        "toolbar.icon_theme", "toolbar.theme_toggle",
    ),
    "reload_engine" to listOf("toolbar.reload_config"),
)

/**
 * 活动主题中可交给展开菜单网格的覆盖（纯函数）：菜单入口 id →
 * 图标值，口径与 [toolbarOverridesOf] 一致；简繁格按
 * [traditionalEnabled] 状态换图（菜单打开／开关翻转时重读）。
 */
fun menuOverridesOf(
    theme: HimeIconTheme,
    traditionalEnabled: Boolean = false,
): Map<String, String> {
    val candidates = MENU_SLOT_CANDIDATES +
        ("traditional_chinese" to traditionalCandidates(traditionalEnabled))
    return overridesOf(candidates, theme)
}

private fun overridesOf(
    candidates: Map<String, List<String>>,
    theme: HimeIconTheme,
): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for ((id, slots) in candidates) {
        for (slot in slots) {
            val value = theme.resolveEnabledIcon(slot) ?: continue
            out[id] = value
            break
        }
    }
    return out
}

/**
 * 已选包 id 是否已失效（纯函数）：选中态只认包 id 时，若实际
 * 应用的主题名与包名不一致、或应用主题图标为空（空主题曾覆盖
 * 全文落盘），行上仍挂“已使用”且确认按钮禁用，用户无法重应用、
 * 工具栏图标永远不生效。失效时清包 id，回到可重新选择的状态。
 */
fun iconThemeSelectionStale(selectedPackName: String?, applied: HimeIconTheme): Boolean =
    selectedPackName == null || selectedPackName != applied.name || applied.icons.isEmpty()

/**
 * 已激活/绑定套的落盘副本是否须按随包 asset 刷新（纯函数）：
 * 升级补槽只改 asset，旧副本缺槽时工具栏回落内置图，且已激活套
 * 确认钮禁用、用户无法自救，故启动时自动对齐。
 * - [recordedHash] 非空（本机曾记录该副本的随包哈希）：副本哈希
 *   与记录一致＝未被用户编辑过，asset 哈希已变即刷新；副本哈希
 *   与记录不一致＝用户编辑过，永不覆盖。
 * - 无记录（旧版本落盘）：只在副本是 asset 的严格子集（每槽值
 *   与 asset 逐字一致、仅缺槽）或 asset 版本更高且同口径时刷新；
 *   任一槽值不同、多了自有槽、禁用过分类、改过缩放/桌面 slug/
 *   作者，都视为用户编辑，保留副本。
 */
fun bundledCopyNeedsRefresh(
    stored: HimeIconTheme,
    bundled: HimeIconTheme,
    storedHash: String,
    bundledHash: String,
    recordedHash: String?,
): Boolean {
    if (stored.name != bundled.name) return false
    if (storedHash == bundledHash) return false
    if (recordedHash != null) return storedHash == recordedHash
    if (stored.disabledCategories.isNotEmpty()) return false
    if (stored.author != bundled.author) return false
    if (stored.launcherIcon != bundled.launcherIcon) return false
    if (stored.toolbarIconScale != bundled.toolbarIconScale) return false
    if (stored.keyIconScale != bundled.keyIconScale) return false
    if (stored.spaceIconScale != bundled.spaceIconScale) return false
    if (stored.version > bundled.version) return false
    val subset = stored.icons.all { (slot, value) -> bundled.icons[slot] == value }
    if (!subset) return false
    return stored.icons.size < bundled.icons.size ||
        stored.version < bundled.version
}
