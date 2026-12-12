// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 入口可达性守卫（深审 A 组 P0-1/P0-2 修复）：
 * 目录 22 页每一页都必须在五页签键表或直达键里有入口，
 * 162 行目录的每一行所属页都必须可达；初始化/向导页不挂底栏
 * （for-result 页点底栏 finish 会让主页收到 CANCELED 自关）。
 */
class TabEntryReachabilityTest {

    private fun sourceText(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("找不到 $relative")
    }

    @Test
    fun everyCatalogPage_hasTabEntry() {
        val tabKeys = HimeTab.entries.flatMap { pageKeysForTab(it) }.toSet()
        val reachable = tabKeys + tabDirectPages.keys
        // appearance 页的入口是关于页签的 theme/fonts 直达行
        // （AppearanceActivity 带分类 extra 直达），不单独占行。
        // about 页本身就是关于页签（AboutTabContent 整页渲染，
        // 诊断导出／重置是页内行），不单独占行、不进页签键表；
        // 此前键表里写了 diag_export/reset/about 三个从未渲染的
        // 键，守卫被假入口骗过（复查组 C）。
        val orphans = catalogPages().map { it.key }
            .filter { it !in reachable && it != "appearance" && it != "about" }
        assertEquals("无入口的目录页：$orphans", emptyList<String>(), orphans)
        assertTrue("appearance 直达行丢失", "theme" in reachable && "fonts" in reachable)
        val aboutTab = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/AboutTabContent.kt",
        )
        assertTrue("关于页签须页内渲染诊断导出行", aboutTab.contains("R.string.about_diag_export"))
        assertTrue("关于页签须页内渲染重置行", aboutTab.contains("R.string.about_reset"))
    }

    @Test
    fun fiveTabs_referenceOrderAndKeys() {
        // 分类合并（2026-12-12）：页签按参考截图五页签
        // 主页／设置／文件／工具／关于（图1-25 底栏）；设置页顺序
        // 按图2（键盘设置→候选→键盘字体→工具栏→键盘菜单→符号栏），
        // 常用语/剪贴板归工具（图21），备份/文件/词库归文件（图10）。
        assertEquals(
            listOf(HimeTab.HOME, HimeTab.SETTINGS, HimeTab.FILES, HimeTab.TOOLS, HimeTab.ABOUT),
            HimeTab.entries.toList(),
        )
        assertEquals(listOf("schema", "rime", "skin"), pageKeysForTab(HimeTab.HOME))
        assertEquals(
            listOf(
                "keyboard", "candidates", "fonts", "toolbar", "keyboardMenu",
                "symbol_bar", "layout_editor", "hardware_keyboard", "performance",
            ),
            pageKeysForTab(HimeTab.SETTINGS),
        )
        assertEquals(
            listOf("files", "scheme_update", "userdict", "backup"),
            pageKeysForTab(HimeTab.FILES),
        )
        assertEquals(
            listOf("phrase", "clipboard", "ai", "voice", "voice_ai", "stats", "kb_screenshot"),
            pageKeysForTab(HimeTab.TOOLS),
        )
        // 页签键总数不变：26，只挪分类不删入口。
        assertEquals(26, HimeTab.entries.flatMap { pageKeysForTab(it) }.size)
    }

    @Test
    fun deadDirectEntries_diagExportAndResetRemoved() {
        // diag_export/reset 直达行从未渲染（不在任何页签键表），
        // 功能真入口在关于页签页内行；死定义须删、防假入口骗守卫。
        assertTrue("diag_export" !in tabDirectPages)
        assertTrue("reset" !in tabDirectPages)
        val main = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt",
        )
        assertTrue("死入口 diag_export rowClick 未删", !main.contains("\"diag_export\" to"))
        assertTrue("死入口 reset rowClick 未删", !main.contains("\"reset\" to"))
        // 死组页层：openGroup 从无置非空处，整层须删。
        assertTrue("死组页 openGroup 未删", !main.contains("openGroup"))
    }

    @Test
    fun aboutTabKeys_onlyRenderedEntries() {
        // 关于页签不走 visiblePages 列表渲染（AboutTabContent 硬编码
        // hero＋设置卡），键表只许列真正经 rowClicks 打开的三行；
        // 多写的键点了不存在、还会让可达性守卫误报已覆盖。
        assertEquals(
            listOf("theme", "logs", "licenses"),
            pageKeysForTab(HimeTab.ABOUT),
        )
    }

    @Test
    fun catalogEntries_uniqueKeysAndTitles() {
        // 22 页＋162 行逐条唯一：页键、页标题、行标题、(行标题,所属页)
        // 任一重复都是同功能多入口或搜索结果两条同名。
        val pages = catalogPages()
        assertEquals(pages.size, pages.map { it.key }.toSet().size)
        assertEquals(pages.size, pages.map { it.titleRes }.toSet().size)
        val rows = catalogRows()
        assertEquals(162, rows.size)
        assertEquals(rows.size, rows.map { it.titleRes }.toSet().size)
        assertEquals(rows.size, rows.map { it.titleRes to it.pageKey }.toSet().size)
        // 页签直达行与目录页不许同键（同键两处定义、标题各写一份）。
        assertTrue(
            "页签直达键与目录页键重叠",
            tabDirectPages.keys.intersect(pages.map { it.key }.toSet()).isEmpty(),
        )
    }

    @Test
    fun entryTitles_matchTargetPageTitles() {
        // 入口标题＝目标页顶栏标题（同一字符串资源），不许入口叫
        // 「备份与恢复」、进页叫「备份与还原」这类对不上。
        val base = "app/src/main/java/com/jobeen/hime/ui/screen/"
        val backup = sourceText(base + "BackupScreen.kt")
        assertTrue(
            "备份页顶栏须与入口同名 backup_restore",
            backup.contains("title = stringResource(R.string.backup_restore)"),
        )
        val theme = sourceText(base + "HimeThemeScreen.kt")
        assertTrue(
            "外观与主题页顶栏须与入口同名 about_theme_entry",
            theme.contains("title = stringResource(R.string.about_theme_entry)"),
        )
        val about = sourceText(base + "AboutScreen.kt")
        assertTrue(
            "关于页内主题行须与目标页同名 about_theme_entry",
            about.contains("title = stringResource(R.string.about_theme_entry)"),
        )
        // 外观三分类直达（键盘字体／应用外观／外观编辑）顶栏随分类走，
        // 不许三入口进页全叫「外观」。
        val appearance = sourceText(base + "AppearanceScreen.kt")
        assertTrue(
            "键盘字体直达顶栏须为 keyboard_fonts",
            appearance.contains("AppearanceCategory.FONTS -> R.string.keyboard_fonts"),
        )
        assertTrue(
            "应用外观直达顶栏须为 app_appearance",
            appearance.contains("AppearanceCategory.APP -> R.string.app_appearance"),
        )
        assertTrue(
            "外观编辑直达顶栏须为 appearance_editor_title",
            appearance.contains("AppearanceCategory.EDITOR -> R.string.appearance_editor_title"),
        )
    }

    @Test
    fun deadRowClick_appearanceEditorRemoved() {
        // appearance_editor 的 rowClick 无任何调用方：不在页签键表、
        // 不在深链键表、目录行也不指它（外观编辑真入口在
        // HimeThemeScreen 行内直达 AppearanceActivity editor 分类）。
        val main = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt",
        )
        assertTrue("死入口 appearance_editor rowClick 未删", !main.contains("\"appearance_editor\" to"))
        assertTrue("死回调 onOpenAppearanceEditor 未删", !main.contains("onOpenAppearanceEditor"))
        val theme = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/HimeThemeScreen.kt",
        )
        assertTrue("外观编辑真入口被误删", theme.contains("EXTRA_CATEGORY, \"editor\""))
    }

    @Test
    fun everyCatalogRow_pageReachable() {
        val tabKeys = HimeTab.entries.flatMap { pageKeysForTab(it) }.toSet()
        val reachable = tabKeys + tabDirectPages.keys + "appearance" + "about"
        val rows = catalogRows()
        assertEquals(162, rows.size)
        val orphans = rows.map { parentPageKey(it.pageKey) }
            .filter { it !in reachable }.distinct()
        assertEquals("162 行中所属页无入口：$orphans", emptyList<String>(), orphans)
    }

    @Test
    fun tabKeys_noDuplicates() {
        val all = HimeTab.entries.flatMap { pageKeysForTab(it) }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun symbolBarCategory_twoItemsOnly() {
        // 符号栏分类含两项（2026-12-12 定）：符号栏＋九宫格快捷符号，
        // 父页两行各一份、子页各一处渲染，设置页签只列父页键一次。
        val activity = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/SymbolBarSettingsActivity.kt",
        )
        // 父页顶栏标题＋符号栏行标题同资源，共两处。
        assertEquals(2, activity.split("R.string.symbol_bar_title").size - 1)
        assertEquals(1, activity.split("R.string.t9_quick_symbols_title").size - 1)
        assertTrue(activity.contains("\"symbol_bar\" -> SymbolBarSettingsScreen"))
        assertTrue(activity.contains("\"t9_quick_symbols\" -> T9QuickSymbolsScreen"))
        assertEquals("symbol_bar", parentPageKey("t9_quick_symbols"))
        assertEquals(
            1,
            HimeTab.entries.flatMap { pageKeysForTab(it) }.count { it == "symbol_bar" },
        )
        assertTrue(
            "九宫格快捷符号不许另占页签行",
            HimeTab.entries.flatMap { pageKeysForTab(it) }.none { it == "t9_quick_symbols" },
        )
    }

    @Test
    fun initAndSetup_noDock() {
        val base = "app/src/main/java/com/jobeen/hime/ui/"
        val ime = sourceText(base + "ImeActivity.kt")
        assertTrue("ImeActivity 须有 showDock 开关", ime.contains("open val showDock"))
        assertTrue("底栏须受 showDock 门控", ime.contains("if (showDock)"))
        for (name in listOf("InitActivity.kt", "SetupActivity.kt")) {
            val text = sourceText(base + name)
            assertTrue("$name 须覆写 showDock=false", text.contains("override val showDock = false"))
        }
    }
}
