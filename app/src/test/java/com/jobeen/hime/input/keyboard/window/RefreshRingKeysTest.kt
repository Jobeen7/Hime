// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** 刷新环守门：设置键必须进 onConfigChanged，merge_prefs 必须注册监听。 */
class RefreshRingKeysTest {
    private fun read(path: String): String {
        val f = File(path).takeIf { it.isFile } ?: File("app/$path")
        assertTrue(path, f.isFile)
        return f.readText()
    }

    @Test fun onConfigChangedCoversSettingsKeys() {
        val s = read("src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt")
        val block = s.substringAfter("fun onConfigChanged").substringBefore("bottomInsetState")
        for (key in listOf(
            "KEY_PREEDIT_FONT_PERCENT", "KEY_INDEX_FONT_PERCENT", "KEY_COMMENT_FONT_PERCENT",
            "KEY_CANDIDATE_SCALE", "KEY_CANDIDATE_SPACING",
            "SwipeThreshold.KEY", "KEY_MIN_SWIPE_VELOCITY",
            "KEY_HIDE_SYMBOL", "KEY_HIDE_HINT",
            "KEY_LONG_PRESS_TIMEOUT", "KEY_REPEAT_INTERVAL",
            "KEY_DOUBLE_TAP_TIMEOUT", "KEY_SLIDE_STEP_CHARS",
            "KEY_SPACE_CURSOR_DRAG",
            "KEY_CARET", "KEY_DISPLAY_VERTICAL", "KEY_KEY_BUBBLE",
            "KEY_SHIFT_LOCK", "KEY_SWIPE_PREEDIT_CURSOR",
        )) assertTrue(key, block.contains(key))
    }

    @Test fun mergePrefsListenerRegisteredAndUnregistered() {
        val s = read("src/main/java/com/jobeen/hime/input/ImeInputMethodService.kt")
        assertTrue(s.contains("mergePrefs.registerOnSharedPreferenceChangeListener"))
        assertTrue(s.contains("mergePrefs.unregisterOnSharedPreferenceChangeListener"))
    }
}
