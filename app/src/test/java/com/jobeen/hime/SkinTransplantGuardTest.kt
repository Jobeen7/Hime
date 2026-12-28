// SPDX-License-Identifier: GPL-3.0-or-later
package com.jobeen.hime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 皮肤移植守门：frontend 皮肤引用清零、皮肤页入口去重。 */
class SkinTransplantGuardTest {

    private fun root(): File {
        val candidates = listOf(File("app/src/main"), File("src/main"))
        return candidates.firstOrNull { it.isDirectory }
            ?: throw AssertionError("src/main missing")
    }

    @Test
    fun `frontend skin references are gone`() {
        val main = root()
        val offenders = main.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file ->
                val text = file.readText(Charsets.UTF_8)
                text.contains("FrontendLayout") || text.contains("FrontendHost") ||
                    text.contains("skin/frontend") || text.contains("assets/frontend")
            }
            .map { it.path }
            .toList()
        assertEquals(emptyList<String>(), offenders)
        assertFalse(File(main, "assets/frontend").exists())
        assertFalse(File(main, "assets/symbols").exists())
        // 0.1.7: legacy bundled themes/icon themes/scenery removed.
        assertFalse(File(main, "assets/skin/bundled/themes").exists())
        assertFalse(File(main, "assets/skin/bundled/icon_themes").exists())
        assertFalse(File(main, "assets/skin/scenery").exists())
        assertFalse(File(main, "assets/skin/native/scenic.png").exists())
    }

    @Test
    fun `skin page has single import and edit entries`() {
        val page = File(
            root(),
            "java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        ).readText(Charsets.UTF_8)
        // mie-only page: one import entry, no legacy sections.
        assertEquals(1, page.split("R.string.merged_skin_import").size - 1)
        for (legacy in listOf(
            "skin_section", "user_background_section", "icon_theme_section",
            "custom_theme_section", "skin_random_section", "SkinMiniPreview",
            "IconThemeSection", "SkinRandomRotationSection",
        )) {
            assertFalse(legacy, page.contains(legacy))
        }
        assertTrue(page.contains("CustomKeyboards.list()"))
        assertTrue(page.contains("KeyboardPreview"))
    }

    @Test
    fun `transplanted skin system present`() {
        val base = File(root(), "java/com/jobeen/hime/mieskin")
        for (dir in listOf(
            "keyboard", "bar", "candidates", "popup", "dialog",
            "switches", "symbol", "clipboard", "theme", "bdskin", "keymap",
        )) {
            assertTrue(dir, File(base, dir).isDirectory)
        }
    }

    @Test
    fun `host bridge initializes keyboards and resident windows like source`() {
        val wiring = File(root(), "java/com/jobeen/hime/mieskin/host/SkinHostWiring.kt").readText(Charsets.UTF_8)
        assertTrue(wiring.contains("cacheResidentWindow(keyboardWindow, createView = true)"))
        assertTrue(wiring.contains("cacheResidentWindow(liquidWindow)"))
        val customInit = wiring.indexOf("CustomKeyboards.init")
        val themeInit = wiring.indexOf("ThemeManager.init")
        assertTrue(customInit >= 0 && themeInit > customInit)
        assertTrue(wiring.contains("addReceiver"))
    }

    @Test
    fun `blank persisted theme id heals instead of poisoning selection`() {
        val manager = File(root(), "java/com/jobeen/hime/mieskin/theme/ThemeManager.kt").readText(Charsets.UTF_8)
        assertTrue(manager.contains("storedThemeId.isBlank()"))
        assertTrue(manager.contains("resolvedTheme.configId.isNotBlank()"))
    }
}
