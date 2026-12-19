// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R

/**
 * 主页页签：按参考截图五页签（主页／设置／文件／工具／关于，
 * 图1-25 底栏同序）。2026-12-12 分类合并：原四页签把键盘类
 * 设置全挤在主页、常用语/剪贴板挂在文件，与参考分类对不上；
 * 现在设置独立成签（图2），主页只留方案与皮肤（图1），
 * 常用语/剪贴板归工具（图21），备份/文件/词库归文件（图10）。
 *
 * 每个页签＝一张卡＝直接列出该类的设置页入口（见 [pageKeysForTab]），
 * 页签页上不再有分组标题，也不再有「组页」这一层中间页。
 */
enum class HimeTab(val icon: ImageVector) {
    HOME(Icons.Filled.Home),
    SETTINGS(Icons.Filled.Settings),
    FILES(Icons.Filled.Folder),
    TOOLS(Icons.Filled.Build),
    ABOUT(Icons.Filled.Info),
}

/**
 * 页签 → 该页签卡里按顺序列出的设置页键。入口总数 23，
 * 只挪分类（2026-12-12 分类合并，出处为参考截图图号）：
 * - 主页（图1）：输入方案／RIME 部署（方案卡按钮直达分段）／键盘皮肤
 * - 设置（图2 顺序）：键盘设置→候选与预测（参考「输入行为」，
 *   按键音与震动在键盘设置页内声音/触感分段，不另设入口）→
 *   键盘字体→工具栏设置→键盘菜单设置；其后是参考无
 *   对应项的 Hime 独有页：布局，同属
 *   键盘行为类，挂设置末尾
 * - 文件（图10）：应用文件（文件管理）／方案更新／用户词库
 *   （含同步，参考「网络存储」类）／备份与恢复
 * - 工具（图21）：常用语／剪贴板；其后 Hime 独有：AI 辅助
 *   （命令面板类）／语音输入／语音发 AI／输入统计／键盘内截图
 * - 关于（图25）：外观与主题（主题）／运行日志／第三方组件与许可证
 *
 * 入口可达性由 TabEntryReachabilityTest 守卫（目录每页必有入口、
 * 五页签键表逐字钉死、总数 23）。
 */
fun pageKeysForTab(tab: HimeTab): List<String> = when (tab) {
    HimeTab.HOME -> listOf("schema", "rime", "skin")
    HimeTab.SETTINGS -> listOf(
        "keyboard", "candidates", "fonts", "toolbar", "keyboardMenu",
        "layout_editor",
    )
    HimeTab.FILES -> listOf(
        "files", "wifi_transfer", "net_storage", "scheme_update",
        "leveldb", "backup", "file_cleanup", "userdict",
    )
    HimeTab.TOOLS -> listOf(
        "phrase", "clipboard", "script", "command_panel",
        "ai", "voice", "voice_ai", "stats", "kb_screenshot",
    )
    // 关于页签不走列表渲染（AboutTabContent 整页）：键表只列经
    // rowClicks 打开的三行；诊断导出／重置是页内行、about 即页签本身，
    // 写进键表是从未渲染的假入口（复查组 C）。
    HimeTab.ABOUT -> listOf("theme", "logs", "licenses")
}

data class SettingsCategory(
    val key: String,
    val titleRes: Int,
    val subtitleRes: Int,
    val icon: ImageVector,
    val entries: List<SettingsDestination>,
)

data class SettingsDestination(
    val key: String,
    val titleRes: Int,
    val icon: ImageVector,
    val subtitleRes: Int? = null,
)

