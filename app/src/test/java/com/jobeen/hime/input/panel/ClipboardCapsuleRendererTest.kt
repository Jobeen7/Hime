// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import com.jobeen.hime.engine.data.EngineMessage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.1-17 剪贴板胶囊（渲染器几何）：候选条首位胶囊点按发
 * ClipboardCapsule；无胶囊／越过胶囊／滚出胶囊时不发。
 * hitTest 为纯几何，可单测（与 PredictCloseTest 同口径）。
 * 注：落到首位候选的断言须先 draw() 填 lastPills，单测无
 * Context 调不动 draw()，故此处只断言胶囊侧的发／不发边界；
 * 候选命中本身是既有行为，不由本项改动。
 *
 * RED：ComposingRenderer.capsuleText 与 TouchResult.ClipboardCapsule
 * 尚不存在，本文件编译即失败；GREEN 后逐条过。
 *
 * 几何（density=2f、width=1000、height=200）：左内边距 24px，
 * 无图标＋单测测宽为 0 时胶囊宽 = pillPad×2 = 32px，占 [24, 56]；
 * 首位候选药丸自胶囊后起排。y=100 落在药丸带 [66, 134] 内。
 */
class ClipboardCapsuleRendererTest {

    private val candidates = listOf(
        EngineMessage.Candidate(index = 0, text = "你好"),
    )

    private fun renderer(capsuleText: String?, expandLeft: Boolean = false) =
        ComposingRenderer(
            candidates = candidates,
            expandDrawable = null,
            horizontalPaddingDp = 8f,
            expandLeft = expandLeft,
            capsuleText = capsuleText,
        )

    @Test
    fun capsuleTapReturnsClipboardCapsule() {
        val result = renderer(capsuleText = "hello")
            .hitTest(40f, 100f, 1000, 200, 0f, false, 2f)
        assertTrue(result is KawaiiPanel.TouchResult.ClipboardCapsule)
    }

    @Test
    fun noCapsuleDoesNotFireCapsuleResult() {
        // 无胶囊时同一位置不发 ClipboardCapsule（未绘制时 lastPills
        // 为空、命中返回 null；有绘制时落到首位候选）。
        val result = renderer(capsuleText = null)
            .hitTest(40f, 100f, 1000, 200, 0f, false, 2f)
        assertFalse(result is KawaiiPanel.TouchResult.ClipboardCapsule)
    }

    @Test
    fun capsuleTapOnLeftEdgeLayout() {
        // 左钮布局：药丸区起点 120px，胶囊占 [120, 152]。
        val result = renderer(capsuleText = "hello", expandLeft = true)
            .hitTest(136f, 100f, 1000, 200, 0f, false, 2f)
        assertTrue(result is KawaiiPanel.TouchResult.ClipboardCapsule)
    }

    @Test
    fun tapBeyondCapsuleDoesNotFireCapsuleResult() {
        // 有胶囊时 80px 已越过胶囊右缘（56px），不发 ClipboardCapsule；
        // 有绘制时该点落在自胶囊后起排的首位候选药丸内（[68, 100]）。
        val result = renderer(capsuleText = "hello")
            .hitTest(80f, 100f, 1000, 200, 0f, false, 2f)
        assertFalse(result is KawaiiPanel.TouchResult.ClipboardCapsule)
    }

    @Test
    fun capsuleHitRespectsScrollX() {
        // 胶囊随条带滚动：scrollX=100 时 x=40 的内容坐标为 -60，
        // 不在胶囊 [24, 56] 内；x=140 的内容坐标 40 才命中。
        val scrolled = renderer(capsuleText = "hello")
            .hitTest(40f, 100f, 1000, 200, 100f, false, 2f)
        assertFalse(scrolled is KawaiiPanel.TouchResult.ClipboardCapsule)
        val hit = renderer(capsuleText = "hello")
            .hitTest(140f, 100f, 1000, 200, 100f, false, 2f)
        assertTrue(hit is KawaiiPanel.TouchResult.ClipboardCapsule)
    }
}
