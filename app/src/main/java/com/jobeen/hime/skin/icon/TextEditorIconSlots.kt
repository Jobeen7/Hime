// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

/** Semantic icon slots for the built-in text editing panel, independent of key layouts. */
object TextEditorIconSlots {
    enum class Button {
        LEFT, UP, DOWN, RIGHT, SELECT, HOME, END, SELECT_ALL, CUT, COPY, PASTE, BACKSPACE,
    }

    /** A state-specific selection glyph falls back to the ordinary selection glyph. */
    fun candidates(button: Button, selectionActive: Boolean = false): List<String> = when (button) {
        Button.LEFT -> listOf("text_editor.left", "keys.cursor_left")
        Button.UP -> listOf("text_editor.up", "keys.cursor_up")
        Button.DOWN -> listOf("text_editor.down", "keys.cursor_down")
        Button.RIGHT -> listOf("text_editor.right", "keys.cursor_right")
        Button.SELECT -> if (selectionActive) {
            listOf("text_editor.select_locked", "text_editor.select")
        } else listOf("text_editor.select")
        Button.HOME -> listOf("text_editor.home", "keys.home")
        Button.END -> listOf("text_editor.end", "keys.end")
        Button.SELECT_ALL -> listOf("text_editor.select_all", "toolbar.select_all")
        Button.CUT -> listOf("text_editor.cut", "toolbar.cut")
        Button.COPY -> listOf("text_editor.copy", "toolbar.copy")
        Button.PASTE -> listOf("text_editor.paste", "toolbar.paste")
        Button.BACKSPACE -> listOf("text_editor.backspace", "keys.backspace")
    }

    fun resolve(
        button: Button,
        selectionActive: Boolean,
        iconForSlot: (String) -> String?,
    ): Pair<String, String>? = candidates(button, selectionActive).firstNotNullOfOrNull { slot ->
        iconForSlot(slot)?.takeIf { it.isNotBlank() }?.let { slot to it }
    }
}
