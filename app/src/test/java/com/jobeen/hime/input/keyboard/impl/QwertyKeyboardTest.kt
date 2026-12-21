// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.icon.KeyIconSlotMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * B3 渲染接线（外观全接批）：[QwertyKeyboard.capsIconStateOf] 的
 * 纯 JVM 单测——只测 companion 纯函数，不建键盘视图。
 * 翻译口径（B1 定）：Momentary 按住期间与 Once 同态。
 */
class QwertyKeyboardTest {

    @Test
    fun capsIconStateOf_mapsAllFourStates() {
        assertEquals(
            KeyIconSlotMap.CapsIconState.NONE,
            QwertyKeyboard.capsIconStateOf(QwertyKeyboard.CapsState.None),
        )
        assertEquals(
            KeyIconSlotMap.CapsIconState.ONCE,
            QwertyKeyboard.capsIconStateOf(QwertyKeyboard.CapsState.Once),
        )
        assertEquals(
            KeyIconSlotMap.CapsIconState.LOCK,
            QwertyKeyboard.capsIconStateOf(QwertyKeyboard.CapsState.Lock),
        )
        assertEquals(
            KeyIconSlotMap.CapsIconState.ONCE,
            QwertyKeyboard.capsIconStateOf(QwertyKeyboard.CapsState.Momentary),
        )
    }

    @Test
    fun transformAction_capsCycleAndLetterCase() {
        // Caps 三态循环 + Momentary 不被 caps 键改态（本地消费）。
        val (a1, t1) = QwertyKeyboard.transformAction(
            KeyboardAction.CapsAction, QwertyKeyboard.CapsState.None, true,
        )
        assertNull(a1)
        assertEquals(QwertyKeyboard.CapsState.Once, t1)
        assertEquals(
            QwertyKeyboard.CapsState.Lock,
            QwertyKeyboard.transformAction(
                KeyboardAction.CapsAction, QwertyKeyboard.CapsState.Once, true,
            ).second,
        )
        assertEquals(
            QwertyKeyboard.CapsState.None,
            QwertyKeyboard.transformAction(
                KeyboardAction.CapsAction, QwertyKeyboard.CapsState.Lock, true,
            ).second,
        )
        assertEquals(
            QwertyKeyboard.CapsState.Momentary,
            QwertyKeyboard.transformAction(
                KeyboardAction.CapsAction, QwertyKeyboard.CapsState.Momentary, true,
            ).second,
        )
        // Once 打一字大写后回 None；Lock 保持；None 原样。
        val once = QwertyKeyboard.transformAction(
            KeyboardAction.KeySequenceAction("q"),
            QwertyKeyboard.CapsState.Once, true,
        )
        assertEquals(KeyboardAction.KeySequenceAction("Q"), once.first)
        assertEquals(QwertyKeyboard.CapsState.None, once.second)
        val lock = QwertyKeyboard.transformAction(
            KeyboardAction.KeySequenceAction("q"),
            QwertyKeyboard.CapsState.Lock, true,
        )
        assertEquals(KeyboardAction.KeySequenceAction("Q"), lock.first)
        assertNull(lock.second)
        val none = QwertyKeyboard.transformAction(
            KeyboardAction.KeySequenceAction("q"),
            QwertyKeyboard.CapsState.None, true,
        )
        assertEquals(KeyboardAction.KeySequenceAction("q"), none.first)
        assertNull(none.second)
    }

    @Test
    fun transformAction_commitPunctuationWidth() {
        assertEquals(
            KeyboardAction.CommitAction("，"),
            QwertyKeyboard.transformAction(
                KeyboardAction.CommitAction(","),
                QwertyKeyboard.CapsState.None, true,
            ).first,
        )
        assertEquals(
            KeyboardAction.CommitAction(","),
            QwertyKeyboard.transformAction(
                KeyboardAction.CommitAction("，"),
                QwertyKeyboard.CapsState.None, false,
            ).first,
        )
    }

    @Test
    fun transformAction_shiftLock_doubleTapLocks_singleTapOnce() {
        // Shift 状态锁定开：单击=Once，双击（Once 再点）=Lock，再点解除。
        fun caps(state: QwertyKeyboard.CapsState, lock: Boolean) =
            QwertyKeyboard.transformAction(
                KeyboardAction.CapsAction, state, true, shiftLock = lock,
            ).second
        assertEquals(QwertyKeyboard.CapsState.Once, caps(QwertyKeyboard.CapsState.None, true))
        assertEquals(QwertyKeyboard.CapsState.Lock, caps(QwertyKeyboard.CapsState.Once, true))
        assertEquals(QwertyKeyboard.CapsState.None, caps(QwertyKeyboard.CapsState.Lock, true))
        // 关：双击不锁定，Once 再点回 None。
        assertEquals(QwertyKeyboard.CapsState.Once, caps(QwertyKeyboard.CapsState.None, false))
        assertEquals(QwertyKeyboard.CapsState.None, caps(QwertyKeyboard.CapsState.Once, false))
    }
}
