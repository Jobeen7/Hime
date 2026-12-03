// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.hardware

import com.jobeen.hime.input.hardware.HardwareKeyboardCandidateFollow.CursorAnchor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareKeyboardCandidateFollowTest {

    private val defaults = HardwareKeyboardOptions()

    @Test fun followsCursorAboveWhenRoom() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults,
        )
        assertTrue(p.followsCursor)
        assertEquals(100, p.x)
        // 上方：1000 - 80 - 8 = 912。
        assertEquals(912, p.y)
    }

    @Test fun followsCursorBelowWhenNoRoomAbove() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 40, 120, 80),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults,
        )
        assertTrue(p.followsCursor)
        // 上方放不下（40 - 80 - 8 < 8），改下方：80 + 8 = 88。
        assertEquals(88, p.y)
    }

    @Test fun clampedInScreen() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(1000, 2000, 1020, 2040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults,
        )
        assertTrue(p.x >= 8 && p.x + 400 <= 1080)
        assertTrue(p.y >= 8 && p.y + 80 <= 2400)
    }

    @Test fun avoidEditorFlipsSide() {
        // 上方位置压住输入行（editor 覆盖 y 912..992），翻到下方。
        val editor = CursorAnchor(0, 900, 1080, 1000)
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = editor, options = defaults,
        )
        assertEquals(1048, p.y)
        // 避开开关关时不翻面。
        val off = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = editor, options = defaults.copy(avoidEditor = false),
        )
        assertEquals(912, off.y)
    }

    @Test fun fixedEdgeParksByToolbarWithoutCursor() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = null,
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults.copy(fixedEdge = HardwareToolbarEdge.RIGHT),
        )
        assertTrue(!p.followsCursor)
        assertEquals(1080 - 400 - 8, p.x)
        // 知道光标时固定边只固定工具条，候选条仍跟光标。
        val following = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults.copy(fixedEdge = HardwareToolbarEdge.RIGHT),
        )
        assertTrue(following.followsCursor)
        assertEquals(912, following.y)
    }

    @Test fun bottomBarDocksFullWidth() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 1080, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults.copy(bottomBar = true),
        )
        assertTrue(p.dockedBottom)
        assertEquals(0, p.x)
        assertEquals(2400 - 80, p.y)
        // 底部候选关时不贴底。
        val off = HardwareKeyboardCandidateFollow.place(
            anchor = CursorAnchor(100, 1000, 120, 1040),
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults,
        )
        assertTrue(!off.dockedBottom)
    }

    @Test fun noCursorDefaultsToBottomCenter() {
        val p = HardwareKeyboardCandidateFollow.place(
            anchor = null,
            cardW = 400, cardH = 80, viewportW = 1080, viewportH = 2400,
            editor = null, options = defaults.copy(followCursor = false),
        )
        assertTrue(!p.followsCursor)
        assertEquals((1080 - 400) / 2, p.x)
        assertEquals(2400 - 80 - 8, p.y)
    }

    @Test fun statusText() {
        assertEquals(
            "未接外接键盘",
            HardwareKeyboardStatus(false, "万象拼音", false, true, false).statusText(),
        )
        assertEquals(
            "万象拼音 · 中文 · 全角",
            HardwareKeyboardStatus(true, "万象拼音", false, true, false).statusText(),
        )
        assertEquals(
            "万象拼音 · 英文 · 半角 · 语音中",
            HardwareKeyboardStatus(true, "万象拼音", true, false, true).statusText(),
        )
        assertEquals(
            "万象拼音 · 英文 · 半角",
            HardwareKeyboardStatus(true, "万象拼音", true, false, null).statusText(),
        )
        assertEquals(
            "输入法 · 中文 · 半角",
            HardwareKeyboardStatus(true, null, false, false, false).statusText(),
        )
    }

    @Test fun displayStateTransitions() {
        val fresh = HardwareKeyboardDisplayState()
        assertTrue(!fresh.compact)
        // 新接上键盘不保留旧的展开态。
        val connected = fresh.copy(screenKeyboardRequested = true).withConnection(true)
        assertTrue(connected.connected)
        assertTrue(!connected.screenKeyboardRequested)
        assertTrue(connected.compact)
        // 显式展开后不 compact；收起回工具条。
        assertTrue(!connected.showOnScreen().compact)
        assertTrue(connected.showOnScreen().collapseToToolbar().compact)
        // 未连接时展开/收起无动作。
        assertTrue(!fresh.showOnScreen().screenKeyboardRequested)
        assertTrue(!fresh.collapseToToolbar().connected)
    }
}
