// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel

import com.jobeen.hime.engine.data.EngineMessage
import org.junit.Assert.*
import org.junit.Test

class ImportedCandidateControlsTest {
    private fun renderer(showsExpand: Boolean, left: Boolean = false, prediction: Boolean = false) = ComposingRenderer(
        candidates = listOf(EngineMessage.Candidate(index = 17, text = "候选")),
        expandDrawable = null, horizontalPaddingDp = 8f, showsExpand = showsExpand,
        expandLeft = left, edgeTapClosesPredictions = prediction,
    )

    @Test fun hiddenExpandCannotBeTappedAtEitherFormerEdge() {
        for (left in listOf(false, true)) {
            val x = if (left) 40f else 950f
            assertTrue(renderer(true, left).hitTest(x, 100f, 1000, 200, 0f, false, 2f) is KawaiiPanel.TouchResult.ExpandCandidates)
            assertNull(renderer(false, left).hitTest(x, 100f, 1000, 200, 0f, false, 2f))
        }
    }

    @Test fun sourceExpandVisibilityDoesNotRemovePredictionCancellation() {
        val result = renderer(false, prediction = true).hitTest(950f, 100f, 1000, 200, 0f, false, 2f)
        assertTrue(result is KawaiiPanel.TouchResult.ClosePredictions)
    }
}
