// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.base.feedback

import com.jobeen.hime.input.keyboard.key.KeyboardAction

/** Stable selectors for a theme's per-action sounds. Text is preserved verbatim. */
object ThemeSoundActions {
    const val MAX_ACTIONS = 256
    private const val MAX_VALUE_LENGTH = 256

    private val commands = setOf(
        "space", "enter", "delete", "delete_forward", "caps", "tab", "escape",
        "hide_keyboard", "switch_system_ime", "return_last_keyboard",
        "return_primary_keyboard", "settings", "none", "copy", "cut", "paste",
        "select_all", "undo", "redo", "clear", "rotate_schema", "show_pasteboard",
        "keyboard_menu", "toggle_ascii_mode",
    )

    fun character(value: String): String? = value.takeIf {
        it.isNotEmpty() && it.length <= MAX_VALUE_LENGTH && '\u0000' !in it
    }?.let { "character:$it" }

    fun keyboardType(value: String): String? {
        val canonical = when (value) {
            "pinyin26" -> "pinyin"
            "symbolics" -> "symbolic"
            "emoji", "kaomoji" -> "emojis"
            else -> value
        }
        return canonical.takeIf {
            it.isNotBlank() && it.length <= MAX_VALUE_LENGTH && '\u0000' !in it
        }?.let { "keyboard_type:$it" }
    }

    fun fromPeerName(name: String): String? = when (name) {
        "backspace" -> "delete"
        "shift" -> "caps"
        "dismissKeyboard" -> "hide_keyboard"
        "nextKeyboard" -> "switch_system_ime"
        "returnLastKeyboard" -> "return_last_keyboard"
        "returnPrimaryKeyboard" -> "return_primary_keyboard"
        "#copy" -> "copy"
        "#cut" -> "cut"
        "#paste" -> "paste"
        "#selectText" -> "select_all"
        "#undo" -> "undo"
        "#redo" -> "redo"
        "#重输" -> "clear"
        "#方案切换" -> "rotate_schema"
        "#换行", "#Enter" -> "enter"
        "#showPasteboardView" -> "show_pasteboard"
        "#keyboardMenu" -> "keyboard_menu"
        "#中英切换" -> "toggle_ascii_mode"
        else -> name.takeIf { it in commands }
    }

    fun isValid(selector: String): Boolean = when {
        selector in commands -> true
        selector.startsWith("character:") ->
            character(selector.removePrefix("character:")) == selector
        selector.startsWith("keyboard_type:") ->
            keyboardType(selector.removePrefix("keyboard_type:")) == selector
        else -> false
    }

    /** Specific text wins; semantic space/enter aliases are tried next. */
    fun selectors(action: KeyboardAction?): List<String> = when (action) {
        is KeyboardAction.KeySequenceAction -> textSelectors(action.sequence)
        is KeyboardAction.CommitAction -> textSelectors(action.text)
        is KeyboardAction.LiteralCommitAction -> textSelectors(action.text)
        is KeyboardAction.SpaceAction -> listOf("space", "character: ")
        is KeyboardAction.ReturnAction -> listOf("enter", "character:\n")
        is KeyboardAction.BackspaceAction -> listOf("delete")
        is KeyboardAction.DeleteForwardAction, is KeyboardAction.DeleteTextAction ->
            listOf("delete_forward")
        is KeyboardAction.CapsAction, is KeyboardAction.MomentaryShiftAction -> listOf("caps")
        is KeyboardAction.HideKeyboardAction -> listOf("hide_keyboard")
        is KeyboardAction.LangSwitchAction -> listOf("switch_system_ime")
        is KeyboardAction.ReturnLastAction, is KeyboardAction.ResumeAction ->
            listOf("return_last_keyboard")
        is KeyboardAction.ReturnPrimaryAction -> listOf("return_primary_keyboard")
        is KeyboardAction.SettingsAction -> listOf("settings")
        is KeyboardAction.NoOpAction -> listOf("none")
        is KeyboardAction.ClipboardAction -> when (action.kind) {
            KeyboardAction.ClipboardAction.Kind.COPY -> listOf("copy")
            KeyboardAction.ClipboardAction.Kind.CUT -> listOf("cut")
            KeyboardAction.ClipboardAction.Kind.PASTE -> listOf("paste")
            KeyboardAction.ClipboardAction.Kind.CLEAR -> emptyList()
        }
        is KeyboardAction.SelectAllAction -> listOf("select_all")
        is KeyboardAction.UndoAction, is KeyboardAction.HostUndoAction -> listOf("undo")
        is KeyboardAction.RedoAction, is KeyboardAction.HostRedoAction -> listOf("redo")
        is KeyboardAction.ClearAction -> listOf("clear")
        is KeyboardAction.RotateSchema -> listOf("rotate_schema")
        is KeyboardAction.ShowPasteboardAction -> listOf("show_pasteboard")
        is KeyboardAction.KeyboardMenuAction -> listOf("keyboard_menu")
        is KeyboardAction.ToggleAsciiModeAction -> listOf("toggle_ascii_mode")
        is KeyboardAction.SwitchKeyboardTypeAction ->
            listOfNotNull(keyboardType(action.type))
        is KeyboardAction.LayoutSwitchAction -> listOfNotNull(keyboardType(action.target))
        is KeyboardAction.KeyCodeAction -> keyCodeSelectors(action.keyCode)
        is KeyboardAction.AppKeyEventAction ->
            if (action.ctrl || action.shift || action.alt || action.meta) emptyList()
            else keyCodeSelectors(action.keyCode)
        else -> emptyList()
    }

    private fun textSelectors(text: String): List<String> = buildList {
        character(text)?.let(::add)
        when (text) {
            " " -> add("space")
            "\n", "\r\n" -> add("enter")
            "\t" -> add("tab")
        }
    }

    private fun keyCodeSelectors(keyCode: Int): List<String> = when (keyCode) {
        62 -> listOf("space", "character: ")
        66 -> listOf("enter", "character:\n")
        67 -> listOf("delete")
        112 -> listOf("delete_forward")
        61 -> listOf("tab", "character:\t")
        111 -> listOf("escape")
        else -> emptyList()
    }
}
