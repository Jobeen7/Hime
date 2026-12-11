// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class LayoutEditorModelTest {
    @Test fun reorder_preservesIds() {
        val ids = listOf("a", "b", "c", "d")
        val out = LayoutEditorModel.reorder(ids, listOf(Pair(0, 3)))
        assertEquals(listOf("b", "c", "d", "a"), out)
    }
    @Test fun reorder_duplicate_rejected() {
        assertNull(LayoutEditorModel.reorder(listOf("a", "a"), emptyList()))
        assertFalse(LayoutEditorModel.validateIds(listOf("a", "")))
    }
}
