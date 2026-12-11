// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.window.resolveHeightPercent
import com.jobeen.hime.skin.model.KeyboardHeightTiers
import com.jobeen.hime.skin.model.SkinAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 布局总高按设备/方向分档（D 项）：手机/平板 × 竖/横四档，
 * 未指定的档逐级回落到通用高度；全未指定 = 不覆盖 App 设置。
 * M-R5/M-Y3：回落链扩展——主题四档 → 布局四档 → App 设置。
 */
class LayoutHeightTiersTest {

    private fun model(
        portrait: Double? = null,
        landscape: Double? = null,
        tablet: Double? = null,
        tabletLandscape: Double? = null,
    ) = LayoutModel(
        layoutId = "layout-tiers",
        name = "分档",
        rows = listOf(
            listOf(
                LayoutKeyModel(
                    stableId = "k1",
                    label = "q",
                    widthWeight = 1.0,
                    rowSpan = 1,
                    alignSpanEnd = false,
                    tap = SkinAction.Text("q"),
                    swipeUp = null,
                    swipeDown = null,
                    longPress = null,
                ),
            ),
        ),
        heightPercent = portrait,
        heightPercentLandscape = landscape,
        heightPercentTablet = tablet,
        heightPercentTabletLandscape = tabletLandscape,
    )

    @Test fun phonePortrait_usesHeightPercent() {
        assertEquals(100.0, model(portrait = 100.0).heightPercentFor(false, false)!!, 1e-9)
        assertNull(model().heightPercentFor(false, false))
    }

    @Test fun phoneLandscape_prefersLandscapeThenPortrait() {
        assertEquals(80.0, model(portrait = 100.0, landscape = 80.0).heightPercentFor(false, true)!!, 1e-9)
        assertEquals(100.0, model(portrait = 100.0).heightPercentFor(false, true)!!, 1e-9)
        assertNull(model().heightPercentFor(false, true))
    }

    @Test fun tabletPortrait_prefersTabletThenPortrait() {
        assertEquals(140.0, model(portrait = 100.0, tablet = 140.0).heightPercentFor(true, false)!!, 1e-9)
        assertEquals(100.0, model(portrait = 100.0).heightPercentFor(true, false)!!, 1e-9)
        assertNull(model().heightPercentFor(true, false))
    }

    @Test fun tabletLandscape_fallsBackInOrder() {
        // 平板横屏 > 手机横屏 > 平板竖屏 > 通用。
        val full = model(portrait = 100.0, landscape = 80.0, tablet = 140.0, tabletLandscape = 120.0)
        assertEquals(120.0, full.heightPercentFor(true, true)!!, 1e-9)
        assertEquals(80.0, model(portrait = 100.0, landscape = 80.0, tablet = 140.0).heightPercentFor(true, true)!!, 1e-9)
        assertEquals(140.0, model(portrait = 100.0, tablet = 140.0).heightPercentFor(true, true)!!, 1e-9)
        assertEquals(100.0, model(portrait = 100.0).heightPercentFor(true, true)!!, 1e-9)
        assertNull(model().heightPercentFor(true, true))
    }

    @Test fun themeTiers_fallBackLikeLayoutTiers() {
        // 主题四档与布局四档同回落顺序（同语义锚）。
        val theme = KeyboardHeightTiers(100.0, 80.0, 140.0, 120.0)
        val layout = model(portrait = 100.0, landscape = 80.0, tablet = 140.0, tabletLandscape = 120.0)
        for ((tablet, landscape) in listOf(false to false, false to true, true to false, true to true)) {
            assertEquals(layout.heightPercentFor(tablet, landscape)!!, theme.percentFor(tablet, landscape)!!, 1e-9)
        }
    }

    @Test fun fallbackChain_themeThenLayoutThenApp() {
        // 回落链：主题四档 → 布局四档 → App 设置（竖屏 App=40，横屏 App=50）。
        fun chain(theme: KeyboardHeightTiers?, layout: LayoutModel?, isTablet: Boolean, isLandscape: Boolean): Int {
            val themePercent = theme?.percentFor(isTablet, isLandscape)?.toInt()
            val layoutPercent = layout?.heightPercentFor(isTablet, isLandscape)?.toInt()
            return resolveHeightPercent(layoutPercent, themePercent, null, isLandscape, 40, 50)
        }
        val theme = KeyboardHeightTiers(portrait = 90.0)
        val layout = model(portrait = 100.0)
        assertEquals(100, chain(theme, layout, false, false)) // 布局档优先于主题档
        assertEquals(90, chain(theme, null, false, false)) // 无布局档 → 主题档
        assertEquals(40, chain(null, null, false, false)) // 全无 → App 竖屏
        assertEquals(50, chain(null, null, false, true)) // 全无 → App 横屏
        assertEquals(90, chain(theme, null, false, true)) // 主题通用档横屏亦生效
    }
}
