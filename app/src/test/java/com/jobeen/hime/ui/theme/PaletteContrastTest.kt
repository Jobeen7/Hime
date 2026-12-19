// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 配色对比度守卫（深审 A 组 P1-2 / D 组配色表修复）：
 * 每套配色深/浅 primary 上的 onPrimary 对比度须 ≥4.5（WCAG AA 正文），
 * 松石绿 #5FC7B8 一格恢复为可选项，默认仍是品牌色（.11 外观不变）。
 */
class PaletteContrastTest {

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance().toDouble()
        val lb = b.luminance().toDouble()
        val (hi, lo) = if (la >= lb) la to lb else lb to la
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun everyPalette_onPrimaryContrastAtLeast45() {
        for (palette in HimePalettes) {
            if (palette.dynamic) continue
            for (primary in listOf(palette.accent, palette.accentLight)) {
                val onPrimary = onPrimaryFor(primary)
                val ratio = contrast(primary, onPrimary)
                assertTrue(
                    "${palette.key} primary=$primary onPrimary=$onPrimary 对比度 $ratio < 4.5",
                    ratio >= 4.5,
                )
            }
        }
    }

    @Test
    fun turquoisePalette_restored_defaultUnchanged() {
        assertEquals("brand", HimePalettes.first().key)
        assertEquals(Color(0xFF5FD3C4), HimePalettes.first().accent)
        val turquoise = HimePalettes.singleOrNull { it.key == "turquoise" }
        assertTrue("松石绿一格缺失", turquoise != null)
        assertEquals(Color(0xFF5FC7B8), turquoise!!.accent)
    }
}
