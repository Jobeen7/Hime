// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import org.junit.Assert.*
import org.junit.Test

class ExternalCandidateGeometryTest {
    @Test fun importedHeightNeverChangesIntoAKeyboardSizedBudget() {
        assertEquals(48f, ExternalCandidateGeometry.barHeightDp(null, 48f), 0f)
        assertEquals(36f, ExternalCandidateGeometry.barHeightDp(ExternalPanelStyle(collapsedHeightDp = 2f), 48f), 0f)
        assertEquals(56f, ExternalCandidateGeometry.barHeightDp(ExternalPanelStyle(collapsedHeightDp = 2000f), 48f), 0f)
        assertEquals(48f, ExternalCandidateGeometry.barHeightDp(ExternalPanelStyle(collapsedHeightDp = Float.NaN), 48f), 0f)
        assertTrue(ExternalPanelStyle(collapsedHeightDp = 2000f).validate().isNotEmpty())
    }

    @Test fun collapsedStripHeightDoesNotBecomeExpandedGridRowHeight() {
        assertNull(
            ExternalCandidateGeometry.expandedMinRowHeightDp(
                ExternalPanelStyle(collapsedHeightDp = 56f),
            ),
        )
        val vertical = CandidateAreaStyleSpec(minRowHeightDp = 28f)
        assertEquals(
            28f,
            ExternalCandidateGeometry.expandedMinRowHeightDp(
                ExternalPanelStyle(collapsedHeightDp = 56f, vertical = vertical),
            )!!,
            0f,
        )
    }

    @Test fun hiddenExpandReturnsTheWholeViewportAndHasNoButtonHitRegion() {
        for (left in listOf(false, true)) {
            val visible = ExternalCandidateGeometry.strip(1000, 2f, 24f, 24f, true, left)
            val hidden = ExternalCandidateGeometry.strip(1000, 2f, 24f, 24f, false, left)
            assertEquals(24f, hidden.start, 0f)
            assertEquals(976f, hidden.end, 0f)
            assertEquals(96f, (hidden.end - hidden.start) - (visible.end - visible.start), 0f)
            assertTrue(visible.hitsButton(if (left) 40f else 950f))
            assertFalse(hidden.hitsButton(if (left) 40f else 950f))
        }
    }

    @Test fun fillingAWidthPreservesNaturalLongWordsAndRespectsGaps() {
        assertEquals(98f, ExternalCandidateGeometry.filledCellWidth(300f, 3, 3f, 40f, true), 0f)
        assertEquals(140f, ExternalCandidateGeometry.filledCellWidth(300f, 3, 3f, 140f, true), 0f)
        assertEquals(40f, ExternalCandidateGeometry.filledCellWidth(300f, 3, 3f, 40f, false), 0f)
    }

    @Test fun gridUsesTheDeclaredColumnsAndKeepsEveryCandidateInOrder() {
        val cells = ExternalCandidateGeometry.expanded(FloatArray(7) { 30f }, IntArray(7) { 1 }, IntArray(7), 320f, "grid", 3, 10f, 8)
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2), cells.map { it.row })
        assertEquals(listOf(0f, 110f, 220f, 0f, 110f, 220f, 0f), cells.map { it.left })
        assertTrue(cells.all { it.width == 100f })
    }

    @Test fun listUsesOneFullWidthCellPerRow() {
        val cells = ExternalCandidateGeometry.expanded(floatArrayOf(50f, 70f), intArrayOf(1, 2), IntArray(2), 320f, "list", 4, 10f, 8)
        assertEquals(listOf(0, 1), cells.map { it.row })
        assertTrue(cells.all { it.left == 0f && it.width == 320f })
    }

    @Test fun adaptiveWrapsAndGivesLongTextItsOwnRow() {
        val cells = ExternalCandidateGeometry.expanded(floatArrayOf(60f, 70f, 80f, 500f, 40f), intArrayOf(1, 1, 9, 12, 1), IntArray(5), 200f, "adaptive", 2, 8f, 8)
        assertEquals(listOf(0, 0, 1, 2, 3), cells.map { it.row })
        assertEquals(68f, cells[1].left, 0f)
        assertEquals(200f, cells[2].width, 0f)
        assertTrue(cells[3].extraWide)
        assertEquals(500f, cells[3].width, 0f)
    }
}
