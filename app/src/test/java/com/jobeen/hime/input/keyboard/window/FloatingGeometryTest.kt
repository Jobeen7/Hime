// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.data.merge.FloatingKeyboard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingGeometryTest {
    private val screenW = 1080
    private val screenH = 2400
    private val contentH = 600

    @Test fun frame_defaultUsesEightyPercentWidthAndContentHeight() {
        val f = FloatingGeometry.frame(FloatingGeometry.Store(), screenW, screenH, contentH)
        assertEquals(864, f.width) // 0.8 * 1080
        assertEquals(contentH, f.height)
        assertTrue(f.x >= FloatingKeyboard.MARGIN && f.y >= FloatingKeyboard.MARGIN)
    }

    @Test fun frame_defaultPositionIsClampedInsideScreen() {
        val f = FloatingGeometry.frame(FloatingGeometry.Store(), screenW, screenH, contentH)
        assertEquals((screenW * FloatingGeometry.DEFAULT_X_RATIO).toInt(), f.x)
        assertEquals((screenH * FloatingGeometry.DEFAULT_Y_RATIO).toInt(), f.y)
    }

    @Test fun frame_storedRatiosRespected() {
        val s = FloatingGeometry.Store(xRatio = 0.25f, yRatio = 0.3f, wRatio = 0.5f, hRatio = 0.25f)
        val f = FloatingGeometry.frame(s, screenW, screenH, contentH)
        assertEquals(270, f.x); assertEquals(720, f.y)
        assertEquals(540, f.width); assertEquals(600, f.height)
    }

    @Test fun frame_extremeRatiosClampedInScreen() {
        val s = FloatingGeometry.Store(xRatio = -0.5f, yRatio = 5f, wRatio = 3f, hRatio = 2f)
        // 负 xRatio 不算已设置（走默认），超大其余钳进屏内
        val f = FloatingGeometry.frame(s, screenW, screenH, contentH)
        assertTrue(f.x >= FloatingKeyboard.MARGIN)
        assertTrue(f.x + f.width <= screenW + FloatingKeyboard.MARGIN)
        assertTrue(f.y + f.height <= screenH + FloatingKeyboard.MARGIN)
    }

    @Test fun frame_rotationScalesByRatio() {
        val s = FloatingGeometry.Store(xRatio = 0.2f, yRatio = 0.2f, wRatio = 0.5f, hRatio = 0.2f)
        val portrait = FloatingGeometry.frame(s, 1080, 2400, contentH)
        val landscape = FloatingGeometry.frame(s, 2400, 1080, 480)
        assertEquals(540, portrait.width); assertEquals(480, portrait.height)
        assertEquals(1200, landscape.width); assertEquals(216, landscape.height)
        assertEquals(216, portrait.x); assertEquals(480, portrait.y)
        assertEquals(480, landscape.x); assertEquals(216, landscape.y)
    }

    @Test fun dragFrame_onlyMovesAndClamps() {
        val base = FloatingKeyboard.Frame(100, 200, 400, 300)
        val moved = FloatingGeometry.dragFrame(base, 50, -80, screenW, screenH)
        assertEquals(150, moved.x); assertEquals(120, moved.y)
        assertEquals(400, moved.width); assertEquals(300, moved.height)
        val clamped = FloatingGeometry.dragFrame(base, -5000, -5000, screenW, screenH)
        assertEquals(FloatingKeyboard.MARGIN, clamped.x)
        assertEquals(FloatingKeyboard.MARGIN, clamped.y)
    }

    @Test fun resizeWidth_heightCoerced() {
        val base = FloatingKeyboard.Frame(0, 0, 400, 300)
        assertEquals(500, FloatingGeometry.resizeWidth(base, 100, screenW))
        assertEquals(FloatingGeometry.MIN_WIDTH_PX, FloatingGeometry.resizeWidth(base, -1000, screenW))
        assertEquals(screenW, FloatingGeometry.resizeWidth(base, 5000, screenW))
    }

    @Test fun resizeHeight_coercedWithReserved() {
        val base = FloatingKeyboard.Frame(0, 0, 400, 300)
        assertEquals(400, FloatingGeometry.resizeHeight(base, 100, screenH, 160))
        assertEquals(FloatingGeometry.MIN_HEIGHT_PX, FloatingGeometry.resizeHeight(base, -1000, screenH, 160))
        assertEquals(screenH - 160, FloatingGeometry.resizeHeight(base, 5000, screenH, 160))
    }

    @Test fun storeOf_roundtripsThroughFrame() {
        val s = FloatingGeometry.Store(xRatio = 0.3f, yRatio = 0.4f, wRatio = 0.6f, hRatio = 0.3f)
        val f = FloatingGeometry.frame(s, screenW, screenH, contentH)
        val back = FloatingGeometry.storeOf(f, screenW, screenH)
        val f2 = FloatingGeometry.frame(back, screenW, screenH, contentH)
        assertEquals(f.x, f2.x); assertEquals(f.y, f2.y)
        assertEquals(f.width, f2.width); assertEquals(f.height, f2.height)
    }

    @Test fun moveHandleAbove_flipsWhenNoRoomOnTop() {
        assertTrue(FloatingGeometry.moveHandleAbove(kbTop = 500, kbH = 600, containerH = 2400, needAbove = 100, needBelow = 120))
        // 顶部不足、下方有空间：翻到下方（false）
        assertFalse(FloatingGeometry.moveHandleAbove(kbTop = 50, kbH = 600, containerH = 2400, needAbove = 100, needBelow = 120))
        // 顶部不足且下方也不够：默认回上方（与参考实现迟滞逻辑同向）
        assertTrue(FloatingGeometry.moveHandleAbove(kbTop = 50, kbH = 2300, containerH = 2400, needAbove = 100, needBelow = 120))
    }
}
