// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.SpriteFrame
import com.jobeen.hime.skin.model.SpriteRect
import com.jobeen.hime.skin.model.SpriteInsets
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.ImageContentMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CskinLayerGeometryTest {
    @Test fun pressedGradientAndSolidFillOverrideNormalGradient() {
        val base = CskinSkinLayer(type = "geometry", gradientColors = listOf("#FF0000", "#0000FF"))
        assertEquals(listOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()), cskinLayerGradientColors(base, false))
        assertEquals(cskinLayerGradientColors(base, false), cskinLayerGradientColors(base, true))
        assertEquals(emptyList<Int>(), cskinLayerGradientColors(base.copy(highlightColor = "#00000000"), true))
        assertEquals(listOf(0xFF00FF00.toInt(), 0xFFFFFFFF.toInt()), cskinLayerGradientColors(
            base.copy(highlightGradientColors = listOf("#00FF00", "#FFFFFF")), true,
        ))
    }

    @Test fun pressedLayerOrderIsPrecomputedWithoutMutatingSource() {
        val lower = CskinSkinLayer(type = "geometry", z = 0.0, pressedZ = 2.0)
        val upper = CskinSkinLayer(type = "text", text = "q", z = 1.0)
        val source = listOf(lower, upper)
        assertEquals(source, orderedCskinLayers(source, false))
        assertEquals(listOf(upper, lower), orderedCskinLayers(source, true))
        assertEquals(listOf(lower, upper), source)
    }

    @Test fun reusedImageKeepsEachLayerFitInItsCacheKey() {
        val ref = SkinImageRef("resources/sheet.png", "icon")
        val fit = CskinSkinLayer(type = "image", normalImage = ref, contentMode = ImageContentMode.SCALE_ASPECT_FIT)
        val center = fit.copy(contentMode = ImageContentMode.CENTER)
        val cache = mapOf(cskinLayerImageKey(ref, fit) to "fit", cskinLayerImageKey(ref, center) to "center")
        assertEquals(2, cache.size)
        assertEquals("fit", cache[cskinLayerImageKey(ref, fit)])
        assertEquals("center", cache[cskinLayerImageKey(ref, center)])
        assertEquals(ImageContentMode.SCALE_TO_FILL,
            cskinLayerImageKey(ref, fit.copy(contentMode = null))?.mode)
    }
    @Test fun downsampledAtlasKeepsFrameAndNineSliceCoordinatesInTheSameScale() {
        val frame = SpriteFrame(SpriteRect(201, 99, 600, 300), SpriteInsets(120, 60, 120, 60))
        val scaled = scaleCskinSpriteFrame(frame, .5, .5)
        assertEquals(SpriteRect(100, 49, 301, 151), scaled.rect)
        assertEquals(SpriteInsets(60, 30, 60, 30), scaled.insets)
    }
    @Test fun sizedLayerRespectsInsetsBiasAndPointOffsets() {
        val layer = CskinSkinLayer(
            type = "image", width = 20.0, height = 10.0,
            insetLeft = 2.0, insetRight = 3.0, insetTop = 4.0, insetBottom = 5.0,
            biasX = 1.0, biasY = 0.0, offsetX = -1.0, offsetY = 2.0,
        )
        assertEquals(CskinLayerBounds(52f, 12f, 92f, 32f), cskinLayerBounds(layer, 100f, 80f, 2f))
    }

    @Test fun unspecifiedSizeFillsInsetBoundsAndOversizedSizeIsContained() {
        val layer = CskinSkinLayer(type = "geometry", insetLeft = 5.0, insetRight = 10.0)
        assertEquals(CskinLayerBounds(5f, 0f, 90f, 80f), cskinLayerBounds(layer, 100f, 80f, 1f))
        assertEquals(CskinLayerBounds(5f, 0f, 90f, 80f), cskinLayerBounds(layer.copy(width = 1000.0), 100f, 80f, 1f))
    }

    @Test fun alphaZeroRemainsAnExplicitColorAndHighlightFallsBackPerField() {
        val layer = CskinSkinLayer(type = "geometry", normalColor = "#00112233", borderColor = "#EEDDCC", highlightColor = "#11AABBCC")
        assertEquals(0x00112233, cskinLayerColors(layer, false).first)
        assertEquals(0x11AABBCC, cskinLayerColors(layer, true).first)
        assertEquals(0xFFEEDDCC.toInt(), cskinLayerColors(layer, true).second)
        assertNull(cskinLayerColor("#xyz123"))
        assertNull(cskinLayerColor("112233"))
    }

    @Test fun nonFiniteOrNegativeSizeCannotCreateInvalidDrawingBounds() {
        val layer = CskinSkinLayer(type = "geometry", width = Double.NaN, height = -1.0, biasX = Double.POSITIVE_INFINITY, offsetX = Double.NaN)
        assertEquals(CskinLayerBounds(0f, 0f, 100f, 80f), cskinLayerBounds(layer, 100f, 80f, 1f))
    }
}
