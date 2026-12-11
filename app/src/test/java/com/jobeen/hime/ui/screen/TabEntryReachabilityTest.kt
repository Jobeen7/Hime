// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 入口可达性守卫（深审 A 组 P0-1/P0-2 修复）：
 * 目录 22 页每一页都必须在四页签键表或直达键里有入口，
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
        val orphans = catalogPages().map { it.key }
            .filter { it !in reachable && it != "appearance" }
        assertEquals("无入口的目录页：$orphans", emptyList<String>(), orphans)
        assertTrue("appearance 直达行丢失", "theme" in reachable && "fonts" in reachable)
    }

    @Test
    fun everyCatalogRow_pageReachable() {
        val tabKeys = HimeTab.entries.flatMap { pageKeysForTab(it) }.toSet()
        val reachable = tabKeys + tabDirectPages.keys + "appearance"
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
