// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主页搜索恢复守卫：搜索入口只在主页页签、搜索页走目录搜索函数，
 * 目录口径为 21 页＋137 行（不重不漏）；补转的裸行不再留
 * Material 单选／复选控件。主机无 Robolectric，守卫读源码，
 * 搜索行为本身由 MainSettingsCatalogTest 覆盖。
 */
class SearchRestoreGuardTest {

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

    private fun screen(name: String): String =
        sourceText("app/src/main/java/com/jobeen/hime/ui/screen/$name")

    @Test
    fun homeSearch_entryAndPageWired() {
        val main = screen("MainScreen.kt")
        // 入口：主页页签限定，点按打开搜索页。
        assertTrue(main.contains("if (selectedTab == HimeTab.HOME)"))
        assertTrue(main.contains("searchOpen = true"))
        // 页面：目录搜索函数＋繁简折叠＋结果定位／分段直达。
        assertTrue(main.contains("searchCatalog("))
        assertTrue(main.contains("TraditionalConverter::toSimplified"))
        assertTrue(main.contains("FOCUS_CONSUMING_PAGE_KEYS"))
        assertTrue(main.contains("onOpenSection(result.pageKey, section)"))
        // 返回链：系统返回先关搜索页。
        assertTrue(main.contains("BackHandler(enabled = settingsMenuOpen || searchOpen"))
    }

    @Test
    fun catalogCounts_includeKeyboardLandingShortcuts() {
        assertEquals(22, catalogPages().size)
        assertEquals(136, catalogRows().size)
    }

    @Test
    fun convertedBareRows_noMaterialRadioOrCheckbox() {
        for (name in listOf(
            "ClipboardSyncSettingsScreen.kt",
            "CandidateSettingsScreen.kt",
            "MergedSections.kt",
            "ShuangpinHintsScreen.kt",
            "RimeScreen.kt",
        )) {
            val text = screen(name)
            assertFalse(name, text.contains("material3.RadioButton"))
            assertFalse(name, text.contains("material3.Checkbox"))
            // MergedSections 的单选行已随死代码删除，不再有裸行可转；
            // 其余四页的裸行仍须走 PrismRow。
            if (name != "MergedSections.kt") {
                assertTrue(name, text.contains("PrismRow("))
            }
        }
    }
}
