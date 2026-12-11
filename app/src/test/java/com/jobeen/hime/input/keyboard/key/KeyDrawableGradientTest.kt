// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * m3：StyledKeyDrawable.gradientStops 归一化（纯函数，JVM 可单测）。
 * 红→绿：先写失败测试，再修 shaderFor 用该 helper（见 KeyDrawable.kt）。
 */
class KeyDrawableGradientTest {

    @Test
    fun `matching positions are kept`() {
        val (colors, positions) = StyledKeyDrawable.gradientStops(
            listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()),
            listOf(0f, 1f),
        )
        assertArrayEquals(intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()), colors)
        assertArrayEquals(floatArrayOf(0f, 1f), positions!!, 0f)
    }

    @Test
    fun `length mismatch drops positions`() {
        val (_, positions) = StyledKeyDrawable.gradientStops(
            listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt()),
            listOf(0f, 1f),
        )
        assertNull(positions)
    }

    @Test
    fun `out of range positions are dropped`() {
        val (_, positions) = StyledKeyDrawable.gradientStops(
            listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()),
            listOf(-0.1f, 1f),
        )
        assertNull(positions)
    }

    @Test
    fun `non increasing positions are dropped`() {
        val (_, positions) = StyledKeyDrawable.gradientStops(
            listOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt()),
            listOf(0.6f, 0.5f),
        )
        assertNull(positions)
    }

    @Test
    fun `single color is duplicated`() {
        val (colors, positions) = StyledKeyDrawable.gradientStops(
            listOf(0xFFFF0000.toInt()),
            listOf(0f),
        )
        assertArrayEquals(intArrayOf(0xFFFF0000.toInt(), 0xFFFF0000.toInt()), colors)
        assertNull(positions)
    }

    @Test
    fun `empty colors fall back to transparent pair`() {
        val (colors, positions) = StyledKeyDrawable.gradientStops(emptyList(), null)
        assertEquals(2, colors.size)
        assertEquals(0, colors[0])
        assertEquals(0, colors[1])
        assertNull(positions)
    }
}
