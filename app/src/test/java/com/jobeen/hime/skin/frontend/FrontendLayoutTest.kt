package com.jobeen.hime.skin.frontend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FrontendLayoutTest {
    @Test fun themeColorsParseAlphaFirst() {
        assertEquals(0x80FF0000.toInt(), ThemeOverrides.parseColor("#80FF0000"))
        assertEquals(0xFF00FF00.toInt(), ThemeOverrides.parseColor("#00FF00"))
        assertNull(ThemeOverrides.parseColor("red"))
        assertNull(ThemeOverrides.parseColor(null))
    }

    @Test fun bundledLayoutAssetPresent() {
        val roots = listOf(File("app/src/main/assets/frontend"), File("src/main/assets/frontend"))
        val dir = roots.firstOrNull { it.isDirectory }
        assertTrue("frontend assets missing", dir != null)
        val layout = File(dir, "layouts/default.json").readText()
        assertTrue(layout.contains(".keyboard-layout"))
        assertTrue(layout.contains("\"numpad\""))
        val popup = File(dir, "popups/default.json").readText()
        assertTrue(popup.contains(".popup-profile"))
    }
}
