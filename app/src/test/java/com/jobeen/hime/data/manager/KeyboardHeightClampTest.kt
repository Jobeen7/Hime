// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.manager

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * M-R5：App 设置百分率读写钳制到设置页滑杆域（竖屏 20–50、横屏
 * 30–70）；备份恢复／异常 prefs 值（0、负数、300）不得算出 0 高或
 * 超屏高的键盘。纯钳制函数单测；读写本身走 CI。
 */
class KeyboardHeightClampTest {

    @Test fun portrait_clampedTo20_50() {
        assertEquals(20, KeyboardManager.Keyboard.clampHeightPercent(0, false))
        assertEquals(20, KeyboardManager.Keyboard.clampHeightPercent(-5, false))
        assertEquals(50, KeyboardManager.Keyboard.clampHeightPercent(300, false))
        assertEquals(24, KeyboardManager.Keyboard.clampHeightPercent(24, false))
        assertEquals(50, KeyboardManager.Keyboard.clampHeightPercent(50, false))
    }

    @Test fun landscape_clampedTo30_70() {
        assertEquals(30, KeyboardManager.Keyboard.clampHeightPercent(0, true))
        assertEquals(30, KeyboardManager.Keyboard.clampHeightPercent(-5, true))
        assertEquals(70, KeyboardManager.Keyboard.clampHeightPercent(300, true))
        assertEquals(44, KeyboardManager.Keyboard.clampHeightPercent(44, true))
        assertEquals(70, KeyboardManager.Keyboard.clampHeightPercent(70, true))
    }
}
