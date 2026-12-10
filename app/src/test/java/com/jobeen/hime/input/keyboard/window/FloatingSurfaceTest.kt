// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingSurfaceTest {

    @Test fun effectiveMinWidthPxTakesLargerOfAbsoluteAndPercent() {
        // 参考宽 1080、密度 2.5：160dp = 400px，40% = 432px，取 432
        assertEquals(432, FloatingSurface.effectiveMinWidthPx(1080, 2.5f))
        // 参考宽 720、密度 2.0：160dp = 320px，40% = 288px，取 320
        assertEquals(320, FloatingSurface.effectiveMinWidthPx(720, 2.0f))
        assertEquals(0, FloatingSurface.effectiveMinWidthPx(0, 2.5f))
        assertEquals(0, FloatingSurface.effectiveMinWidthPx(1080, 0f))
    }

    @Test fun effectiveMinWidthNeverBelowFortyPercent() {
        // 窄屏到超宽屏：生效下限恒 ≥ 参考宽度的 40%
        for (ref in listOf(360, 720, 1080, 1440, 2400)) {
            val min = FloatingSurface.effectiveMinWidthPx(ref, 2.5f)
            assertTrue("ref=$ref min=$min", min * 100 >= ref * 40)
        }
        assertFalse(FloatingSurface.effectiveMinWidthPx(1080, 2.5f) < 432)
    }
}