/** The settings landing screen follows the eight task groups in the approved IA. */
fun settingsCategories(): List<SettingsCategory> = listOf(
    SettingsCategory("scheme_engine", R.string.settings_scheme_engine, R.string.settings_scheme_engine_desc, Icons.Outlined.LibraryBooks,
        listOf(SettingsDestination("schema", R.string.schema_settings, Icons.Outlined.LibraryBooks, subtitleRes = R.string.entry_schema_desc), SettingsDestination("rime", R.string.rime_title, Icons.Outlined.Settings, subtitleRes = R.string.entry_rime_desc), SettingsDestination("scheme_update", R.string.schema_update_title, Icons.Outlined.Download, subtitleRes = R.string.entry_scheme_update_desc), SettingsDestination("language_learning", R.string.language_learning_title, Icons.Outlined.TextFields, subtitleRes = R.string.entry_language_learning_desc))),
    SettingsCategory("keyboard", R.string.settings_keyboard, R.string.settings_keyboard_desc, Icons.Outlined.Tune,
        listOf(SettingsDestination("keyboard", R.string.keyboard_settings, Icons.Outlined.Tune, subtitleRes = R.string.settings_keyboard_entry_desc), SettingsDestination("layout_editor", R.string.layout_editor_title, Icons.Outlined.Dashboard, subtitleRes = R.string.entry_layout_editor_desc), SettingsDestination("kb_screenshot", R.string.kb_screenshot_title, Icons.Outlined.PhotoCamera, subtitleRes = R.string.entry_kb_screenshot_desc))),
    SettingsCategory("candidates", R.string.settings_candidates, R.string.settings_candidates_desc, Icons.Outlined.Spellcheck,
        listOf(
            SettingsDestination("candidates", R.string.prediction_candidates, Icons.Outlined.Spellcheck, subtitleRes = R.string.entry_candidates_desc),
            SettingsDestination("smart_prediction", R.string.smart_prediction_title, Icons.Outlined.AutoAwesome, subtitleRes = R.string.entry_smart_prediction_desc),
            SettingsDestination("smart_learning", R.string.smart_learning_title, Icons.Outlined.LibraryBooks, subtitleRes = R.string.entry_smart_learning_desc),
            SettingsDestination("contacts", R.string.contacts_title, Icons.Outlined.TextFields, subtitleRes = R.string.entry_contacts_desc),
            SettingsDestination("neural_rerank", R.string.neural_rerank_title, Icons.Outlined.AutoAwesome, subtitleRes = R.string.entry_neural_rerank_desc),
        )),
    SettingsCategory("appearance", R.string.settings_appearance, R.string.settings_appearance_desc, Icons.Outlined.DarkMode,
        listOf(SettingsDestination("skin", R.string.keyboard_theme, Icons.Outlined.TextFormat, subtitleRes = R.string.entry_skin_desc), SettingsDestination("theme", R.string.about_theme_entry, Icons.Outlined.DarkMode, subtitleRes = R.string.entry_theme_desc), SettingsDestination("fonts", R.string.keyboard_fonts, Icons.Outlined.TextFormat, subtitleRes = R.string.settings_fonts_entry_desc))),
    SettingsCategory("toolbar", R.string.settings_toolbar, R.string.settings_toolbar_desc, Icons.Outlined.GridView,
        listOf(SettingsDestination("toolbar", R.string.toolbar_title, Icons.Outlined.GridView, subtitleRes = R.string.settings_toolbar_entry_desc), SettingsDestination("js_toolbar_plugins", R.string.js_plugins_title, Icons.Outlined.GridView, subtitleRes = R.string.entry_js_toolbar_plugins_desc), SettingsDestination("keyboardMenu", R.string.keyboard_menu_title, Icons.Outlined.Menu, subtitleRes = R.string.settings_menu_entry_desc), SettingsDestination("symbol_bar_number", R.string.symbol_bar_number_title, Icons.Outlined.Tune, subtitleRes = R.string.entry_symbol_bar_number_desc), SettingsDestination("symbol_bar_t9", R.string.symbol_bar_t9_title, Icons.Outlined.Tune, subtitleRes = R.string.entry_symbol_bar_t9_desc))),
    SettingsCategory("voice_ai", R.string.settings_voice_ai, R.string.settings_voice_ai_desc, Icons.Outlined.AutoAwesome,
        listOf(SettingsDestination("voice", R.string.voice_settings, Icons.Outlined.VolumeUp, subtitleRes = R.string.entry_voice_desc), SettingsDestination("voice_ai", R.string.voice_ai_title, Icons.Outlined.RecordVoiceOver, subtitleRes = R.string.entry_voice_ai_desc), SettingsDestination("ai", R.string.ai_title, Icons.Outlined.AutoAwesome, subtitleRes = R.string.entry_ai_desc), SettingsDestination("ai_theme_assistant", R.string.ai_theme_assistant_title, Icons.Outlined.AutoAwesome, subtitleRes = R.string.entry_ai_theme_assistant_desc))),
    SettingsCategory("data_sync", R.string.settings_data_sync, R.string.settings_data_sync_desc, Icons.Outlined.CloudUpload,
        listOf(SettingsDestination("userdict", R.string.catalog_dict_title, Icons.Outlined.LibraryBooks, subtitleRes = R.string.entry_userdict_desc), SettingsDestination("phrase", R.string.phrase_title, Icons.Outlined.TextFields, subtitleRes = R.string.entry_phrase_desc), SettingsDestination("clipboard", R.string.clipboard_manager, Icons.Outlined.ContentPaste, subtitleRes = R.string.entry_clipboard_desc), SettingsDestination("clipboard_sync", R.string.clipboard_sync_title, Icons.Outlined.CloudUpload, subtitleRes = R.string.entry_clipboard_sync_desc), SettingsDestination("backup", R.string.backup_restore, Icons.Outlined.CloudUpload, subtitleRes = R.string.entry_backup_desc), SettingsDestination("files", R.string.schema_files, Icons.Outlined.Folder, subtitleRes = R.string.entry_files_desc))),
    SettingsCategory("advanced", R.string.settings_advanced, R.string.settings_advanced_desc, Icons.Outlined.Settings,
        listOf(SettingsDestination("stats", R.string.input_stats_title, Icons.Outlined.BarChart, subtitleRes = R.string.entry_stats_desc), SettingsDestination("external_dir", R.string.external_rime_dir_title, Icons.Outlined.Folder, subtitleRes = R.string.entry_external_dir_desc), SettingsDestination("logs", R.string.app_logs, Icons.Outlined.Article, subtitleRes = R.string.entry_logs_desc), SettingsDestination("licenses", R.string.licenses_index, Icons.Outlined.Gavel, subtitleRes = R.string.entry_licenses_desc), SettingsDestination("about", R.string.about_us, Icons.Outlined.Info, subtitleRes = R.string.entry_about_desc))),
)

