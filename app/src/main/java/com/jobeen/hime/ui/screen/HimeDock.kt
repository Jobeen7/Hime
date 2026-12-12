// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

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
 * 页签 → 该页签卡里按顺序列出的设置页键。入口总数 26 不变，
 * 只挪分类（2026-12-12 分类合并，出处为参考截图图号）：
 * - 主页（图1）：输入方案／RIME 部署（方案卡按钮直达分段）／键盘皮肤
 * - 设置（图2 顺序）：键盘设置→候选与预测（参考「输入行为」，
 *   按键音与震动在键盘设置页内声音/触感分段，不另设入口）→
 *   键盘字体→工具栏设置→键盘菜单设置→九宫格快捷符号；其后是参考无
 *   对应项的 Hime 独有页：布局／硬件键盘／性能与省电，同属
 *   键盘行为类，挂设置末尾
 * - 文件（图10）：应用文件（文件管理）／方案更新／用户词库
 *   （含同步，参考「网络存储」类）／备份与恢复
 * - 工具（图21）：常用语／剪贴板；其后 Hime 独有：AI 辅助
 *   （命令面板类）／语音输入／语音发 AI／输入统计／键盘内截图
 * - 关于（图25）：外观与主题（主题）／运行日志／第三方组件与许可证
 *
 * 入口可达性由 TabEntryReachabilityTest 守卫（目录每页必有入口、
 * 五页签键表逐字钉死、总数 26）。
 */
fun pageKeysForTab(tab: HimeTab): List<String> = when (tab) {
    HimeTab.HOME -> listOf("schema", "rime", "skin")
    HimeTab.SETTINGS -> listOf(
        "keyboard", "candidates", "fonts", "toolbar", "keyboardMenu",
        "t9_quick_symbols", "layout_editor", "hardware_keyboard", "performance",
    )
    HimeTab.FILES -> listOf("files", "scheme_update", "userdict", "backup")
    HimeTab.TOOLS -> listOf(
        "phrase", "clipboard", "ai", "voice", "voice_ai", "stats", "kb_screenshot",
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
 * 页签直达键的行数据：这 6 键不在目录页集（目录保持 22 父页
 * 口径，守门测试钉死），只在页签卡里出现。分组与所在页签一致。
 * 原 diag_export/reset 两行从未渲染（不在任何页签键表），
 * 2026-12-12 分类合并时删除；功能真入口在关于页签页内行。
 */
val tabDirectPages: Map<String, CatalogPage> = listOf(
    CatalogPage("fonts", com.jobeen.hime.R.string.keyboard_fonts, com.jobeen.hime.R.string.row_sub_fonts, MainSettingGroup.SETTINGS, Icons.Outlined.TextFormat),
    CatalogPage("scheme_update", com.jobeen.hime.R.string.schema_update_title, com.jobeen.hime.R.string.row_sub_scheme_update, MainSettingGroup.FILES, Icons.Outlined.Download),
    CatalogPage("rime", com.jobeen.hime.R.string.rime_title, com.jobeen.hime.R.string.row_sub_rime, MainSettingGroup.HOME, Icons.Outlined.Settings),
    CatalogPage("theme", com.jobeen.hime.R.string.about_theme_entry, com.jobeen.hime.R.string.theme_subtitle, MainSettingGroup.ABOUT, Icons.Outlined.DarkMode),
    CatalogPage("logs", com.jobeen.hime.R.string.app_logs, null, MainSettingGroup.ABOUT, Icons.Outlined.Article),
    CatalogPage("licenses", com.jobeen.hime.R.string.licenses_index, null, MainSettingGroup.ABOUT, Icons.Outlined.Gavel),
).associateBy { it.key }
