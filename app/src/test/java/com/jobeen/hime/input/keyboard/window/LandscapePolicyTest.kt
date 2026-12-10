// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import org.junit.Assert.assertEquals
import org.junit.Test

class LandscapePolicyTest {

    // §3.1-19 横屏对称让开：挖孔/导航栏两侧对称留空。
    @Test fun frameClearsCutoutAndNavBarSymmetrically() {
        // 横屏 2400×1080、密度 2.5：封顶 960dp = 2400px 不生效；
        // 左挖孔 120px、右导航栏 0px → 两侧各让 120px，宽 2160，x=120。
        assertEquals(120 to 2160, LandscapePolicy.frame(2400, 1080, 2.5f, 120, 0))
        // 左右留空相等：左缘到屏边 == 右缘到屏边。
        val (x, w) = LandscapePolicy.frame(2400, 1080, 2.5f, 120, 0)
        assertEquals(2400 - (x + w), x)
    }

    @Test fun frameUsesLargerInsetOnBothSides() {
        // 左挖孔 100px、右导航栏 48px → 取大者 100px，两侧对称；
        // 横屏 2560×1440、密度 2.0：封顶 1920px，可用区 2360px，居中 x=100+220=320。
        assertEquals(320 to 1920, LandscapePolicy.frame(2560, 1440, 2.0f, 100, 48))
        // 导航栏在右更大时同样取大者：左 0、右 64 → 两侧各 64px。
        assertEquals(64 to 2272, LandscapePolicy.frame(2400, 1080, 2.5f, 0, 64))
    }

    @Test fun frameWithoutInsetsMatchesOldBehaviour() {
        // 零边距与旧 frame 一致（回归 guard）。
        assertEquals(
            LandscapePolicy.frame(2560, 1440, 2.0f),
            LandscapePolicy.frame(2560, 1440, 2.0f, 0, 0),
        )
        assertEquals(
            LandscapePolicy.frame(2400, 1080, 2.5f),
            LandscapePolicy.frame(2400, 1080, 2.5f, 0, 0),
        )
    }

    @Test fun frameIgnoresInsetsInPortrait() {
        // 竖屏不让开：与旧口径一致，全宽。
        assertEquals(0 to 1080, LandscapePolicy.frame(1080, 2400, 2.5f, 120, 64))
    }

    @Test fun frameClampsNegativeInsets() {
        // 负边距按 0 算。
        assertEquals(
            LandscapePolicy.frame(2400, 1080, 2.5f, 0, 0),
            LandscapePolicy.frame(2400, 1080, 2.5f, -10, -20),
        )
    }
}
