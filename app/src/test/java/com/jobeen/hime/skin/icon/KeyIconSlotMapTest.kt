// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.icon.KeyIconSlotMap.CapsIconState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B1 键动作→槽位中央映射（TDD 先行测试）。
 *
 * 覆盖：26 个 keys.* 槽位（以 [HimeIconTheme.KEY_SLOTS] 为准）、
 * 回车 7 态、大小写 3 态、无图标回落（null）。`keys.unicode` 在
 * Hime 内无对应键动作（全仓无 unicode 键盘／动作），是 26 槽位中
 * 唯一不可达的一项，见 [unicodeSlot_hasNoAction]。
 */
class KeyIconSlotMapTest {

    @Test fun ordinaryKeys_mapToRegisteredThemeSlots() {
        for (letter in 'A'..'Z') {
            assertEquals("keys.letter.${letter.lowercaseChar()}",
                KeyIconSlotMap.slotForKey("KEY_$letter", KeyboardAction.KeySequenceAction(letter.toString())))
        }
        for (digit in '0'..'9') {
            assertEquals("keys.numpad.$digit",
                KeyIconSlotMap.slotForKey("NUM_KEY_$digit", KeyboardAction.CommitAction(digit.toString())))
        }
        assertEquals("keys.period", KeyIconSlotMap.slotForKey(KeyIds.Qwerty.KEY_PERIOD, KeyboardAction.CommitAction("。")))
        assertEquals("keys.comma", KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_COMMA, KeyboardAction.CommitAction(",")))
        assertEquals("keys.numpad.decimal", KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_DOT, KeyboardAction.CommitAction(".")))
        assertEquals("keys.numpad.at", KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_AT, KeyboardAction.CommitAction("@")))
        assertEquals("keys.numpad.space", KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_SPACE, KeyboardAction.SpaceAction))
        assertEquals("keys.numpad.layout", KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_RESUME, KeyboardAction.ResumeAction))
    }

    @Test fun groupedAndRemappedKeys_doNotReceiveUnrelatedLetterOrNumberIcons() {
        assertNull(KeyIconSlotMap.slotForKey(KeyIds.T9.T9_KEY_2, KeyboardAction.KeySequenceAction("2")))
        assertNull(KeyIconSlotMap.slotForKey(KeyIds.Qwerty.KEY_A, KeyboardAction.BackspaceAction))
        assertNull(KeyIconSlotMap.slotForKey(KeyIds.Qwerty.KEY_A, KeyboardAction.CommitAction("x")))
        assertNull(KeyIconSlotMap.slotForKey(KeyIds.Number.NUM_KEY_1, KeyboardAction.CommitAction("12")))
        assertNull(KeyIconSlotMap.slotForKey(null, KeyboardAction.CommitAction("a")))
    }

    @Test fun textActions_aloneDoNotBecomeFunctionalIcons() {
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.CommitAction("a")))
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.LiteralCommitAction(".")))
    }

    @Test fun backspace_mapsToBackspaceSlot() {
        assertEquals("keys.backspace", KeyIconSlotMap.slotFor(KeyboardAction.BackspaceAction))
    }

    @Test fun caps_threeStates() {
        assertEquals(
            "keys.capslock.none",
            KeyIconSlotMap.slotFor(KeyboardAction.CapsAction, capsState = CapsIconState.NONE),
        )
        assertEquals(
            "keys.capslock.once",
            KeyIconSlotMap.slotFor(KeyboardAction.CapsAction, capsState = CapsIconState.ONCE),
        )
        assertEquals(
            "keys.capslock.lock",
            KeyIconSlotMap.slotFor(KeyboardAction.CapsAction, capsState = CapsIconState.LOCK),
        )
    }

    @Test fun caps_ignoresEditorAction() {
        assertEquals(
            "keys.capslock.once",
            KeyIconSlotMap.slotFor(
                KeyboardAction.CapsAction,
                editorAction = EditorInfo.IME_ACTION_SEARCH,
                capsState = CapsIconState.ONCE,
            ),
        )
    }

    @Test fun return_sevenStates() {
        val action = KeyboardAction.ReturnAction()
        assertEquals(
            "keys.return.default",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_UNSPECIFIED),
        )
        assertEquals(
            "keys.return.default",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_NONE),
        )
        assertEquals(
            "keys.return.go",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_GO),
        )
        assertEquals(
            "keys.return.search",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_SEARCH),
        )
        assertEquals(
            "keys.return.send",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_SEND),
        )
        assertEquals(
            "keys.return.next",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_NEXT),
        )
        assertEquals(
            "keys.return.previous",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_PREVIOUS),
        )
        assertEquals(
            "keys.return.done",
            KeyIconSlotMap.slotFor(action, editorAction = EditorInfo.IME_ACTION_DONE),
        )
    }

    @Test fun return_defaultEditorActionIsDefaultSlot() {
        assertEquals("keys.return.default", KeyIconSlotMap.slotFor(KeyboardAction.ReturnAction()))
    }

    @Test fun return_ignoresCapsState() {
        assertEquals(
            "keys.return.search",
            KeyIconSlotMap.slotFor(
                KeyboardAction.ReturnAction(),
                editorAction = EditorInfo.IME_ACTION_SEARCH,
                capsState = CapsIconState.LOCK,
            ),
        )
    }

    @Test fun space_mapsToSpaceSlot() {
        assertEquals("keys.space", KeyIconSlotMap.slotFor(KeyboardAction.SpaceAction))
    }

    @Test fun language_keys() {
        assertEquals("keys.language", KeyIconSlotMap.slotFor(KeyboardAction.LangSwitchAction))
        // E1 FMT-m26：ascii 切换不再共用语言图标，映射到随包主题的专用槽位。
        assertEquals("keys.language_ascii", KeyIconSlotMap.slotFor(KeyboardAction.ToggleAsciiModeAction))
    }

    // E1 FMT-m26：切回主键盘（Qwerty）的 ABC 键映射到 keys.numpad.layout。
    @Test fun layoutSwitch_backToQwerty_mapsToNumpadLayoutSlot() {
        assertEquals(
            "keys.numpad.layout",
            KeyIconSlotMap.slotFor(KeyboardAction.LayoutSwitchAction("Qwerty")),
        )
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.LayoutSwitchAction("NoSuchBoard")))
    }

    @Test fun cursorMove_leftRightByDirection() {
        assertEquals(
            "keys.cursor_left",
            KeyIconSlotMap.slotFor(KeyboardAction.CursorMoveAction(-1)),
        )
        assertEquals(
            "keys.cursor_right",
            KeyIconSlotMap.slotFor(KeyboardAction.CursorMoveAction(1)),
        )
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.CursorMoveAction(0)))
    }

    @Test fun appKeyEvent_dpadHomeEndPage() {
        assertEquals(
            "keys.cursor_up",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_UP)),
        )
        assertEquals(
            "keys.cursor_down",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_DOWN)),
        )
        assertEquals(
            "keys.cursor_left",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_LEFT)),
        )
        assertEquals(
            "keys.cursor_right",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        assertEquals(
            "keys.home",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_MOVE_HOME)),
        )
        assertEquals(
            "keys.end",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_MOVE_END)),
        )
        assertEquals(
            "keys.pageup",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_PAGE_UP)),
        )
        assertEquals(
            "keys.pagedown",
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_PAGE_DOWN)),
        )
    }

    @Test fun appKeyEvent_modifiersDoNotChangeSlot() {
        // 带 Shift 的方向键仍是同一把键（选区移动），图标不变。
        assertEquals(
            "keys.cursor_left",
            KeyIconSlotMap.slotFor(
                KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_LEFT, shift = true),
            ),
        )
        assertNull(
            KeyIconSlotMap.slotFor(KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_TAB)),
        )
    }

    @Test fun keyCode_dpadAndPage() {
        assertEquals(
            "keys.cursor_up",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_UP)),
        )
        assertEquals(
            "keys.cursor_down",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_DOWN)),
        )
        assertEquals(
            "keys.cursor_left",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_LEFT)),
        )
        assertEquals(
            "keys.cursor_right",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_RIGHT)),
        )
        assertEquals(
            "keys.pageup",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_PAGE_UP)),
        )
        assertEquals(
            "keys.pagedown",
            KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_PAGE_DOWN)),
        )
        // 普通字母键码无图标槽位。
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_A)))
    }

    @Test fun layoutSwitch_emojiNumpadSymbols() {
        assertEquals(
            "keys.emoji",
            KeyIconSlotMap.slotFor(KeyboardAction.LayoutSwitchAction("Emoji")),
        )
        assertEquals(
            "keys.numpad",
            KeyIconSlotMap.slotFor(KeyboardAction.LayoutSwitchAction("Number")),
        )
        assertEquals(
            "keys.symbols",
            KeyIconSlotMap.slotFor(KeyboardAction.LayoutSwitchAction("Symbol")),
        )
        // CI round 4：Qwerty 回主键盘原先断言 null，E1 m26 已映射到
        // keys.numpad.layout，见 layoutSwitch_backToQwerty_mapsToNumpadLayoutSlot。
    }

    @Test fun switchKeyboardType_routesByLayoutTypeRouting() {
        assertEquals(
            "keys.emoji",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("emojis")),
        )
        assertEquals(
            "keys.emoji",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("images")),
        )
        assertEquals(
            "keys.numpad",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("numeric")),
        )
        assertEquals(
            "keys.numpad",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("numberPad")),
        )
        assertEquals(
            "keys.symbols",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("symbolic")),
        )
        assertEquals(
            "keys.symbols",
            KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("kaomoji")),
        )
        assertNull(KeyIconSlotMap.slotFor(KeyboardAction.SwitchKeyboardTypeAction("alphabetic")))
    }

    @Test fun quickphrase_mapsToQuickphraseSlot() {
        assertEquals(
            "keys.quickphrase",
            KeyIconSlotMap.slotFor(KeyboardAction.ShowPhraseViewAction),
        )
    }

    @Test fun subCollectionPage_mapsToPageSlots() {
        assertEquals(
            "keys.pageup",
            KeyIconSlotMap.slotFor(KeyboardAction.SubCollectionPageUpAction),
        )
        assertEquals(
            "keys.pagedown",
            KeyIconSlotMap.slotFor(KeyboardAction.SubCollectionPageDownAction),
        )
    }

    @Test fun unmappedActions_fallBackToNull() {
        val unmapped: List<KeyboardAction> = listOf(
            KeyboardAction.CommitAction("a"),
            KeyboardAction.KeySequenceAction("x"),
            KeyboardAction.ClearAction,
            KeyboardAction.SettingsAction,
            KeyboardAction.NoOpAction,
            KeyboardAction.PageCandidatesAction(false),
            KeyboardAction.PageCandidatesAction(true),
            KeyboardAction.UndoAction,
            KeyboardAction.RedoAction,
            KeyboardAction.SelectAllAction,
            KeyboardAction.VoiceInputAction(),
            KeyboardAction.HideKeyboardAction,
            KeyboardAction.DeleteForwardAction,
            KeyboardAction.CommitRollbackAction,
            KeyboardAction.ResumeAction,
        )
        for (action in unmapped) {
            assertNull("expected null for $action", KeyIconSlotMap.slotFor(action))
        }
    }

    @Test fun keySlots_containsAll28Slots() {
        val expected = setOf(
            "keys.backspace",
            "keys.capslock.none", "keys.capslock.once", "keys.capslock.lock",
            "keys.return.default", "keys.return.go", "keys.return.search",
            "keys.return.send", "keys.return.next", "keys.return.previous",
            "keys.return.done",
            "keys.space",
            "keys.cursor_up", "keys.cursor_down", "keys.cursor_left", "keys.cursor_right",
            "keys.emoji", "keys.end", "keys.home", "keys.language",
            // E1 FMT-m26：随包主题自带的 language_ascii / numpad.layout 补进登记表。
            "keys.language_ascii",
            "keys.numpad", "keys.numpad.layout",
            "keys.pagedown", "keys.pageup", "keys.quickphrase", "keys.symbols",
            "keys.unicode",
        )
        assertEquals(28, expected.size)
        assertEquals(expected, HimeIconTheme.KEY_SLOTS.toSet())
    }

    @Test fun reachableSlots_coverAllButUnicode() {
        val probes: List<KeyboardAction> = listOf(
            KeyboardAction.BackspaceAction,
            KeyboardAction.CapsAction,
            KeyboardAction.ReturnAction(),
            KeyboardAction.SpaceAction,
            KeyboardAction.LangSwitchAction,
            KeyboardAction.ToggleAsciiModeAction,
            KeyboardAction.CursorMoveAction(-1),
            KeyboardAction.CursorMoveAction(1),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_UP),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_DOWN),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_LEFT),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_MOVE_HOME),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_MOVE_END),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_PAGE_UP),
            KeyboardAction.AppKeyEventAction(KeyEvent.KEYCODE_PAGE_DOWN),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_UP),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_DOWN),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_LEFT),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_DPAD_RIGHT),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_PAGE_UP),
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_PAGE_DOWN),
            KeyboardAction.LayoutSwitchAction("Emoji"),
            KeyboardAction.LayoutSwitchAction("Number"),
            KeyboardAction.LayoutSwitchAction("Symbol"),
            // E1 FMT-m26：切回主键盘的 ABC 键须覆盖新槽位 keys.numpad.layout。
            KeyboardAction.LayoutSwitchAction("Qwerty"),
            KeyboardAction.SwitchKeyboardTypeAction("emojis"),
            KeyboardAction.SwitchKeyboardTypeAction("numeric"),
            KeyboardAction.SwitchKeyboardTypeAction("symbolic"),
            KeyboardAction.ShowPhraseViewAction,
            KeyboardAction.SubCollectionPageUpAction,
            KeyboardAction.SubCollectionPageDownAction,
        )
        val editorActions = listOf(
            EditorInfo.IME_ACTION_UNSPECIFIED,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_PREVIOUS,
            EditorInfo.IME_ACTION_DONE,
        )
        val capsStates = CapsIconState.entries
        val reachable = mutableSetOf<String>()
        for (action in probes) {
            for (editorAction in editorActions) {
                for (caps in capsStates) {
                    KeyIconSlotMap.slotFor(action, editorAction, caps)?.let { reachable += it }
                }
            }
        }
        assertEquals(HimeIconTheme.KEY_SLOTS.toSet() - "keys.unicode", reachable)
    }

    @Test fun unicodeSlot_hasNoAction() {
        // 全仓无 unicode 键盘／动作：没有任何（动作，状态）组合能
        // 映射到 keys.unicode；该槽位保留给将来接通，映射层不编造。
        assertTrue("keys.unicode" in HimeIconTheme.KEY_SLOTS)
        val probes: List<KeyboardAction> = listOf(
            KeyboardAction.BackspaceAction,
            KeyboardAction.CapsAction,
            KeyboardAction.ReturnAction(),
            KeyboardAction.SpaceAction,
            KeyboardAction.LangSwitchAction,
            KeyboardAction.LayoutSwitchAction("Symbol"),
            KeyboardAction.SwitchKeyboardTypeAction("symbolic"),
            KeyboardAction.ShowPhraseViewAction,
            KeyboardAction.CommitAction("a"),
        )
        for (action in probes) {
            val slot = KeyIconSlotMap.slotFor(action)
            assertTrue("no action may map to keys.unicode, got $slot for $action", slot != "keys.unicode")
        }
    }
}
