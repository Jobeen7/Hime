// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 入口可达性守卫（深审 A 组 P0-1/P0-2 修复）：
 * 目录 21 页每一页都必须在五页签键表、设置首页直达键或页签直达键里有入口，
 * 137 行目录的每一行所属页都必须可达；初始化/向导页不挂底栏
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
        val landingKeys = setOf("input_behavior", "sound_haptics", "keyboard_extra")
        val reachable = tabKeys + tabDirectPages.keys + landingKeys
        val main = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt")
        for (key in landingKeys) {
            assertTrue("设置首页丢失 $key 直达入口", "\"$key\" to" in main)
        }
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
        // 按图2（键盘设置→候选→键盘字体→工具栏→键盘菜单→九宫格快捷符号），
        // 常用语/剪贴板归工具（图21），备份/文件/词库归文件（图10）。
        assertEquals(
            listOf(HimeTab.HOME, HimeTab.SETTINGS, HimeTab.FILES, HimeTab.TOOLS, HimeTab.ABOUT),
            HimeTab.entries.toList(),
        )
        assertEquals(listOf("schema", "rime", "skin"), pageKeysForTab(HimeTab.HOME))
        assertEquals(
            listOf(
                "keyboard", "candidates", "appearance", "fonts", "toolbar", "keyboardMenu",
                "layout_editor",
            ),
            pageKeysForTab(HimeTab.SETTINGS),
        )
        assertEquals(
            listOf(
                "files", "scheme_update",
                "leveldb", "backup", "file_cleanup", "userdict",
            ),
            pageKeysForTab(HimeTab.FILES),
        )
        assertEquals(
            listOf(
                "phrase", "clipboard", "script",
                "ai", "voice", "voice_ai", "stats", "kb_screenshot",
            ),
            pageKeysForTab(HimeTab.TOOLS),
        )
        // 页签键总数 27：基线 28，9973f37 删 net_storage/command_panel
        // 两占位键（－2，当时漏改总数），aa03d05 SETTINGS 补 appearance
        // （＋1）；3＋7＋6＋8＋3＝27。旧断言 29 是在过期 28 上再加一。
        assertEquals(27, HimeTab.entries.flatMap { pageKeysForTab(it) }.size)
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
        // 21 页＋137 行逐条唯一：页键、页标题、行标题、(行标题,所属页)
        // 任一重复都是同功能多入口或搜索结果两条同名。
        val pages = catalogPages()
        assertEquals(pages.size, pages.map { it.key }.toSet().size)
        assertEquals(pages.size, pages.map { it.titleRes }.toSet().size)
        val rows = catalogRows()
        assertEquals(136, rows.size)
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
        val appearance = sourceText(base + "AppearanceScreen.kt")
        assertTrue(
            "键盘字体页顶栏须为 keyboard_fonts",
            appearance.contains("R.string.keyboard_fonts"),
        )
        assertTrue("应用外观分类未删", !appearance.contains("AppearanceCategory.APP"))
        assertTrue("外观编辑分类未删", !appearance.contains("AppearanceCategory.EDITOR"))
        val themePage = sourceText(base + "HimeThemeScreen.kt")
        assertTrue("更多外观标题未删", !themePage.contains("appearance_more_group"))
        assertTrue("桌面图标未移入外观与主题页", themePage.contains("R.string.launcher_icon_title"))
        assertTrue("外观编辑入口未删", !themePage.contains("appearance_editor"))
    }

    @Test
    fun deadRowClick_appearanceEditorRemoved() {
        // 外观编辑已整删：无 rowClick、无回调、主题页无入口。
        val main = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt",
        )
        assertTrue("死入口 appearance_editor rowClick 未删", !main.contains("\"appearance_editor\" to"))
        assertTrue("死回调 onOpenAppearanceEditor 未删", !main.contains("onOpenAppearanceEditor"))
        val theme = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/screen/HimeThemeScreen.kt",
        )
        assertTrue("外观编辑入口未删", !theme.contains("appearance_editor"))
    }

    @Test
    fun everyCatalogRow_pageReachable() {
        val tabKeys = HimeTab.entries.flatMap { pageKeysForTab(it) }.toSet()
        val reachable = tabKeys + tabDirectPages.keys + "appearance" + "about" + setOf("input_behavior", "sound_haptics", "keyboard_extra", "symbol_bar_number", "symbol_bar_t9")
        val rows = catalogRows()
        assertEquals(136, rows.size)
        val orphans = rows.map { parentPageKey(it.pageKey) }
            .filter { it !in reachable }.distinct()
        assertEquals("136 行中所属页无入口：$orphans", emptyList<String>(), orphans)
    }

    @Test
    fun tabKeys_noDuplicates() {
        val all = HimeTab.entries.flatMap { pageKeysForTab(it) }
        assertEquals(all.size, all.toSet().size)
    }

    @Test
    fun t9QuickSymbols_removed_symbolBarEntryKept() {
        // 九宫格快捷符号设置项已删：目录、页签键表、目录行里都不再
        // 出现该页键；左侧符号栏设置入口保留在键盘设置页内行，
        // 左竖栏“自定义”入口直达其宿主页。
        assertTrue(catalogPages().none { it.key == "t9_quick_symbols" })
        assertTrue(catalogRows().none { it.pageKey == "t9_quick_symbols" })
        assertEquals(
            0,
            HimeTab.entries.flatMap { pageKeysForTab(it) }.count { it == "t9_quick_symbols" },
        )
        val activity = sourceText(
            "app/src/main/java/com/jobeen/hime/ui/SymbolBarSettingsActivity.kt",
        )
        assertTrue(activity.contains("SymbolBarSettingsScreen"))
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
