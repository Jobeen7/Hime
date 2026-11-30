// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 空格滑行移光标的起步判定（C20）：14dp 起步、横向占优、门控齐全。 */
class SpaceCursorDragPolicyTest {

    @Test
    fun horizontalSlidesStartPastFourteenDpInEitherDirection() {
        for (direction in listOf(-1, 1)) {
            assertFalse(starts(dxDp = direction * 13.99f))
            // 恰好 14dp 仍算抖动（空格本键起步用严格大于）。
            assertFalse(starts(dxDp = direction * 14f))
            assertTrue(starts(dxDp = direction * 14.01f))
            assertTrue(starts(dxDp = direction * 30f, dyDp = -29f))
        }
    }

    @Test
    fun verticalAndDiagonalSlidesDoNotStart() {
        assertFalse(starts(dxDp = 14.01f, dyDp = 14.01f))
        assertFalse(starts(dxDp = -14.01f, dyDp = -14.01f))
        assertFalse(starts(dxDp = 14.01f, dyDp = 15f))
        assertFalse(starts(dxDp = 0f, dyDp = 30f))
    }

    @Test
    fun disabledSettingIdleOverlayAndVoiceOwnerKeepTheGestureOut() {
        assertFalse(starts(settingOn = false))
        assertFalse(starts(isIdle = false))
        assertFalse(starts(ownsSidewaysGesture = true))
    }

    @Test
    fun plainHorizontalSlideStarts() {
        assertTrue(starts())
    }

    private fun starts(
        settingOn: Boolean = true,
        isIdle: Boolean = true,
        ownsSidewaysGesture: Boolean = false,
        dxDp: Float = 30f,
        dyDp: Float = 0f,
    ): Boolean =
        SpaceCursorDragPolicy.starts(settingOn, isIdle, ownsSidewaysGesture, dxDp, dyDp)
}
