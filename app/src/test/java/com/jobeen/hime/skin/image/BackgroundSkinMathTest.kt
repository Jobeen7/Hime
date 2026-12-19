// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.image

import org.junit.Assert.*
import org.junit.Test

class BackgroundSkinMathTest {
    @Test fun sourceGradientDirectionsUseWholeBackgroundBounds() {
        assertEquals(0f to 50f, backgroundGradientEnd("vertical", 100f, 50f))
        assertEquals(100f to 0f, backgroundGradientEnd("horizontal", 100f, 50f))
        assertEquals(100f to 50f, backgroundGradientEnd("diagonal", 100f, 50f))
    }

    @Test fun sourceImageCoverHonorsTopCenterAndBottomWithoutStretching() {
        assertEquals(BackgroundStudioLogic.Frame(0f, 0f, 100f, 200f), alignedBackgroundImageFrame(50f, 100f, 100f, 50f, "top"))
        assertEquals(BackgroundStudioLogic.Frame(0f, -75f, 100f, 200f), alignedBackgroundImageFrame(50f, 100f, 100f, 50f, "center"))
        assertEquals(BackgroundStudioLogic.Frame(0f, -150f, 100f, 200f), alignedBackgroundImageFrame(50f, 100f, 100f, 50f, "bottom"))
    }
}
