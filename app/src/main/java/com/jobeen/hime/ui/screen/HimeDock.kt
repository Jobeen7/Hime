// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * 主页页签：照抄 Jime 的四个（主页／文件／工具／关于），名称、顺序、图标
 * 一一对应。原先 Hime 自定义的五页签（多出「输入」「键盘」）已废：
 * Jime 把输入与键盘都放在「主页」一张卡里，多出来的两页会把同一批设置
 * 拆成三处，用户要在三个页签之间找同一个功能。
 *
 * 每个页签＝一张卡＝直接列出该类的设置页入口（见 [pageKeysForTab]），
 * 页签页上不再有分组标题，也不再有「组页」这一层中间页 —— Jime 的
 * 主页就是 5 行设置项，点哪行进哪页。
 */
enum class HimeTab(val icon: ImageVector) {
    HOME(Icons.Filled.Home),
    FILES(Icons.Filled.Folder),
    TOOLS(Icons.Filled.Build),
    ABOUT(Icons.Filled.Info),
}

/**
 * 页签 → 该页签卡里按顺序列出的设置页键。
 *
 * 分配依据＝Jime 实测的四个页签内容：
 * - 主页：输入方案／键盘设置／键盘字体／工具栏设置／键盘皮肤（与 Jime 逐行同名）
 * - 文件：方案更新／应用文件／备份与恢复／用户词库／常用语／剪贴板（与 Jime 逐行同名）
 * - 工具：RIME／候选与预测／输入统计／AI 辅助／语音输入（Jime 五项）＋键盘内截图
 * - 关于：外观与主题／外观编辑／关于（Jime 的关于页把主题放在第一行）
 *
 * Hime 比 Jime 多出来的页（键盘菜单、布局编辑、符号栏、硬件键盘、
 * 性能、语音 AI）按 .11 目录分组挂回对应页签：键盘类四页进主页、
 * 性能与语音 AI 进工具。深审 A 组 P0-1 实证：此前只写注释说改挂
 * 页内分类、实际没挂，六页无入口；入口可达性由
 * TabEntryReachabilityTest 守卫（目录每页必有入口）。
 */
fun pageKeysForTab(tab: HimeTab): List<String> = when (tab) {
    HimeTab.HOME -> listOf(
        "schema", "keyboard", "fonts", "toolbar", "skin",
        "keyboardMenu", "layout_editor", "symbol_bar", "hardware_keyboard",
    )
    HimeTab.FILES -> listOf(
        "scheme_update", "files", "backup", "userdict", "phrase", "clipboard",
    )
    HimeTab.TOOLS -> listOf(
        "rime", "candidates", "stats", "ai", "voice", "voice_ai",
        "performance", "kb_screenshot",
    )
    // 关于页签不走列表渲染（AboutTabContent 整页）：键表只列经
    // rowClicks 打开的三行；诊断导出／重置是页内行、about 即页签本身，
    // 写进键表是从未渲染的假入口（复查组 C）。
    HimeTab.ABOUT -> listOf("theme", "logs", "licenses")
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
/** 底栏页签文案：与 Jime 的四个页签逐字一致。 */
fun himeDockLabels(): Map<HimeTab, String> = mapOf(
    HimeTab.HOME to "主页",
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
 * 页签直达键的行数据：这 8 键不在目录页集（目录保持 .11 的 22 父页、
 * 7 组口径，守门测试钉死），只在四页签卡里出现。标题/副标题/图标
 * 照本地模型目录表（MainSettingsCatalog 本地模型版同键行）。
 */
val tabDirectPages: Map<String, CatalogPage> = listOf(
    CatalogPage("fonts", com.jobeen.hime.R.string.keyboard_fonts, com.jobeen.hime.R.string.row_sub_fonts, MainSettingGroup.APPEARANCE, Icons.Outlined.TextFormat),
    CatalogPage("scheme_update", com.jobeen.hime.R.string.schema_update_title, com.jobeen.hime.R.string.row_sub_scheme_update, MainSettingGroup.DATA_BACKUP, Icons.Outlined.Download),
    CatalogPage("rime", com.jobeen.hime.R.string.rime_title, com.jobeen.hime.R.string.row_sub_rime, MainSettingGroup.VOICE_SMART, Icons.Outlined.Settings),
    CatalogPage("theme", com.jobeen.hime.R.string.about_theme_entry, com.jobeen.hime.R.string.theme_subtitle, MainSettingGroup.ADVANCED_ABOUT, Icons.Outlined.DarkMode),
    CatalogPage("logs", com.jobeen.hime.R.string.app_logs, null, MainSettingGroup.ADVANCED_ABOUT, Icons.Outlined.Article),
    CatalogPage("diag_export", com.jobeen.hime.R.string.about_diag_export, null, MainSettingGroup.ADVANCED_ABOUT, Icons.Outlined.FileDownload),
    CatalogPage("licenses", com.jobeen.hime.R.string.licenses_index, null, MainSettingGroup.ADVANCED_ABOUT, Icons.Outlined.Gavel),
    CatalogPage("reset", com.jobeen.hime.R.string.about_reset, null, MainSettingGroup.ADVANCED_ABOUT, Icons.Outlined.RestartAlt),
).associateBy { it.key }
