// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * m3：禁用字色——原色 alpha 乘 0.38（Android 禁用文字惯用透明度），
 * RGB 不动；纯整数运算。
 */
class DisabledTextColorTest {

    @Test
    fun `opaque color dims to 38 percent alpha`() {
        // 0xFF * 0.38 = 96.9 → 96 (0x60)。
        assertEquals(0x60112233, disabledTextColor(0xFF112233.toInt()))
    }

    @Test
    fun `rgb channels unchanged and transparent stays transparent`() {
        assertEquals(0x60123456, disabledTextColor(0xFF123456.toInt()))
        assertEquals(0x00FF00FF.toInt(), disabledTextColor(0x00FF00FF.toInt()))
    }
}
