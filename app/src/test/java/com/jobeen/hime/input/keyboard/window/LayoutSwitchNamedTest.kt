// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** G-1/G-2/G-3/G-5 守门。 */
class LayoutSwitchNamedTest {
    private fun read(path: String): String {
        val f = File(path).takeIf { it.isFile } ?: File("app/$path")
        assertTrue(path, f.isFile)
        return f.readText()
    }

    @Test fun layoutSwitchGoesByNameWithTypeSync() {
        val s = read("src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt")
        val block = s.substringAfter("is KeyboardAction.LayoutSwitchAction")
            .substringBefore("ToggleT9SplitNumbersSideAction")
        assertTrue(block.contains("switchToNamedKeyboard(action.target, type)"))
        assertTrue(!block.contains("switchKeyboardType(type)"))
    }

    @Test fun persistTypeWritesAndRestores() {
        val s = read("src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardStateManager.kt")
        assertTrue(s.contains("KEY_PERSISTED_KEYBOARD_TYPE"))
        val block = s.substringAfter("private fun persistType").substringBefore("private fun attachNew")
        assertTrue(block.contains("putString(KEY_PERSISTED_KEYBOARD_TYPE"))
        assertTrue(s.contains("val stored: String? = runCatching"))
    }

    @Test fun doubleTapHasProducer() {
        val s = read("src/main/java/com/jobeen/hime/input/keyboard/key/KeyPreset.kt")
        assertTrue(s.contains("KeyDef.Behavior.DoubleTap"))
    }

    @Test fun unknownKeyboardNameLogged() {
        val s = read("src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt")
        assertTrue(s.contains("unknown_keyboard_name"))
    }
}
