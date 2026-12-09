// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逐键点九贴图（§3.2-6）：KeyFaceStyle 四态贴图选型 + 校验。
 *
 * 选型优先级（已定口径，见 KeyFaceStyle.imageFor）：
 * 按压态 > 左连 > 右连 > 常态，首个非空胜出；左右皆连时左连胜出。
 */
class KeyFaceImageTest {

    private val normal = SkinImageRef("sheet", "normal")
    private val pressed = SkinImageRef("sheet", "pressed")
    private val left = SkinImageRef("sheet", "left")
    private val right = SkinImageRef("sheet", "right")

    private fun style(
        normalImage: SkinImageRef? = null,
        pressedImage: SkinImageRef? = null,
        leftConnectedImage: SkinImageRef? = null,
        rightConnectedImage: SkinImageRef? = null,
    ) = SkinStyle.KeyFaceStyle(
        normalImage = normalImage,
        pressedImage = pressedImage,
        leftConnectedImage = leftConnectedImage,
        rightConnectedImage = rightConnectedImage,
    )

    @Test
    fun imageFor_emptyStyle_returnsNull() {
        assertNull(style().imageFor(pressed = false, leftConnected = false, rightConnected = false))
        assertNull(style().imageFor(pressed = true, leftConnected = true, rightConnected = true))
    }

    @Test
    fun imageFor_normalOnly_alwaysNormal() {
        val s = style(normalImage = normal)
        assertEquals(normal, s.imageFor(pressed = false, leftConnected = false, rightConnected = false))
        assertEquals(normal, s.imageFor(pressed = true, leftConnected = true, rightConnected = true))
    }

    @Test
    fun imageFor_pressedBeatsConnectedAndNormal() {
        val s = style(normalImage = normal, pressedImage = pressed, leftConnectedImage = left, rightConnectedImage = right)
        assertEquals(pressed, s.imageFor(pressed = true, leftConnected = true, rightConnected = true))
        assertEquals(pressed, s.imageFor(pressed = true, leftConnected = false, rightConnected = false))
    }

    @Test
    fun imageFor_pressedFallsBackToConnectedThenNormal() {
        val s = style(normalImage = normal, leftConnectedImage = left)
        assertEquals(left, s.imageFor(pressed = true, leftConnected = true, rightConnected = false))
        assertEquals(normal, s.imageFor(pressed = true, leftConnected = false, rightConnected = false))
    }

    @Test
    fun imageFor_leftBeatsRightWhenBothConnected() {
        val s = style(normalImage = normal, leftConnectedImage = left, rightConnectedImage = right)
        assertEquals(left, s.imageFor(pressed = false, leftConnected = true, rightConnected = true))
    }

    @Test
    fun imageFor_rightUsedWhenOnlyRightConnected() {
        val s = style(normalImage = normal, rightConnectedImage = right)
        assertEquals(right, s.imageFor(pressed = false, leftConnected = false, rightConnected = true))
        assertEquals(normal, s.imageFor(pressed = false, leftConnected = true, rightConnected = false))
    }

    @Test
    fun imageFor_connectedWithoutNormal_returnsNullWhenUnconnected() {
        val s = style(leftConnectedImage = left)
        assertNull(s.imageFor(pressed = false, leftConnected = false, rightConnected = false))
        assertEquals(left, s.imageFor(pressed = false, leftConnected = true, rightConnected = false))
    }

    @Test
    fun hasAnyImage_falseOnlyWhenAllFourNull() {
        assertFalse(style().hasAnyImage())
        assertTrue(style(normalImage = normal).hasAnyImage())
        assertTrue(style(pressedImage = pressed).hasAnyImage())
        assertTrue(style(leftConnectedImage = left).hasAnyImage())
        assertTrue(style(rightConnectedImage = right).hasAnyImage())
    }

    @Test
    fun validate_acceptsGoodImageRefs_reportsBlank() {
        val good = SkinStyle(keyStyles = mapOf("a" to style(normalImage = normal, pressedImage = pressed)))
        assertTrue(good.validate().isEmpty())
        val blankFile = SkinStyle(
            keyStyles = mapOf("a" to style(normalImage = SkinImageRef("", "normal"))),
        )
        assertTrue(blankFile.validate().any { it.contains("keyStyles.a.normalImage") })
        val blankImage = SkinStyle(
            keyStyles = mapOf("b" to style(pressedImage = SkinImageRef("sheet", "  "))),
        )
        assertTrue(blankImage.validate().any { it.contains("keyStyles.b.pressedImage") })
        val blankLeft = SkinStyle(
            keyStyles = mapOf("c" to style(leftConnectedImage = SkinImageRef("", ""))),
        )
        assertTrue(blankLeft.validate().any { it.contains("keyStyles.c.leftConnectedImage") })
    }
}
