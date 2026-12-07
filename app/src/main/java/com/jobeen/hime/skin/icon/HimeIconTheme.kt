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
 * 槽位名沿用参考实现的 keys./toolbar./system. 三组（机制照搬、名字
 * 为槽位键而非来源仓名）；Hime 侧的生效子集：
 * - [launcherIcon]：42 项桌面 Alias 登记中的一个 slug（见
 *   LauncherIcon.SLUGS），应用时经 LauncherIcon.setSelected
 *   切换，桌面图标随之变化；空串 = 不改当前桌面图标。
 * - `toolbar.<id>`：工具栏池钮 id（见 ToolbarConfig.POOL）的替
 *   换图标，经 ToolbarRenderer 既有 centerIconOverrides 接线
 *   生效；值须为内置资产 id 或 Material Symbols 注册表名
 *   （渲染器画不出短文本，短文本会被校验拒绝，不留空白按钮）。
 * - `keys.*` / `system.*`：导入时校验并原样保留（往返不丢），
 *   本批未接键盘键面绘制（键图标走皮肤 keyOverrides.icon，
 *   无键动作→槽位的中央映射，硬接会动唯一渲染大脑的键路径，
 *   不在本批做）；编辑页只开放上面两项，不展示不可改的槽位。
 *
 * 校验（[validate]）是纯函数：未知槽位、超长值、键槽位值不在
 * 注册表、工具栏值既非资产 id 又不在注册表，一律返回错误文案、
 * 拒绝保存与导入，绝不静默丢弃或回落。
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
) {
    companion object {
        const val MAX_NAME_CHARS = 64
        const val MAX_VALUE_CHARS = 128
        const val MAX_ICONS = 64
        const val MAX_SYSTEM_TEXT_CHARS = 32

        /** 键盘键槽位（仅校验与保留，本批不接绘制）。 */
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
            "keys.space",
            "keys.numpad",
            "keys.emoji",
            "keys.symbols",
            "keys.unicode",
            "keys.pageup",
            "keys.pagedown",
            "keys.cursor_up",
            "keys.cursor_down",
            "keys.cursor_left",
            "keys.cursor_right",
            "keys.home",
            "keys.end",
        )

        /** 工具栏槽位（`toolbar.<id>`，id 为参考侧按钮名）。 */
        val TOOLBAR_SLOTS: List<String> = listOf(
            "toolbar.undo",
            "toolbar.redo",
            "toolbar.cursor_move",
            "toolbar.floating_toggle",
            "toolbar.clipboard",
            "toolbar.more",
            "toolbar.language_switch",
            "toolbar.theme",
            "toolbar.random_theme",
            "toolbar.icon_theme",
            "toolbar.input_method_options",
            "toolbar.reload_config",
            "toolbar.virtual_keyboard",
            "toolbar.one_handed_keyboard",
            "toolbar.browse_user_data",
            "toolbar.settings_global",
            "toolbar.settings_ime",
            "toolbar.edit_layout",
            "toolbar.edit_fontset",
        )

        /** 系统按钮槽位（仅校验与保留，本批不接绘制）。 */
        val SYSTEM_SLOTS: List<String> = listOf(
            "system.toolbar_toggle",
            "system.hide_keyboard",
            "system.voice_input",
        )

        val ALL_SLOTS: List<String> by lazy { KEY_SLOTS + TOOLBAR_SLOTS + SYSTEM_SLOTS }

        /** Hime 工具栏可换图标的池钮 id（ToolbarConfig.POOL）。 */
        val HIME_TOOLBAR_ICON_IDS: List<String> = listOf(
            "emoji", "symbol", "select_all", "copy", "paste", "clipboard",
            "phrases", "voice", "cursor", "undo", "redo", "palette",
            "traditional_chinese", "command_panel", "assistant_panel", "voice_plugin",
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
            "menu", "arrow", "expand", "clear", "search",
        )

        fun default(): HimeIconTheme = HimeIconTheme(name = "默认")

        /** 槽位是否为键槽位（只接受 Material 名，不接受短文本）。 */
        fun isKeySlot(slot: String): Boolean = slot.startsWith("keys.")

        /** 槽位是否接受短文本（工具栏与系统槽）。 */
        fun supportsTextInput(slot: String): Boolean =
            slot.startsWith("toolbar.") || slot.startsWith("system.")
    }

    /**
     * 校验：返回 null 表示合法，否则返回结构化问题（模板 id＋参数）。
     * [launcherSlugs] 为 42 项桌面 Alias slug 全集；
     * [knownMaterialNames] 为 MaterialSymbols.NAMES.keys。
     * 空值条目视为未设置（调用方在保存前已过滤，此处仍按
     * 非法计——解码侧先过滤空值再调本函数）。
     */
    fun validate(launcherSlugs: Set<String>, knownMaterialNames: Set<String>): IconThemeIssue? {
        if (name.isBlank()) return IconThemeIssue(R.string.icon_theme_name_blank)
        if (name.length > MAX_NAME_CHARS) return IconThemeIssue(R.string.icon_theme_name_too_long)
        if (version < 1) return IconThemeIssue(R.string.icon_theme_version_invalid)
        if (launcherIcon.isNotEmpty() && launcherIcon !in launcherSlugs) {
            return IconThemeIssue(R.string.icon_theme_launcher_unknown, listOf(launcherIcon))
        }
        if (icons.size > MAX_ICONS) return IconThemeIssue(R.string.icon_theme_too_many_icons)
        for ((slot, value) in icons) {
            if (slot !in ALL_SLOTS) return IconThemeIssue(R.string.icon_theme_unknown_slot, listOf(slot))
            if (value.isBlank()) return IconThemeIssue(R.string.icon_theme_value_blank, listOf(slot))
            if (value.length > MAX_VALUE_CHARS) return IconThemeIssue(R.string.icon_theme_value_too_long, listOf(slot))
            when {
                isKeySlot(slot) -> {
                    val resolved = IconAlias.resolve(value, knownMaterialNames)
                    if (resolved == null || resolved !in knownMaterialNames) {
                        return IconThemeIssue(R.string.icon_theme_key_not_registered, listOf(slot, value))
                    }
                }
                slot.startsWith("toolbar.") -> {
                    if (value !in TOOLBAR_ASSET_IDS) {
                        val resolved = IconAlias.resolve(value, knownMaterialNames)
                        if (resolved == null || resolved !in knownMaterialNames) {
                            return IconThemeIssue(R.string.icon_theme_toolbar_unknown, listOf(slot, value))
                        }
                    }
                }
                slot.startsWith("system.") -> {
                    if (value.length > MAX_SYSTEM_TEXT_CHARS &&
                        IconAlias.resolve(value, knownMaterialNames) !in knownMaterialNames
                    ) {
                        return IconThemeIssue(R.string.icon_theme_system_value_too_long, listOf(slot))
                    }
                }
            }
        }
        return null
    }

    /** 去空值后的规范形（保存／导出前调用）。 */
    fun normalized(): HimeIconTheme =
        copy(icons = icons.filterValues { it.isNotBlank() })
}

/**
 * 活动主题中可交给 ToolbarRenderer 的覆盖（纯函数）：
 * `toolbar.<池钮 id>` → 池钮 id，只取 Hime 工具栏能画的 id；
 * 其余槽位（参考侧独有按钮名）不进入渲染接线。
 */
fun toolbarOverridesOf(theme: HimeIconTheme): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for ((slot, value) in theme.icons) {
        if (!slot.startsWith("toolbar.")) continue
        val id = slot.removePrefix("toolbar.")
        if (id in HimeIconTheme.HIME_TOOLBAR_ICON_IDS && value.isNotBlank()) {
            out[id] = value
        }
    }
    return out
}
