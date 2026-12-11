// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * m8/m-12：decideWindowBackgroundApply 去留判定（纯函数，JVM 可单测）。
 * 红→绿：先写失败测试，再把 applyWindowBackground 的回调改成
 * when (decideWindowBackgroundApply(...)) 并给丢弃分支记 DiagLog。
 */
class WindowBackgroundDecisionTest {

    @Test
    fun `bitmap present and assets match applies`() {
        assertEquals(
            KeyboardWindowView.WindowBackgroundDecision.APPLY,
            KeyboardWindowView.decideWindowBackgroundApply(
                bitmapNull = false,
                requestedAsset = "a.png",
                currentAsset = "a.png",
                effectiveAsset = "a.png",
            ),
        )
    }

    @Test
    fun `null bitmap is decode failure`() {
        assertEquals(
            KeyboardWindowView.WindowBackgroundDecision.DECODE_FAILED,
            KeyboardWindowView.decideWindowBackgroundApply(
                bitmapNull = true,
                requestedAsset = "a.png",
                currentAsset = "a.png",
                effectiveAsset = "a.png",
            ),
        )
    }

    @Test
    fun `asset changed since request is stale`() {
        assertEquals(
            KeyboardWindowView.WindowBackgroundDecision.STALE,
            KeyboardWindowView.decideWindowBackgroundApply(
                bitmapNull = false,
                requestedAsset = "a.png",
                currentAsset = "b.png",
                effectiveAsset = "a.png",
            ),
        )
    }

    @Test
    fun `effective asset changed is stale`() {
        assertEquals(
            KeyboardWindowView.WindowBackgroundDecision.STALE,
            KeyboardWindowView.decideWindowBackgroundApply(
                bitmapNull = false,
                requestedAsset = "a.png",
                currentAsset = "a.png",
                effectiveAsset = "b.png",
            ),
        )
    }
}
