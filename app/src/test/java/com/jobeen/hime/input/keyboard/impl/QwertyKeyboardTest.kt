// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.skin.icon.KeyIconSlotMap
import org.junit.Assert.assertEquals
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
}
