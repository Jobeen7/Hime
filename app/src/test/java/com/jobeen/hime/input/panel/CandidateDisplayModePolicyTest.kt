// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateDisplayModePolicyTest {
    @Test fun verticalAutoExpands() {
        assertEquals(
            DisplayModeAction.EXPAND,
            CandidateDisplayModePolicy.decide(
                vertical = true, predictions = false,
                expandedByMode = false, userCollapsed = false,
            ),
        )
    }
    @Test fun verticalManualCollapseNotForced() {
        assertEquals(
            DisplayModeAction.NONE,
            CandidateDisplayModePolicy.decide(
                vertical = true, predictions = false,
                expandedByMode = false, userCollapsed = true,
            ),
        )
    }
    @Test fun horizontalCollapsesModeExpansionOnly() {
        assertEquals(
            DisplayModeAction.COLLAPSE,
            CandidateDisplayModePolicy.decide(
                vertical = false, predictions = false,
                expandedByMode = true, userCollapsed = false,
            ),
        )
        assertEquals(
            DisplayModeAction.NONE,
            CandidateDisplayModePolicy.decide(
                vertical = false, predictions = false,
                expandedByMode = false, userCollapsed = false,
            ),
        )
    }
    @Test fun predictionsUntouched() {
        assertEquals(
            DisplayModeAction.NONE,
            CandidateDisplayModePolicy.decide(
                vertical = true, predictions = true,
                expandedByMode = true, userCollapsed = false,
            ),
        )
    }
    @Test fun keyboardLogNotDebugGated() {
        val f = File("src/main/java/com/jobeen/hime/input/KeyActionHandler.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/jobeen/hime/input/KeyActionHandler.kt")
        assertTrue(f.isFile)
        val s = f.readText()
        assertTrue(s.contains("DiagLog.i(\"keylog\""))
        assertTrue(!s.contains("DiagLog.d(\"keylog\""))
    }
}
