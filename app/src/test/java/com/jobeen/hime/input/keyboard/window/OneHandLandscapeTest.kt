// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OneHandLandscapeTest {

    @Test fun modeIntRoundTrips() {
        assertEquals(0, OneHandMode.OFF.toInt())
        assertEquals(1, OneHandMode.LEFT.toInt())
        assertEquals(2, OneHandMode.RIGHT.toInt())
        assertEquals(OneHandMode.OFF, OneHandMode.fromInt(0))
        assertEquals(OneHandMode.LEFT, OneHandMode.fromInt(1))
        assertEquals(OneHandMode.RIGHT, OneHandMode.fromInt(2))
        assertEquals(OneHandMode.OFF, OneHandMode.fromInt(99))
        assertEquals(OneHandMode.OFF, OneHandMode.fromInt(-1))
    }

    @Test fun nextCyclesBothSidesByDefault() {
        assertEquals(OneHandMode.LEFT, OneHandMode.next(OneHandMode.OFF))
        assertEquals(OneHandMode.RIGHT, OneHandMode.next(OneHandMode.LEFT))
        assertEquals(OneHandMode.OFF, OneHandMode.next(OneHandMode.RIGHT))
    }

    @Test fun nextTogglesSingleSide() {
        assertEquals(OneHandMode.LEFT, OneHandMode.next(OneHandMode.OFF, OneHandMode.LEFT))
        assertEquals(OneHandMode.OFF, OneHandMode.next(OneHandMode.LEFT, OneHandMode.LEFT))
        assertEquals(OneHandMode.RIGHT, OneHandMode.next(OneHandMode.OFF, OneHandMode.RIGHT))
        assertEquals(OneHandMode.OFF, OneHandMode.next(OneHandMode.RIGHT, OneHandMode.RIGHT))
        // 单侧切换被另一侧按下时切到该侧
        assertEquals(OneHandMode.RIGHT, OneHandMode.next(OneHandMode.LEFT, OneHandMode.RIGHT))
    }

    @Test fun oneHandFrameDocksWithMargin() {
        // 屏宽 1080、默认 0.8：宽 864，左贴边 x=8，右贴边 x=1080−864−8=208
        val (leftX, leftW) = oneHandFrame(OneHandMode.LEFT, 1080)
        assertEquals(8, leftX)
        assertEquals(864, leftW)
        val (rightX, rightW) = oneHandFrame(OneHandMode.RIGHT, 1080)
        assertEquals(208, rightX)
        assertEquals(864, rightW)
        // 关时全宽
        assertEquals(0 to 1080, oneHandFrame(OneHandMode.OFF, 1080))
    }

    @Test fun oneHandFrameWidthClampsFortyToHundredPercent() {
        // 0.1 → 40% 下限 432；9 → 100% 上限 1080
        assertEquals(432, oneHandFrame(OneHandMode.LEFT, 1080, 0.1f).second)
        assertEquals(1080, oneHandFrame(OneHandMode.LEFT, 1080, 9f).second)
    }

    @Test fun landscapeFrameCapsAndCenters() {
        // 横屏 2400×1080、密度 2.5：封顶 960dp = 2400px，未超 → 全宽居中 x=0
        assertEquals(0 to 2400, LandscapePolicy.frame(2400, 1080, 2.5f))
        // 横屏 2560×1440、密度 2.0：封顶 1920px，居中 x=320
        assertEquals(320 to 1920, LandscapePolicy.frame(2560, 1440, 2.0f))
        // 竖屏不封顶
        assertEquals(0 to 1080, LandscapePolicy.frame(1080, 2400, 2.5f))
        assertFalse(LandscapePolicy.isLandscape(1080, 2400))
        assertTrue(LandscapePolicy.isLandscape(2400, 1080))
    }

    @Test fun placementPrefersOneHandOverLandscape() {
        val density = 2.0f
        // 单手开时横屏封顶不生效
        val oneHand = KeyboardPlacement.resolve(
            OneHandMode.RIGHT, true, 2560, 1440, density,
        )
        assertEquals(KeyboardPlacement.Placement(2560 - 1200 - 8, 1200), oneHand)
        // 单手关 + 横屏居中开 → 封顶居中
        val landscape = KeyboardPlacement.resolve(
            OneHandMode.OFF, true, 2560, 1440, density,
        )
        assertEquals(KeyboardPlacement.Placement(320, 1920), landscape)
        // 两者都关 → 全宽，与旧口径一致
        val full = KeyboardPlacement.resolve(
            OneHandMode.OFF, false, 1080, 2400, density,
        )
        assertEquals(KeyboardPlacement.Placement(0, 1080), full)
        // 横屏居中开但竖屏 → 全宽
        val portrait = KeyboardPlacement.resolve(
            OneHandMode.OFF, true, 1080, 2400, density,
        )
        assertEquals(KeyboardPlacement.Placement(0, 1080), portrait)
    }
}
