package com.jobeen.hime.input.panel.toolbar

import com.jobeen.hime.data.merge.JsPluginCatalog
import com.jobeen.hime.input.panel.PanelAction

/**
 * 工具栏中央区按钮注册表（静态，不含用户配置）：
 *
 * 用户工具栏现存（ToolbarUserStore，toolbar_user.json），
 * 设置里的工具栏自定义页（ToolbarScreen）可编辑；无皮肤
 * 工具栏且无用户工具栏时用出厂默认五项。
 *
 * 本对象仅剩皮肤工具栏系统共用的静态映射，供两处复用：皮肤校验
 * （SkinValidator 的已知按钮判定）与渲染器（ToolbarRenderer
 * 的动作↔按钮 id 映射及默认中央区）。上限与皮肤侧
 * SkinToolbarParser.MAX_BUTTONS 同值。
 */
object ToolbarConfig {

    /**
     * 中央区最多放几个按钮（再多单键触控宽过窄）。
     * 2026-10-29 item-1 拟态项：7→9（一行 9 图标容得下）。
     */
    const val MAX_ITEMS = 9

    /** 一个可放进中央区的候选按钮：稳定 id + 动作 + 显示名。 */
    data class Item(val id: String, val action: PanelAction, val label: String)

    /** 候选池（顺序即皮肤工具栏按钮 id 的注册顺序）。 */
    val POOL: List<Item> = listOf(
        Item("emoji", PanelAction.EmojiKeyboard, "表情"),
        Item("symbol", PanelAction.SymbolKeyboard, "符号"),
        Item("select_all", PanelAction.SelectAll, "全选"),
        Item("copy", PanelAction.Copy, "复制"),
        Item("paste", PanelAction.Paste, "粘贴"),
        Item("clipboard", PanelAction.Clipboard, "剪贴板"),
        Item("phrases", PanelAction.CommonPhrases, "常用语"),
        Item("voice", PanelAction.ToggleVoice, "语音"),
        Item("cursor", PanelAction.CursorMove, "光标移动"),
        Item("undo", PanelAction.Undo, "撤销"),
        Item("redo", PanelAction.Redo, "重做"),
        Item("palette", PanelAction.Palette, "主题"),
        Item("random_theme", PanelAction.RandomTheme, "随机主题"),
        Item("traditional_chinese", PanelAction.ToggleTraditionalChinese, "简繁"),
        Item("command_panel", PanelAction.CommandPanel, "命令面板"),
        Item("assistant_panel", PanelAction.AssistantPanel, "AI 助手"),
        Item("voice_plugin", PanelAction.VoicePlugin, "语音插件"),
        Item("kb_screenshot", PanelAction.KbScreenshot, "截屏"),
        Item("schema_settings", PanelAction.SchemaSettings, "方案"),
        Item("performance", PanelAction.Performance, "性能"),
        Item("cut", PanelAction.Cut, "剪切"),
        Item("toggle_split", PanelAction.ToggleSplit, "分体"),
        Item("toggle_floating", PanelAction.ToggleFloating, "悬浮"),
    )

    private val BY_ID: Map<String, Item> = POOL.associateBy { it.id }

    /**
     * JS 工具栏插件入口（F16）：每个插件应用一个中央区候选按钮。
     * room 为中央区剩余槽位数（出厂默认占 5 席，最多再进 4 个插件按钮），
     * 超出部分不进工具栏（目录里仍在，可从设置页运行）。
     */
    fun pluginActions(specs: List<JsPluginCatalog.Spec>, room: Int): List<PanelAction> =
        specs.flatMap { spec ->
            spec.apps.map { app -> PanelAction.JsPluginApp(spec.providerId, app.id) }
        }.take(room.coerceAtLeast(0))

    /**
     * 固定槽（真机 dt37/dt14：键盘上 7 图标、设置列表只有中央
     * 5 项对不上）：首尾菜单/收起不在中央区编辑列表内，设置页
     * 须明示这两槽，7 = 菜单 + 中央项 + 收起。
     */
    val FIXED_SLOT_LABELS: List<String> = listOf("菜单", "收起")

    /** 出厂默认 = 固定五项，顺序不变。 */
    val DEFAULT_IDS: List<String> =
        listOf("emoji", "select_all", "copy", "paste", "clipboard")

    val DEFAULT_ACTIONS: List<PanelAction> = DEFAULT_IDS.map { BY_ID.getValue(it).action }

    /** Imported empty lists intentionally hide the middle buttons. */
    fun actionsFor(ids: List<String>?): List<PanelAction> =
        ids?.distinct()?.take(MAX_ITEMS)?.mapNotNull { BY_ID[it]?.action } ?: DEFAULT_ACTIONS

    fun item(id: String): Item? = BY_ID[id]
}
