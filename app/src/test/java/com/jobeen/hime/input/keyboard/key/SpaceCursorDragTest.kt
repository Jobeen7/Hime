// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 空格滑行移光标的计步（C20）：步进、快慢迟滞、振动节流、起步与复位。 */
class SpaceCursorDragTest {

    private val step = SpaceCursorDrag.STEP_DP

    @Test
    fun aCharacterCostsTwentyFourDpSlowTwelveDpFast() {
        assertEquals(24f, SpaceCursorDrag.STEP_DP, 0f)
        assertTrue(SpaceCursorDrag.FAST_STEP_DP < SpaceCursorDrag.STEP_DP)
        assertEquals(12f, SpaceCursorDrag.FAST_STEP_DP, 0f)
    }

    @Test
    fun theCaretMovesOneCharacterPerStepOfTravel() {
        assertEquals(0, SpaceCursorDrag.wholeSteps(step * 0.9f, step))
        assertEquals(1, SpaceCursorDrag.wholeSteps(step, step))
        assertEquals(1, SpaceCursorDrag.wholeSteps(step * 1.6f, step))
        assertEquals(-1, SpaceCursorDrag.wholeSteps(-step * 1.2f, step))
        assertEquals(3, SpaceCursorDrag.wholeSteps(step * 3.1f, step))
    }

    @Test
    fun aFastDragCostsLessTravelPerCharacterButNeverSkipsOne() {
        val fastStep = SpaceCursorDrag.FAST_STEP_DP
        assertEquals(1, SpaceCursorDrag.wholeSteps(fastStep * 1.6f, fastStep))
    }

    @Test
    fun speedSwitchesWithHysteresis() {
        // 12dp 一帧（750dp/s）仍是慢推；20dp 一帧是快甩。
        assertFalse(SpaceCursorDrag.fast(false, distanceDp = 12f, elapsedMs = 16L))
        assertTrue(SpaceCursorDrag.fast(false, distanceDp = 20f, elapsedMs = 16L))
        // 稍慢仍快；真慢下来才回慢步。
        assertTrue(SpaceCursorDrag.fast(true, distanceDp = 12f, elapsedMs = 16L))
        assertFalse(SpaceCursorDrag.fast(true, distanceDp = 6f, elapsedMs = 16L))
        // 同一时刻的两次采样不说明速度。
        assertTrue(SpaceCursorDrag.fast(true, distanceDp = 0f, elapsedMs = 0L))
    }

    @Test
    fun ticksAreThrottledTo30Ms() {
        assertFalse(SpaceCursorDrag.tickDue(now = 1_020L, lastTick = 1_000L))
        assertTrue(SpaceCursorDrag.tickDue(now = 1_030L, lastTick = 1_000L))
    }

    // ---- 状态机：按压序列（density = 1，即 px == dp） ----

    private fun drag(): SpaceCursorDrag = SpaceCursorDrag().also { it.onDown(100f, 50f, 1f) }

    private fun SpaceCursorDrag.moveTo(x: Float, y: Float = 50f, nowMs: Long = 1_000L) =
        onMove(x, y, nowMs, settingOn = true, isIdle = true)

    @Test
    fun jitterBelowFourteenDpDoesNotStartAndDoesNotConsume() {
        val d = drag()
        val r = d.moveTo(110f)
        assertFalse(r.entered)
        assertFalse(r.consumed)
        assertEquals(0, r.steps)
        assertFalse(d.isStarted)
    }

    @Test
    fun slidePastFourteenDpEntersButMovesNothingBeforeOneStep() {
        val d = drag()
        val r = d.moveTo(115f)
        assertTrue(r.entered)
        assertTrue(r.consumed)
        assertEquals(0, r.steps)
        assertTrue(d.isStarted)
    }

    @Test
    fun enteringMoveCountsItsFullTravel() {
        val d = drag()
        // 起步 MOVE 本身走了 30dp：起步 + 1 字（24dp/字），余 6dp 留下。
        val r = d.moveTo(130f)
        assertTrue(r.entered)
        assertEquals(1, r.steps)
        assertFalse(r.tick)
    }

    @Test
    fun leftoverTravelCarriesIntoTheNextMove() {
        val d = drag()
        assertEquals(1, d.moveTo(130f).steps)
        // 余 6dp + 新走 10dp = 16dp，不足一步。
        assertEquals(0, d.moveTo(140f, nowMs = 1_100L).steps)
        // 余 16dp + 新走 10dp = 26dp，满一步。
        assertEquals(1, d.moveTo(150f, nowMs = 1_200L).steps)
    }

    @Test
    fun draggingBackMovesTheCaretBack() {
        val d = drag()
        assertEquals(1, d.moveTo(130f).steps)
        assertEquals(-1, d.moveTo(100f, nowMs = 1_100L).steps)
    }

    @Test
    fun verticalDominantSlideNeverStarts() {
        val d = drag()
        val r = d.moveTo(110f, y = 80f)
        assertFalse(r.entered)
        assertFalse(r.consumed)
        assertFalse(d.isStarted)
    }

    @Test
    fun voiceOwnedPressNeverStarts() {
        val d = drag()
        d.markVoiceOwned()
        val r = d.moveTo(160f)
        assertFalse(r.entered)
        assertFalse(r.consumed)
        assertFalse(d.isStarted)
    }

    @Test
    fun fastDragUsesTwelveDpStepsAfterTheFirstMove() {
        val d = drag()
        // 第一 MOVE：30dp 甩过，起步 + 慢步 1 字。
        assertEquals(1, d.moveTo(130f, nowMs = 1_000L).steps)
        // 第二 MOVE：10ms 内又走 36dp（3.6dp/ms，快）→ 12dp/字，3 字。
        val r = d.moveTo(166f, nowMs = 1_010L)
        assertEquals(3, r.steps)
    }

    @Test
    fun ticksThrottleAcrossMoves() {
        val d = drag()
        // 起步 MOVE：1 字，不振（起步振占了 30ms 窗口）。
        val first = d.moveTo(130f, nowMs = 1_000L)
        assertEquals(1, first.steps)
        assertFalse(first.tick)
        // 20ms 后再甩 30dp：快滑 12dp/字，余 36dp → 3 字，
        // 仍在 30ms 窗口内，不振。
        val soon = d.moveTo(160f, nowMs = 1_020L)
        assertEquals(3, soon.steps)
        assertFalse(soon.tick)
        // 40ms 后再走 30dp：仍快滑 → 2 字，已出窗口，振。
        val later = d.moveTo(190f, nowMs = 1_060L)
        assertEquals(2, later.steps)
        assertTrue(later.tick)
    }

    @Test
    fun resetEndsThePressAndTheNextPressStartsFresh() {
        val d = drag()
        assertTrue(d.moveTo(130f).entered)
        d.reset()
        assertFalse(d.isStarted)
        d.onDown(100f, 50f, 1f)
        assertFalse(d.moveTo(110f).consumed)
        assertTrue(d.moveTo(130f).entered)
    }
}
