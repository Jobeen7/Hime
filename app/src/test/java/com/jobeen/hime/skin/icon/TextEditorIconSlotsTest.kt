// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorIconSlotsTest {
    @Test fun everyBuiltInEditorButtonHasADedicatedRegisteredSlot() {
        for (button in TextEditorIconSlots.Button.entries) {
            val primary = TextEditorIconSlots.candidates(button).first()
            assertTrue("$button has no text-editor slot", primary in HimeIconTheme.TEXT_EDITOR_SLOTS)
        }
    }

    @Test fun lockedSelectionPrefersStateGlyphAndFallsBackToNormalSelection() {
        val icons = mapOf("text_editor.select" to "normal", "text_editor.select_locked" to "locked")
        assertEquals("locked", TextEditorIconSlots.resolve(TextEditorIconSlots.Button.SELECT, true, icons::get)?.second)
        assertEquals("normal", TextEditorIconSlots.resolve(TextEditorIconSlots.Button.SELECT, false, icons::get)?.second)
        assertEquals("normal", TextEditorIconSlots.resolve(TextEditorIconSlots.Button.SELECT, true) {
            icons[it].takeUnless { it == "locked" }
        }?.second)
    }

    @Test fun dedicatedEditorGlyphWinsAndSharedKeysAreOnlyFallbacks() {
        val icons = mapOf("text_editor.backspace" to "editor", "keys.backspace" to "keyboard")
        assertEquals("editor", TextEditorIconSlots.resolve(TextEditorIconSlots.Button.BACKSPACE, false, icons::get)?.second)
        assertEquals("keyboard", TextEditorIconSlots.resolve(TextEditorIconSlots.Button.BACKSPACE, false) {
            icons[it].takeUnless { it == "editor" }
        }?.second)
    }

    @Test fun missingOrDisabledSlotsRequestOriginalButtonFace() {
        assertNull(TextEditorIconSlots.resolve(TextEditorIconSlots.Button.COPY, false) { null })
        assertNull(TextEditorIconSlots.resolve(TextEditorIconSlots.Button.PASTE, false) { " " })
    }
}
