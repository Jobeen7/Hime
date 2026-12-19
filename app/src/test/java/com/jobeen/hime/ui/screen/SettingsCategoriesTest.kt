// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCategoriesTest {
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

    @Test fun settingsLandingContainsEightCategoriesAndCoversEveryDestination() {
        val categories = settingsCategories()
        assertEquals(8, categories.size)
        assertEquals(categories.size, categories.map { it.key }.toSet().size)
        assertTrue(categories.all { it.entries.isNotEmpty() })

        for (page in catalogPages()) {
            assertNotNull("missing category for ${page.key}", settingsCategoryTitleResForPage(page.key))
        }
        for (pageKey in listOf("fonts", "scheme_update", "rime", "theme", "logs", "licenses")) {
            assertNotNull("missing category for direct page $pageKey", settingsCategoryTitleResForPage(pageKey))
        }
    }

    @Test fun eachSettingsCategoryDestinationHasAReachableMainScreenAction() {
        val source = sourceText("app/src/main/java/com/jobeen/hime/ui/screen/MainScreen.kt")
        val missing = settingsCategories().flatMap { it.entries }.map { it.key }.distinct()
            .filter { "\"$it\" to" !in source }
        assertTrue("destinations without rowClick: $missing", missing.isEmpty())
    }

    @Test fun settingsCategoriesDoNotDuplicateDestinationsOrAppearanceAlias() {
        val entries = settingsCategories().flatMap { it.entries }.map { it.key }
        assertEquals(entries.size, entries.toSet().size)
        assertTrue("appearance is a compatibility alias for theme", "appearance" !in entries)
        val fontsCategory = settingsCategories().single { category ->
            category.entries.any { it.key == "fonts" }
        }
        assertEquals("appearance", fontsCategory.key)
    }

    @Test fun candidateAndServiceSubpagesBelongToTheirTaskCategories() {
        val categories = settingsCategories().associate { it.key to it.entries.map { entry -> entry.key }.toSet() }
        assertTrue(categories.getValue("candidates").containsAll(
            listOf("candidates", "smart_prediction", "smart_learning", "contacts", "neural_rerank"),
        ))
        assertTrue("js_toolbar_plugins" in categories.getValue("toolbar"))
        assertTrue("clipboard_sync" in categories.getValue("data_sync"))
        assertTrue("ai_theme_assistant" in categories.getValue("voice_ai"))
        assertEquals(com.jobeen.hime.R.string.settings_candidates, settingsCategoryTitleResForPage("neural_rerank"))
    }
}