/** The reference settings hub has a single symbol-bar entry, then two editable keyboards. */
fun symbolBarSettingsCategory(): SettingsCategory = SettingsCategory(
    key = "symbol_bars",
    titleRes = R.string.settings_symbols,
    subtitleRes = R.string.settings_symbols_desc,
    icon = Icons.Outlined.TextFields,
    entries = listOf(
        SettingsDestination("symbol_bar_t9", R.string.symbol_bar_t9_title, Icons.Outlined.TextFields, subtitleRes = R.string.entry_symbol_bar_t9_desc),
        SettingsDestination("symbol_bar_number", R.string.symbol_bar_number_title, Icons.Outlined.Tune, subtitleRes = R.string.entry_symbol_bar_number_desc),
    ),
)

fun settingsCategoryTitleResForPage(key: String): Int? = when (key) {
    "schema", "rime", "scheme_update", "language_learning" -> R.string.settings_scheme_engine
    "keyboard", "keyboard_extra", "input_behavior", "sound_haptics", "layout_editor", "kb_screenshot" -> R.string.settings_keyboard
    "candidates", "smart_prediction", "smart_learning", "contacts", "neural_rerank" -> R.string.settings_candidates
    "skin", "theme", "appearance", "fonts" -> R.string.settings_appearance
    "toolbar", "keyboardMenu", "symbol_bar_number", "symbol_bar_t9", "js_toolbar_plugins" -> R.string.settings_toolbar
    "ai", "assistant", "ai_theme_assistant", "voice", "voice_ai" -> R.string.settings_voice_ai
    "userdict", "dict_manage", "poetry", "phrase", "clipboard", "clipboard_sync", "backup", "files" -> R.string.settings_data_sync
    "stats", "external_dir", "about", "logs", "licenses" -> R.string.settings_advanced
    else -> null
}

/**
 * 底部玻璃页签栏 —— **直接调用 Jime 的 `LiquidPrismDock`**（调用点在 `ImeActivity`）。
 *
 * 2026-12-10：不再自己画玻璃。Hime 原先那套（chrome 玻璃条 + 每项一块
 * `onSurface 8%` 的静态色块）和 Jime 差着两代：Jime 1.1.21.18 的底栏是
 * RuntimeShader 采样的液态玻璃条 + 一枚会滑动／可拖拽的透镜胶囊，
 * 参数全在 `DockLens` 里（bar 62dp、pad 4dp、lens 54dp、图标 28dp…）。
 * 与其照着截图凑，不如把这套代码整段搬过来 —— 现在
 * `LiquidPrismDock.kt` / `PrismDockGlass.kt` / `PrismFlGlassShader.kt` /
 * `PrismGlassTokens.kt` / `PrismMotion.kt` / `DockLens.kt` 都是从
 * jime 1.1.21.18（versionCode 249）原样拷进来的，只改了包名。
 *
 * 2026-12-11：原文件里的 `HimeDock` 组合函数与 `FallbackDock` 兜底条已删 ——
 * `ImeActivity` 一直是直接调 `LiquidPrismDock`，这两个函数没有调用方；
 * 留着只会让人以为还有第二条底栏实现要同步维护。
 * 本文件现在只剩 Hime 自己的三件「数据」：页签枚举、页签→页的键表、页签文案。
 */
