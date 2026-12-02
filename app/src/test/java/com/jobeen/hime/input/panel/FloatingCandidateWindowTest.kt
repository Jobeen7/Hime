// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingCandidateWindowTest {

    private fun window(): FloatingCandidateWindow =
        FloatingCandidateWindow().also {
            it.apply(
                FloatingCandidateWindow.Action.Show(
                    FloatingCandidatePolicy.Frame(100, 200, 400, 80),
                ),
            )
        }

    @Test fun showThenDragMovesFrame() {
        val w = window()
        assertTrue(w.isShown)
        val f = w.dragBy(50, 30, 1080, 2400) ?: error("frame must exist")
        assertEquals(150, f.x)
        assertEquals(230, f.y)
    }

    @Test fun dragBelowThresholdDoesNotMove() {
        val w = window()
        val f = w.dragBy(5, 5, 1080, 2400) ?: error("frame must exist")
        assertFalse(w.isDragging)
        assertEquals(100, f.x)
        assertEquals(200, f.y)
    }

    @Test fun dragClampsInScreen() {
        val w = window()
        val f = w.dragBy(5000, 5000, 1080, 2400) ?: error("frame must exist")
        assertTrue(f.x + f.w <= 1080 && f.y + f.h <= 2400)
        assertTrue(f.x >= 8 && f.y >= 8)
    }

    @Test fun dismissHides() {
        val w = window()
        w.apply(FloatingCandidateWindow.Action.Dismiss)
        assertFalse(w.isShown)
        assertNull(w.frame)
        assertNull(w.dragBy(10, 10, 1080, 2400))
    }

    @Test fun reanchorOnlyWhenShown() {
        val hidden = FloatingCandidateWindow()
        assertNull(hidden.reanchor(100, 100, 1080, 2400))
        val w = window()
        val f = w.reanchor(500, 1000, 1080, 2400) ?: error("frame must exist")
        assertTrue(f.x >= 8 && f.y >= 8 && f.x + f.w <= 1080 && f.y + f.h <= 2400)
    }

    @Test fun hideThreshold() {
        assertFalse(FloatingCandidateWindow.hideDue(1000, 1050))
        assertTrue(FloatingCandidateWindow.hideDue(1000, 1100))
    }
}
