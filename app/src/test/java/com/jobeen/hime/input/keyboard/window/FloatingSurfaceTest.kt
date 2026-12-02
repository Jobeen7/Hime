// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingSurfaceTest {

    @Test fun zOrderStrictlyIncreasing() {
        assertTrue(FloatingSurface.zOrderValid())
        assertEquals(8f, FloatingSurface.elevationDp(FloatingSurface.Layer.KEYBOARD), 0.001f)
        assertEquals(12f, FloatingSurface.elevationDp(FloatingSurface.Layer.PREEDIT), 0.001f)
        assertEquals(24f, FloatingSurface.elevationDp(FloatingSurface.Layer.POPUP), 0.001f)
    }

    @Test fun minWidthPercentIsForty() {
        assertEquals(40, FloatingSurface.MIN_WIDTH_PERCENT)
        assertEquals(40, FloatingSurface.clampWidthPercent(20))
        assertEquals(40, FloatingSurface.clampWidthPercent(40))
        assertEquals(72, FloatingSurface.clampWidthPercent(72))
        assertEquals(100, FloatingSurface.clampWidthPercent(120))
    }

    @Test fun widthPercentForLayoutSurvivesRotation() {
        // 参考宽 1080（短边）：竖屏窗 1080 时 80% 仍是 80；
        // 横屏窗 2400 时同一设置换算成 36%，物理宽度仍是 864px。
        assertEquals(80, FloatingSurface.widthPercentForLayout(80, 1080, 1080))
        assertEquals(36, FloatingSurface.widthPercentForLayout(80, 1080, 2400))
        assertEquals(100, FloatingSurface.widthPercentForLayout(80, 0, 1080))
        assertEquals(100, FloatingSurface.widthPercentForLayout(80, 1080, 0))
    }

    @Test fun minWidthPercentForOnlyBitesOnWideWindows() {
        // 参考宽 1080、密度 2.5：160dp = 400px，占 37%——低于 40% 下限，不生效
        assertEquals(37, FloatingSurface.minWidthPercentFor(160, 1080, 2.5f))
        // 参考宽 2400（横屏短边仍是 1080？此处取宽窗口参考 2400）：400px 占 17%
        assertEquals(17, FloatingSurface.minWidthPercentFor(160, 2400, 2.5f))
        assertEquals(1, FloatingSurface.minWidthPercentFor(160, 0, 2.5f))
        assertEquals(1, FloatingSurface.minWidthPercentFor(160, 1080, 0f))
    }

    @Test fun resizedPercentClamps() {
        assertEquals(60, FloatingSurface.resizedPercent(50, 500, 100f, 40, 100))
        assertEquals(40, FloatingSurface.resizedPercent(50, 500, -500f, 40, 100))
        assertEquals(100, FloatingSurface.resizedPercent(50, 500, 1000f, 40, 100))
    }

    @Test fun scaleXYAreAbsoluteStepRatios() {
        assertEquals(0.5f, FloatingSurface.floatingScaleX(50, 100), 0.001f)
        assertEquals(1f, FloatingSurface.floatingScaleX(80, 0), 0.001f)
        assertEquals(1.25f, FloatingSurface.floatingScaleY(100, 80), 0.001f)
        assertEquals(1f, FloatingSurface.floatingScaleY(80, 0), 0.001f)
    }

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
