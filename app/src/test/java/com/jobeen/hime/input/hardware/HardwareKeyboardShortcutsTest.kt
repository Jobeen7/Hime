// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.hardware

import android.view.KeyEvent
import com.jobeen.hime.input.hardware.HardwareKeyboardShortcuts.HardwareKeyboardAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyboardShortcutsTest {

    private val defaults = HardwareKeyboardOptions()

    private fun resolve(
        keyCode: Int,
        metaState: Int = 0,
        action: Int = KeyEvent.ACTION_DOWN,
        repeatCount: Int = 0,
        options: HardwareKeyboardOptions = defaults,
        isComposing: Boolean = false,
        isAsciiMode: Boolean = false,
        isPasswordField: Boolean = false,
    ) = HardwareKeyboardShortcuts.resolve(
        keyCode, metaState, action, repeatCount,
        options, isComposing, isAsciiMode, isPasswordField,
    )

    @Test fun ctrlSpaceSwitchesLanguage() {
        assertEquals(
            HardwareKeyboardAction.SWITCH_LANGUAGE,
            resolve(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON),
        )
        // 左 Ctrl 同样算；开关关时不切。
        assertEquals(
            HardwareKeyboardAction.SWITCH_LANGUAGE,
            resolve(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_LEFT_ON),
        )
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON,
                options = defaults.copy(ctrlSpace = false),
            ),
        )
        // 重复按下不重复切。
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON, repeatCount = 1),
        )
        // 抬起不触发。
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON,
                action = KeyEvent.ACTION_UP,
            ),
        )
    }

    @Test fun plainLettersFallThrough() {
        assertEquals(HardwareKeyboardAction.NONE, resolve(KeyEvent.KEYCODE_A))
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(KeyEvent.KEYCODE_A, KeyEvent.META_SHIFT_ON),
        )
    }

    @Test fun candidatePagingKeys() {
        // 三组翻页键：组字中才接管，未组字时放行。
        assertEquals(
            HardwareKeyboardAction.PAGE_PREV,
            resolve(KeyEvent.KEYCODE_MINUS, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_NEXT,
            resolve(KeyEvent.KEYCODE_EQUALS, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_PREV,
            resolve(KeyEvent.KEYCODE_LEFT_BRACKET, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_NEXT,
            resolve(KeyEvent.KEYCODE_RIGHT_BRACKET, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_PREV,
            resolve(KeyEvent.KEYCODE_COMMA, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_NEXT,
            resolve(KeyEvent.KEYCODE_PERIOD, isComposing = true),
        )
        assertEquals(HardwareKeyboardAction.NONE, resolve(KeyEvent.KEYCODE_MINUS))
        // 某一组关掉只影响该组。
        val off = defaults.copy(pageBrackets = false)
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(KeyEvent.KEYCODE_LEFT_BRACKET, options = off, isComposing = true),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_PREV,
            resolve(KeyEvent.KEYCODE_MINUS, options = off, isComposing = true),
        )
        // 修饰键按下时翻页键放行（Ctrl+句号是标点切换，不是翻页）。
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_COMMA, KeyEvent.META_CTRL_ON, isComposing = true,
            ),
        )
        // 连按允许翻页。
        assertEquals(
            HardwareKeyboardAction.PAGE_NEXT,
            resolve(KeyEvent.KEYCODE_EQUALS, repeatCount = 2, isComposing = true),
        )
    }

    @Test fun toolShortcuts() {
        assertEquals(
            HardwareKeyboardAction.TOGGLE_PUNCT,
            resolve(KeyEvent.KEYCODE_PERIOD, KeyEvent.META_CTRL_ON),
        )
        // 英文模式固定半角：Ctrl+. 不切换。
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_PERIOD, KeyEvent.META_CTRL_ON, isAsciiMode = true,
            ),
        )
        assertEquals(
            HardwareKeyboardAction.SEND,
            resolve(KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON),
        )
        // 组字中 Ctrl+回车不拦截：回车先由引擎提交候选。
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_ENTER, KeyEvent.META_CTRL_ON, isComposing = true,
            ),
        )
        assertEquals(
            HardwareKeyboardAction.OPEN_CLIPBOARD,
            resolve(KeyEvent.KEYCODE_V, KeyEvent.META_ALT_ON),
        )
        assertEquals(
            HardwareKeyboardAction.TOGGLE_VOICE,
            resolve(KeyEvent.KEYCODE_H, KeyEvent.META_ALT_ON),
        )
        assertEquals(
            HardwareKeyboardAction.OPEN_SYMBOLS,
            resolve(KeyEvent.KEYCODE_SYM),
        )
        // 总开关关后工具快捷键全部交给应用；语言切换与翻页不受影响。
        val off = defaults.copy(toolShortcuts = false)
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(KeyEvent.KEYCODE_PERIOD, KeyEvent.META_CTRL_ON, options = off),
        )
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(KeyEvent.KEYCODE_V, KeyEvent.META_ALT_ON, options = off),
        )
        assertEquals(
            HardwareKeyboardAction.SWITCH_LANGUAGE,
            resolve(KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON, options = off),
        )
        assertEquals(
            HardwareKeyboardAction.PAGE_NEXT,
            resolve(KeyEvent.KEYCODE_EQUALS, options = off, isComposing = true),
        )
    }

    @Test fun passwordFieldBlocksToolShortcuts() {
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_V, KeyEvent.META_ALT_ON, isPasswordField = true,
            ),
        )
        assertEquals(
            HardwareKeyboardAction.NONE,
            resolve(
                KeyEvent.KEYCODE_H, KeyEvent.META_ALT_ON, isPasswordField = true,
            ),
        )
        // 语言切换不受密码框限制。
        assertEquals(
            HardwareKeyboardAction.SWITCH_LANGUAGE,
            resolve(
                KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON, isPasswordField = true,
            ),
        )
    }

    @Test fun passthroughDecision() {
        val on = defaults.copy(gamePassthrough = true)
        assertFalse(HardwareKeyboardShortcuts.shouldPassthrough(defaults, "com.game", true))
        assertTrue(HardwareKeyboardShortcuts.shouldPassthrough(on, "com.game", true))
        assertFalse(HardwareKeyboardShortcuts.shouldPassthrough(on, "com.chat", false))
        // 单勾应用即使不是游戏也直通。
        val single = on.copy(passthroughApps = setOf("com.remote.desktop"))
        assertTrue(
            HardwareKeyboardShortcuts.shouldPassthrough(
                single, "com.remote.desktop", false,
            ),
        )
    }

    @Test fun loneShiftTap() {
        val tracker = ShiftTapTracker()
        // 单独轻按：按下→100ms 后抬起，算一次。
        tracker.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 1000L)
        assertTrue(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT, 1100L))
        // 按过其他键：不算轻按。
        tracker.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 2000L)
        tracker.onKeyDown(KeyEvent.KEYCODE_A, 2050L)
        tracker.onKeyUp(KeyEvent.KEYCODE_A, 2060L)
        assertFalse(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT, 2100L))
        // 按住超时：不算轻按。
        tracker.onKeyDown(KeyEvent.KEYCODE_SHIFT_RIGHT, 3000L)
        assertFalse(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_RIGHT, 3600L))
        // 没按过 Shift 的抬起：不算。
        assertFalse(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT, 4000L))
        // 非 Shift 抬起不消费、不复位半截按压。
        tracker.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 5000L)
        assertFalse(tracker.onKeyUp(KeyEvent.KEYCODE_A, 5050L))
        assertTrue(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT, 5100L))
        // 复位后半截按压不算。
        tracker.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT, 6000L)
        tracker.reset()
        assertFalse(tracker.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT, 6100L))
    }
}
