// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.ImageContentMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 逐键点九贴图（§3.2-6）：KeyFaceImageResolver 行装配。
 *
 * 口径：styleRef 指到的样式才解析；左右连通 = 行内紧邻键的样式亦含
 * 任意贴图（否则无缝可接，用常态图）；按压槽只在按压选型与常态
 * 选型不同时写（相同时 KeyView 直接用常态面层，不重复解码）。
 */
class KeyFaceImageResolverTest {

    private val normal = SkinImageRef("sheet", "normal")
    private val pressed = SkinImageRef("sheet", "pressed")
    private val left = SkinImageRef("sheet", "left")
    private val right = SkinImageRef("sheet", "right")

    private fun keyDef(styleRef: String? = null): KeyDef {
        val def = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        def.skinStyleRef = styleRef
        return def
    }

    private fun style(
        normalImage: SkinImageRef? = null,
        pressedImage: SkinImageRef? = null,
        leftConnectedImage: SkinImageRef? = null,
        rightConnectedImage: SkinImageRef? = null,
        normalImageContentMode: ImageContentMode? = null,
        pressedImageContentMode: ImageContentMode? = null,
    ) = SkinStyle.KeyFaceStyle(
        normalImage = normalImage,
        pressedImage = pressedImage,
        leftConnectedImage = leftConnectedImage,
        rightConnectedImage = rightConnectedImage,
        normalImageContentMode = normalImageContentMode,
        pressedImageContentMode = pressedImageContentMode,
    )

    @Test
    fun emptyKeyStyles_returnsSameRows() {
        val rows = listOf(listOf(keyDef("a")))
        assertSame(rows, KeyFaceImageResolver.applyToRows(rows, emptyMap()))
    }

    @Test
    fun unknownStyleRef_keepsSameDefInstance() {
        val def = keyDef("missing")
        val rows = listOf(listOf(def))
        val out = KeyFaceImageResolver.applyToRows(rows, mapOf("a" to style(normalImage = normal)))
        assertSame(def, out[0][0])
    }

    @Test
    fun noStyleRef_keepsSameDefInstance() {
        val def = keyDef(null)
        val rows = listOf(listOf(def))
        val out = KeyFaceImageResolver.applyToRows(rows, mapOf("a" to style(normalImage = normal)))
        assertSame(def, out[0][0])
    }

