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
    }

    @Test
    fun `skin page has single import and edit entries`() {
        val page = File(
            root(),
            "java/com/jobeen/hime/ui/screen/BuiltinThemeScreen.kt",
        ).readText(Charsets.UTF_8)
        assertEquals(1, page.split("R.string.merged_skin_import").size - 1 - 1)
        assertEquals(1, page.split("R.string.skin_edit_current_theme").size - 1)
        assertFalse(page.contains("R.string.skin_lib_scan_import) {"))
        assertFalse(page.contains("R.string.theme_group_glass"))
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
}
