// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 符号选择器弹窗手势状态机（§3.1-11）：
 * 对标来源提交 fb70e52 的 SymbolPanelPopupGestureTest 两条用例
 * （滑动选＋抬手提交；离开消耗＋抬手不提交），在纯状态机层复现；
 * 板级触摸接线本身需 View/MotionEvent，走真机验收。
 *
 * 步距口径（与 BaseKeyboard 长按弹窗同款）：itemStep=46f，
 * 抖动=半步 23f；位移步数：[0,23)→0，[23,69)→1，[69,115)→2。
 */
class SymbolPopupGestureTest {

    private fun gesture() = SymbolPopupGesture()

    // ── start ──

    @Test
    fun start_threeCells_returnsInitialIndex() {
        val g = gesture()
        assertEquals(0, g.start(listOf("✓", "✕", "★"), 0, 46f))
        assertTrue(g.isActive)
        assertEquals(0, g.currentHighlight)
    }

    @Test
    fun start_initialIndexOutOfRange_isCoerced() {
        val g = gesture()
        assertEquals(2, g.start(listOf("✓", "✕", "★"), 5, 46f))
        assertEquals(2, g.currentHighlight)
    }

    @Test
    fun start_emptyCells_returnsNullAndInactive() {
        val g = gesture()
        assertNull(g.start(emptyList(), 0, 46f))
        assertFalse(g.isActive)
    }

    @Test
    fun start_nonPositiveStep_returnsNull() {
        val g = gesture()
        assertNull(g.start(listOf("✓", "✕"), 0, 0f))
        assertFalse(g.isActive)
    }

    // ── 滑动选（来源用例 1：滑动选＋抬手提交）──

    @Test
    fun move_withinJitter_staysOnInitial() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out = g.move(10f)
        assertEquals(0, out.highlight)
        assertFalse(out.consumed)
        assertEquals(0, g.currentHighlight)
    }

    @Test
    fun move_pastJitter_selectsNext() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out = g.move(23f)
        assertEquals(1, out.highlight)
        assertFalse(out.consumed)
    }

    @Test
    fun move_twoSteps_selectsThird() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out = g.move(69f)
        assertEquals(2, out.highlight)
        assertFalse(out.consumed)
    }

    @Test
    fun move_leftFromMiddle_selectsPrevious() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 1, 46f)
        val out = g.move(-23f)
        assertEquals(0, out.highlight)
        assertFalse(out.consumed)
    }

    @Test
    fun up_afterSlideInside_commitsNewHighlight() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        g.move(23f)
        assertEquals(1, g.up(consumed = false))
        assertFalse(g.isActive)
    }

    @Test
    fun up_withoutMove_commitsInitial() {
        // 长按后直接抬手：提交初始选中项（与 BaseKeyboard 接线轮 R6 同口径）。
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        assertEquals(0, g.up(consumed = false))
        assertFalse(g.isActive)
    }

    // ── 离开消耗（来源用例 2：离开弹窗消耗手势，抬手不提交）──

    @Test
    fun move_outOfBounds_returnsNullAndConsumed() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out = g.move(115f)
        assertNull(out.highlight)
        assertTrue(out.consumed)
        assertNull(g.currentHighlight)
    }

    @Test
    fun move_leftOutOfBoundsFromFirst_isConsumed() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out = g.move(-23f)
        assertNull(out.highlight)
        assertTrue(out.consumed)
    }

    @Test
    fun up_afterLeaving_consumedDoesNotCommit() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        g.move(115f)
        assertNull(g.up(consumed = true))
        assertFalse(g.isActive)
    }

    @Test
    fun up_consumedFlagWinsOverHighlight() {
        // 调用方已判消耗时即使高亮在界内也不提交（来源 Up consumed=true 口径）。
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        g.move(23f)
        assertNull(g.up(consumed = true))
        assertFalse(g.isActive)
    }

    @Test
    fun move_backInsideAfterLeaving_recoversHighlight() {
        // 回界内恢复后抬手照常提交恢复格（与 BaseKeyboard 接线轮 R6 同口径）。
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        val out1 = g.move(115f)
        assertNull(out1.highlight)
        val out2 = g.move(30f)
        assertEquals(1, out2.highlight)
        assertFalse(out2.consumed)
        assertEquals(1, g.up(consumed = false))
    }

    // ── 单格与复位 ──

    @Test
    fun move_singleCell_farSlideCancels() {
        val g = gesture()
        g.start(listOf("✓"), 0, 46f)
        val out = g.move(69f)
        assertNull(out.highlight)
        assertTrue(out.consumed)
        assertNull(g.up(consumed = true))
    }

    @Test
    fun cancel_resetsState() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        g.move(23f)
        g.cancel()
        assertFalse(g.isActive)
        assertNull(g.currentHighlight)
    }

    @Test
    fun up_resetsState_evenWhenNothingToCommit() {
        val g = gesture()
        g.start(listOf("✓", "✕", "★"), 0, 46f)
        g.move(115f)
        assertNull(g.up(consumed = true))
        assertFalse(g.isActive)
        assertNull(g.currentHighlight)
    }

    @Test
    fun move_whenInactive_isConsumedNull() {
        val g = gesture()
        val out = g.move(50f)
        assertNull(out.highlight)
        assertTrue(out.consumed)
    }
}
