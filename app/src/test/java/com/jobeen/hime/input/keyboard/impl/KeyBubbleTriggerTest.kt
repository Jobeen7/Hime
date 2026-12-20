// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 按键气泡触发守门：开关开按压出、关不出、松手清。 */
class KeyBubbleTriggerTest {
    @Test fun decision() {
        assertTrue(shouldShowKeyBubble(enabled = true, displayText = "q"))
        assertFalse(shouldShowKeyBubble(enabled = false, displayText = "q"))
        assertFalse(shouldShowKeyBubble(enabled = true, displayText = null))
        assertFalse(shouldShowKeyBubble(enabled = true, displayText = " "))
    }

    @Test fun pressWiringExists() {
        val f = File("src/main/java/com/jobeen/hime/input/keyboard/impl/BaseKeyboard.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/jobeen/hime/input/keyboard/impl/BaseKeyboard.kt")
        assertTrue(f.isFile)
        val block = f.readText().substringAfter("onPressedChanged = { key ->")
            .substringBefore("SidePanelKeyView")
        assertTrue(block.contains("shouldShowKeyBubble"))
        assertTrue(block.contains("showPreview(key)"))
        assertTrue(block.contains("previewPopup.dismiss()"))
    }
}
