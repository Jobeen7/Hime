package com.jobeen.hime.skin.model

import com.jobeen.hime.input.keyboard.window.resolveHeightPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 高度决议优先级：布局专用 > 横屏专属 > 通用 > App 默认；
 * 窗口实测（方向、快照）走真机验收。
 */
class LandscapeHeightTest {



    private fun base(geometry: String): String =
        "{\"formatVersion\": 3, \"styles\": {\"keyBackground\": \"#FFFFFFFF\"}, " +
            "\"stylesDark\": {\"keyBackground\": \"#FF222222\"}, \"geometry\": {$geometry}}"



    @Test
    fun resolvePrefersLayoutThenLandscapeThenSkinThenApp() {
        // 布局专用最高。
        assertEquals(
            55,
            resolveHeightPercent(55, 30, 45, true, 40, 50),
        )
        // 横屏：专属 > 通用 > App 横屏。
        assertEquals(
            45,
            resolveHeightPercent(null, 30, 45, true, 40, 50),
        )
        assertEquals(
            30,
            resolveHeightPercent(null, 30, null, true, 40, 50),
        )
        assertEquals(
            50,
            resolveHeightPercent(null, null, null, true, 40, 50),
        )
        // 竖屏：专属不生效，通用 > App 竖屏。
        assertEquals(
            30,
            resolveHeightPercent(null, 30, 45, false, 40, 50),
        )
        assertEquals(
            40,
            resolveHeightPercent(null, null, null, false, 40, 50),
        )
    }

    @Test fun exportClampedToDirectionDomain() {
        // M-R5：contentHeight 出口按方向钳制（竖屏上限 50、横屏
        // 上限 70，与滑杆域同口径；异常值不得算出超屏高键盘）。
        assertEquals(50, resolveHeightPercent(150, null, null, false, 40, 50))
        assertEquals(50, resolveHeightPercent(null, 200, null, false, 40, 50))
        assertEquals(70, resolveHeightPercent(150, null, null, true, 40, 50))
        assertEquals(20, resolveHeightPercent(null, null, null, false, 5, 50))
        assertEquals(20, resolveHeightPercent(0, null, null, false, 40, 50))
        assertEquals(20, resolveHeightPercent(null, null, null, true, 40, 5))
    }
}
