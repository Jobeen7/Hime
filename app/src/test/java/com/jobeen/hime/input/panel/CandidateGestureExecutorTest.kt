// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateGestureExecutorTest {

    private val candidates = listOf("你", "好", "吗")

    @Test fun pressFirstCommitsFirst() {
        assertEquals(
            CandidateGestureExecutor.Outcome.Commit(0),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.PRESS_FIRST, candidates),
        )
    }

    @Test fun pressLastCommitsLast() {
        assertEquals(
            CandidateGestureExecutor.Outcome.Commit(2),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.PRESS_LAST, candidates),
        )
    }

    @Test fun swipeUpSelectsFocusedOrFirst() {
        assertEquals(
            CandidateGestureExecutor.Outcome.Commit(1),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.SELECT, candidates, focusedIndex = 1),
        )
        assertEquals(
            CandidateGestureExecutor.Outcome.Commit(0),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.SELECT, candidates, focusedIndex = -1),
        )
        assertEquals(
            CandidateGestureExecutor.Outcome.Commit(0),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.SELECT, candidates, focusedIndex = 99),
        )
    }

    @Test fun swipeDownDemotesFocused() {
        assertEquals(
            CandidateGestureExecutor.Outcome.Demote("好"),
            CandidateGestureExecutor.execute(FloatingCandidatePolicy.Gesture.LOWER_WEIGHT, candidates, focusedIndex = 1),
        )
    }

    @Test fun emptyCandidatesAreNone() {
        for (g in FloatingCandidatePolicy.Gesture.entries) {
            assertEquals(
                CandidateGestureExecutor.Outcome.None,
                CandidateGestureExecutor.execute(g, emptyList()),
            )
        }
    }

    @Test fun demotionsSinkButKeep() {
        val reordered = CandidateGestureExecutor.applyDemotions(
            candidates, mapOf("你" to 1),
        )
        assertEquals(listOf("好", "吗", "你"), reordered)
        // 未降权的保持原相对顺序；降权组内同样稳定。
        assertEquals(
            listOf("吗", "你", "好"),
            CandidateGestureExecutor.applyDemotions(candidates, mapOf("你" to 1, "好" to 2)),
        )
        assertEquals(candidates, CandidateGestureExecutor.applyDemotions(candidates, emptyMap()))
    }

    @Test fun longPressCommitsOnlyWhenFloating() {
        assertTrue(CandidateGestureExecutor.longPressCommits(floatingActive = true))
        assertFalse(CandidateGestureExecutor.longPressCommits(floatingActive = false))
    }
}
