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
        val keyboard = src(base + "KeyboardSettingsScreen.kt")
        assertTrue(keyboard.contains("candidate_show_index"))
    }

    @Test
    fun symbolBar_singleEntry() {
        val dock = src(base + "HimeDock.kt")
        assertEquals(1, Regex("SettingsDestination\\(\"symbol_bar_t9\"").findAll(dock).count())
        assertEquals(1, Regex("SettingsDestination\\(\"symbol_bar_number\"").findAll(dock).count())
        val behavior = src(base + "InputBehaviorScreen.kt")
        assertFalse(behavior.contains("SymbolBarSettingsScreen"))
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
    }
}
