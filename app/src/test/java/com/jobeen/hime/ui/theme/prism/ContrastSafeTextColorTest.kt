// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.theme.prism

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContrastSafeTextColorTest {
    @Test fun lightSurfaceDoesNotKeepAWhiteForegroundFromTheOtherColorMode() {
        val text = contrastSafeTextColor(Color(0xFFE2E3E6), Color.White)
        assertEquals(Color.Black, text)
        assertTrue(ratio(text, Color(0xFFE2E3E6)) >= 4.5f)
    }

    @Test fun darkSurfaceSelectsLightForegroundAndKeepsPassingBrandColors() {
        val dark = Color(0xFF171B20)
        assertEquals(Color.White, contrastSafeTextColor(dark, Color.Black))
        val brand = Color(0xFF005A52)
        assertEquals(brand, contrastSafeTextColor(Color.White, brand))
    }

    private fun ratio(first: Color, second: Color): Float {
        fun linear(color: Color): Float {
            fun channel(value: Float): Float = if (value <= .04045f) value / 12.92f else Math.pow(((value + .055f) / 1.055f).toDouble(), 2.4).toFloat()
            return .2126f * channel(color.red) + .7152f * channel(color.green) + .0722f * channel(color.blue)
        }
        val high = maxOf(linear(first), linear(second))
        val low = minOf(linear(first), linear(second))
        return (high + .05f) / (low + .05f)
    }
}
