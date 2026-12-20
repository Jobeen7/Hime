// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * 面板配色对比度程序化断言（2026-12-21 录屏：候选展开面板浅白块、
 * 深蓝字压红底看不清）。全部内置主题逐套核：候选文字/候选底、
 * 工具栏文字/面板底、键字/键面、功能键字/功能键面、药丸字/药丸底。
 * 半透明色先与下层底合成再算 WCAG 对比度，阈值 3:1（大字号）。
 */
class PanelContrastTest {

    private fun composite(fg: Int, bg: Int): Int {
        val a = ((fg ushr 24) and 0xFF) / 255.0
        fun ch(shift: Int): Int {
            val f = (fg shr shift) and 0xFF
            val b = (bg shr shift) and 0xFF
            return (f * a + b * (1 - a)).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun luminance(argb: Int): Double {
        fun ch(shift: Int): Double {
            val v = ((argb shr shift) and 0xFF) / 255.0
            return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    private fun ratio(fg: Int, bg: Int): Double {
        val l1 = luminance(composite(fg, bg))
        val l2 = luminance(bg)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    @Test
    fun allPresets_panelAndKeyTextContrast() {
        val failures = mutableListOf<String>()
        for (theme in KeyboardThemePresets.ALL) {
            val c = theme.colors
            val panelBg = composite(c.panel.background, c.background)
            val candidateBg = composite(c.panel.candidateBackground, panelBg)
            val pairs = listOf(
                "candidateText" to (c.panel.candidateText to candidateBg),
                "toolbarText" to (c.panel.toolbarText to panelBg),
                "toolbarIcon" to (c.panel.toolbarIcon to panelBg),
                "keyText" to (c.keyText to composite(c.keyBackground, c.background)),
                "specialKeyText" to
                    (c.specialKeyText to composite(c.specialKeyBackground, c.background)),
                "pinnerText" to (c.pinner.textColor to composite(c.pinner.background, c.background)),
            )
            for ((name, pair) in pairs) {
                val r = ratio(pair.first, pair.second)
                if (r < 3.0) failures += "${theme.id} $name ratio=%.2f".format(r)
            }
        }
        assertTrue("contrast failures: $failures", failures.isEmpty())
    }
}
