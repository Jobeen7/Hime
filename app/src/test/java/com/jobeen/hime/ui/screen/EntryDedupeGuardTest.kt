// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 入口去重守门：候选六项/邻键/符号栏/语音双写/重置单入口。 */
class EntryDedupeGuardTest {
    private fun src(path: String): String {
        val candidates = listOf(
            File(path),
            File("app/$path"),
            File("../$path"),
        )
        return candidates.firstOrNull { it.exists() }?.readText()
            ?: error("missing $path")
    }

    private val base = "src/main/java/com/jobeen/hime/ui/screen/"

    @Test
    fun candidateSixAndNeighbor_singleEntry() {
        val candidate = src(base + "CandidateSettingsScreen.kt")
        for (marker in listOf(
            "setShowIndex", "setShowComment", "setInlineInputModeEnabled",
            "setCandidateSpacingDp", "setCandidateScale", "setSwipePagingEnabled",
            "setNeighborCorrectEnabled",
        )) {
            assertFalse("候选页仍双写 $marker", candidate.contains(marker))
        }
        // 保留入口在键盘设置页（50a8640 删候选页双写）：六项 setter 与
        // 序号标题串都在该页；邻键纠错保留在输入行为页。旧断言找的
        // "candidate_show_index" 字面量从不存在（标题串是
        // kb_page_candidate_index），CI 红是断言标记写错、非入口丢失。
        val keyboard = src(base + "KeyboardSettingsScreen.kt")
        for (marker in listOf(
            "setShowIndex", "setShowComment", "setInlineInputModeEnabled",
            "setCandidateSpacingDp", "setCandidateScale", "setSwipePagingEnabled",
            "R.string.kb_page_candidate_index",
        )) {
            assertTrue("键盘设置页丢失保留入口 $marker", keyboard.contains(marker))
        }
        val behavior = src(base + "InputBehaviorScreen.kt")
        assertTrue("输入行为页丢失邻键纠错保留入口", behavior.contains("setNeighborCorrectEnabled"))
    }

    @Test
    fun symbolBar_singleEntry() {
        val dock = src(base + "HimeDock.kt")
        assertEquals(1, Regex("SettingsDestination\\(\"symbol_bar_t9\"").findAll(dock).count())
        assertEquals(1, Regex("SettingsDestination\\(\"symbol_bar_number\"").findAll(dock).count())
        val behavior = src(base + "InputBehaviorScreen.kt")
        assertFalse(behavior.contains("SymbolBarSettingsScreen"))
        val catalog = src(base + "MainSettingsCatalog.kt")
        assertFalse(catalog.contains("\"symbol_bar_t9\""))
        assertFalse(catalog.contains("\"symbol_bar_number\""))
    }

    @Test
    fun voicePreferredOptIn_singleEntry() {
        val cloud = src(base + "CloudVoicePluginsScreen.kt")
        assertFalse(cloud.contains("store.setPreferred"))
        assertFalse(cloud.contains("store.setOptIn"))
    }

    @Test
    fun reset_singleEntryAboutTab() {
        val main = src(base + "MainScreen.kt")
        assertFalse(main.contains("PrismGlassMenuItem(stringResource(R.string.about_reset))"))
        val about = src(base + "AboutScreen.kt")
        assertFalse(about.contains("title = stringResource(R.string.about_reset)"))
        val tab = src(base + "AboutTabContent.kt")
        assertTrue(tab.contains("R.string.about_reset"))
        // resetToInitialState 调用点只许关于页签一处（复测 B/C-4）。
        assertFalse(main.contains("resetToInitialState"))
        assertFalse(about.contains("resetToInitialState"))
        assertTrue(tab.contains("AppReset.resetToInitialState"))
    }
}
