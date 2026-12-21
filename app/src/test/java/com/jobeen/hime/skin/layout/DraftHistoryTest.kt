// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 布局编辑器撤销/重做历史（来源仓全量清单：布局文件编辑器
 * undo/redo）：新编辑清重做栈、同值不重复入栈、容量有界。
 */
class DraftHistoryTest {

    @Test
    fun pushUndoRedo_roundTrips() {
        val history = DraftHistory<String>(capacity = 50)
        assertFalse(history.canUndo)
        assertNull(history.undo())
        history.push("a")
        history.push("b")
        history.push("c")
        assertEquals("c", history.current)
        assertTrue(history.canUndo)
        assertEquals("b", history.undo())
        assertEquals("a", history.undo())
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)
        assertEquals("b", history.redo())
        assertEquals("c", history.redo())
        assertFalse(history.canRedo)
        assertNull(history.redo())
    }

    @Test
    fun pushAfterUndo_clearsRedo() {
        val history = DraftHistory<String>(capacity = 50)
        history.push("a")
        history.push("b")
        assertEquals("a", history.undo())
        history.push("d")
        assertFalse(history.canRedo)
        assertEquals("d", history.current)
        assertEquals("a", history.undo())
    }

    @Test
    fun pushSameValue_doesNotDuplicate() {
        val history = DraftHistory<String>(capacity = 50)
        history.push("a")
        history.push("a")
        assertFalse(history.canUndo)
        assertEquals("a", history.current)
    }

    @Test
    fun capacity_dropsOldest() {
        val history = DraftHistory<Int>(capacity = 3)
        for (i in 1..5) history.push(i)
        assertEquals(5, history.current)
        assertEquals(4, history.undo())
        assertEquals(3, history.undo())
        assertFalse(history.canUndo)
    }
}