/** 底栏页签文案：与参考截图五页签逐字一致（图1-25 底栏）。 */
fun himeDockLabels(): Map<HimeTab, String> = mapOf(
    HimeTab.HOME to "主页",
    HimeTab.SETTINGS to "设置",
    HimeTab.FILES to "文件",
    HimeTab.TOOLS to "工具",
    HimeTab.ABOUT to "关于",
)

/**
 * 底栏页签点击的「就地」接管：宿主自己还在同一个 Activity 里（例如
 * 皮肤库页由 MainActivity 直接承托），点页签不该再起一个 MainActivity、
 * 更不能把宿主 finish 掉。宿主提供这个回调即可接管。
 */
val LocalDockTabSelect = staticCompositionLocalOf<((HimeTab) -> Unit)?> { null }

/** 底栏占位高度：悬浮 21 + 62 + 21＝104，停靠 62。内容列表按它留底部安全区。 */
val SettingsDockReserve = 104.dp

/**
 * 页签直达键的行数据：这 6 键不在目录页集（目录现有 21 个页面键
 * 口径，守门测试钉死），只在页签卡里出现。分组与所在页签一致。
 * 原 diag_export/reset 两行从未渲染（不在任何页签键表），
 * 2026-12-12 分类合并时删除；功能真入口在关于页签页内行。
 */
val tabDirectPages: Map<String, CatalogPage> = listOf(
    CatalogPage("fonts", com.jobeen.hime.R.string.keyboard_fonts, R.string.settings_fonts_entry_desc, MainSettingGroup.SETTINGS, Icons.Outlined.TextFormat),
    CatalogPage("scheme_update", com.jobeen.hime.R.string.schema_update_title, R.string.entry_scheme_update_desc, MainSettingGroup.FILES, Icons.Outlined.Download),
    CatalogPage("rime", com.jobeen.hime.R.string.rime_title, R.string.entry_rime_desc, MainSettingGroup.HOME, Icons.Outlined.Settings),
    CatalogPage("theme", com.jobeen.hime.R.string.about_theme_entry, R.string.entry_theme_desc, MainSettingGroup.ABOUT, Icons.Outlined.DarkMode),
    CatalogPage("logs", com.jobeen.hime.R.string.app_logs, R.string.entry_logs_desc, MainSettingGroup.ABOUT, Icons.Outlined.Article),
    CatalogPage("licenses", com.jobeen.hime.R.string.licenses_index, R.string.entry_licenses_desc, MainSettingGroup.ABOUT, Icons.Outlined.Gavel),
    // 文件页的外部皮肤对齐条目（2026-12-20）：Wi-Fi 文件传输 / 网络存储 / LevelDB / 文件清理。
    CatalogPage("wifi_transfer", R.string.wifi_transfer_title, R.string.entry_wifi_transfer_desc, MainSettingGroup.FILES, Icons.Outlined.Wifi),
    CatalogPage("net_storage", R.string.net_storage_title, R.string.entry_net_storage_desc, MainSettingGroup.FILES, Icons.Outlined.Cloud),
    CatalogPage("leveldb", R.string.leveldb_title, R.string.entry_leveldb_desc, MainSettingGroup.FILES, Icons.Outlined.Storage),
    CatalogPage("file_cleanup", R.string.file_cleanup_title, R.string.entry_file_cleanup_desc, MainSettingGroup.FILES, Icons.Outlined.CleaningServices),
    // 工具页的外部皮肤对齐条目（2026-12-20）：脚本 / 命令面板。
    CatalogPage("script", R.string.script_manager_title, R.string.entry_script_desc, MainSettingGroup.TOOLS, Icons.Outlined.Code),
    CatalogPage("command_panel", R.string.command_panel_title, R.string.entry_command_panel_desc, MainSettingGroup.TOOLS, Icons.Outlined.Terminal),
).associateBy { it.key }