    @Test
    fun normalOnly_setsFaceSlot_pressedSlotStaysNull() {
        val def = keyDef("a")
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(def)),
            mapOf("a" to style(normalImage = normal)),
        )
        assertEquals(normal, out[0][0].appearance.skinFaceSpriteRef)
        assertNull(out[0][0].appearance.skinPressedFaceSpriteRef)
        // 原 def 不动（出厂外观永不原地修改）。
        assertNull(def.appearance.skinFaceSpriteRef)
    }

    @Test
    fun distinctPressed_setsBothSlots() {
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(keyDef("a"))),
            mapOf("a" to style(normalImage = normal, pressedImage = pressed)),
        )
        assertEquals(normal, out[0][0].appearance.skinFaceSpriteRef)
        assertEquals(pressed, out[0][0].appearance.skinPressedFaceSpriteRef)
    }

    @Test
    fun importedFaceFitModesReachNormalAndPressedDrawableSlots() {
        val def = keyDef("a")
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(def)),
            mapOf("a" to style(
                normalImage = normal,
                pressedImage = pressed,
                normalImageContentMode = ImageContentMode.CENTER,
                pressedImageContentMode = ImageContentMode.SCALE_ASPECT_FIT,
            )),
        ).single().single().appearance
        assertEquals(ImageContentMode.CENTER, out.skinFaceContentMode)
        assertEquals(ImageContentMode.SCALE_ASPECT_FIT, out.skinPressedFaceContentMode)
    }

    @Test
    fun sameImageWithDistinctPressedFitStillGetsAPressedDrawable() {
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(keyDef("a"))),
            mapOf("a" to style(
                normalImage = normal, pressedImage = normal,
                normalImageContentMode = ImageContentMode.CENTER,
                pressedImageContentMode = ImageContentMode.SCALE_TO_FILL,
            )),
        ).single().single().appearance
        assertEquals(normal, out.skinPressedFaceSpriteRef)
        assertEquals(ImageContentMode.SCALE_TO_FILL, out.skinPressedFaceContentMode)
    }

    @Test
    fun pressedOnly_faceSlotStaysNull_pressedSlotSet() {
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(keyDef("a"))),
            mapOf("a" to style(pressedImage = pressed)),
        )
        assertNull(out[0][0].appearance.skinFaceSpriteRef)
        assertEquals(pressed, out[0][0].appearance.skinPressedFaceSpriteRef)
    }

    @Test
    fun neighboursWithImages_pickConnectedVariants() {
        val row = listOf(keyDef("a"), keyDef("b"))
        val out = KeyFaceImageResolver.applyToRows(
            listOf(row),
            mapOf(
                "a" to style(normalImage = normal, rightConnectedImage = right),
                "b" to style(normalImage = normal, leftConnectedImage = left),
            ),
        )
        // 左键无左邻、有右邻 → 右连图；右键有左邻、无右邻 → 左连图。
        assertEquals(right, out[0][0].appearance.skinFaceSpriteRef)
        assertEquals(left, out[0][1].appearance.skinFaceSpriteRef)
    }

    @Test
    fun neighbourWithoutImage_notConnected() {
        val row = listOf(keyDef("a"), keyDef("plain"))
        val out = KeyFaceImageResolver.applyToRows(
            listOf(row),
            mapOf(
                "a" to style(normalImage = normal, rightConnectedImage = right),
                "plain" to style(),
            ),
        )
        assertEquals(normal, out[0][0].appearance.skinFaceSpriteRef)
    }

    @Test
    fun bothNeighbours_leftWins() {
        val row = listOf(keyDef("x"), keyDef("a"), keyDef("y"))
        val out = KeyFaceImageResolver.applyToRows(
            listOf(row),
            mapOf(
                "x" to style(normalImage = normal),
                "a" to style(normalImage = normal, leftConnectedImage = left, rightConnectedImage = right),
                "y" to style(normalImage = normal),
            ),
        )
        assertEquals(left, out[0][1].appearance.skinFaceSpriteRef)
    }

    @Test
    fun pressedFallsBackToSameConnectedVariant_pressedSlotStaysNull() {
        val row = listOf(keyDef("a"), keyDef("b"))
        val out = KeyFaceImageResolver.applyToRows(
            listOf(row),
            mapOf(
                "a" to style(normalImage = normal),
                "b" to style(normalImage = normal, leftConnectedImage = left),
            ),
        )
        // 右键按压无 pressedImage，回落左连图；与常态选型相同 → 不另写按压槽，
        // KeyView 按压时直接沿用常态面层（同一张图，不重复解码）。
        assertEquals(left, out[0][1].appearance.skinFaceSpriteRef)
        assertNull(out[0][1].appearance.skinPressedFaceSpriteRef)
    }

    @Test
    fun copiedDef_keepsStyleRefAndBehaviors() {
        val def = keyDef("a")
        val out = KeyFaceImageResolver.applyToRows(
            listOf(listOf(def)),
            mapOf("a" to style(normalImage = normal)),
        )
        val copy = out[0][0]
        assertEquals("a", copy.skinStyleRef)
        assertTrue(copy.behaviors.isEmpty())
        assertEquals("q", (copy.appearance as KeyDef.Appearance.Text).displayText)
    }

    @Test
    fun rowsWithoutImages_returnSameReference() {
        val rows = listOf(listOf(keyDef("a")))
        val out = KeyFaceImageResolver.applyToRows(rows, mapOf("a" to style()))
        assertSame(rows, out)
    }
}
