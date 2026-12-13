// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 键面决议单测（施工方案 §2.3 第 2 条，决议层）：
 * 只测纯数据决议（不实例化 Drawable——主机单测无 Android 桩）。
 * Drawable 一致性由真机像素测试覆盖。
 */
class KeyFacePainterTest {

    private fun textDef(
        variant: KeyDef.Appearance.Variant = KeyDef.Appearance.Variant.Normal,
        width: Float = 0.1f,
    ) = KeyDef(
        appearance = KeyDef.Appearance.Text(
            displayText = "q", textSize = 22f, percentWidth = width, variant = variant,
        ),
        behaviors = emptySet(),
    )

    @Test
    fun resolveFace_normalKeyUsesScheme() {
        val scheme = EditorTestFixtures.testScheme()
        val face = KeyFacePainter.resolveFace(scheme, textDef())
        assertEquals(scheme.keyBackground, face.fillColor)
        assertEquals(scheme.keyPressed, face.pressedColor)
        assertEquals(scheme.keyBorderStroke, face.strokeColor)
        assertEquals(scheme.keyText, face.textColor)
        assertFalse(face.styled)
        assertFalse(face.hasShadow)
        assertEquals(1f, face.textScale)
        assertEquals(5f, face.radiusDp)
        assertEquals(1f, face.strokeWidthDp)
    }

    @Test
    fun resolveFace_variantColors() {
        val scheme = EditorTestFixtures.testScheme()
        val special = KeyFacePainter.resolveFace(
            scheme, textDef(KeyDef.Appearance.Variant.Alternative),
        )
        assertEquals(scheme.specialKeyBackground, special.fillColor)
        assertEquals(scheme.specialKeyPressed, special.pressedColor)
        assertEquals(scheme.specialKeyText, special.textColor)
        val accent = KeyFacePainter.resolveFace(
            scheme, textDef(KeyDef.Appearance.Variant.Accent),
        )
        assertEquals(scheme.accentKeyBackground, accent.fillColor)
        assertEquals(scheme.accentKeyText, accent.textColor)
        val none = KeyFacePainter.resolveFace(
            scheme, textDef(KeyDef.Appearance.Variant.None),
        )
        assertEquals(0, none.fillColor)
        assertEquals(0, none.pressedColor)
    }

    @Test
    fun resolveFace_skinFaceColorWinsOverVariant() {
        val scheme = EditorTestFixtures.testScheme()
        val def = textDef().apply { appearance.skinFaceColor = 0xFFFF0000.toInt() }
        val face = KeyFacePainter.resolveFace(scheme, def)
        assertEquals(0xFFFF0000.toInt(), face.fillColor)
        // 按压色未指定时仍走变体。
        assertEquals(scheme.keyPressed, face.pressedColor)
    }

    @Test
    fun resolveFace_backgroundOverrideWinsOverEverything() {
        val scheme = EditorTestFixtures.testScheme()
        val def = textDef().apply { appearance.skinFaceColor = 0xFFFF0000.toInt() }
        val face = KeyFacePainter.resolveFace(
            scheme, def, backgroundOverride = 0xFF00FF00.toInt(),
        )
        assertEquals(0xFF00FF00.toInt(), face.fillColor)
    }

    @Test
    fun resolveFace_globalShadowActivatesStyledFace() {
        val scheme = EditorTestFixtures.testScheme().copy(
            keyShadowColor = 0xFF000000.toInt(), keyShadowDp = 4f, keyShadowDyDp = 2f,
        )
        val face = KeyFacePainter.resolveFace(scheme, textDef())
        assertTrue(face.styled)
        assertTrue(face.hasShadow)
        assertEquals(0xFF000000.toInt(), face.globalShadowColor)
        assertEquals(4f, face.globalShadowDp)
        assertEquals(2f, face.globalShadowDyDp)
    }

    @Test
    fun resolveFace_textScaleFromScheme() {
        val scheme = EditorTestFixtures.testScheme().copy(keyTextScale = 1.5f)
        val face = KeyFacePainter.resolveFace(scheme, textDef())
        assertEquals(1.5f, face.textScale)
    }

    @Test
    fun strokeColorFor_pressedFallsBackToNormal() {
        val scheme = EditorTestFixtures.testScheme()
        val def = textDef()
        assertEquals(
            scheme.keyBorderStroke,
            KeyFacePainter.strokeColorFor(scheme, def.appearance, pressed = true),
        )
        def.appearance.skinBorderColor = 0xFF123456.toInt()
        assertEquals(
            0xFF123456.toInt(),
            KeyFacePainter.strokeColorFor(scheme, def.appearance, pressed = true),
        )
        assertEquals(
            0xFF123456.toInt(),
            KeyFacePainter.strokeColorFor(scheme, def.appearance, pressed = false),
        )
    }

    @Test
    fun strokeColorFor_borderStrokeOffMakesTransparent() {
        val scheme = EditorTestFixtures.testScheme()
        val def = textDef()
        assertEquals(
            0,
            KeyFacePainter.strokeColorFor(
                scheme, def.appearance, pressed = false, borderStroke = false,
            ),
        )
    }

    @Test
    fun defaultMainTextColor_matchesVariant() {
        val scheme = EditorTestFixtures.testScheme()
        assertEquals(
            scheme.keyText,
            KeyFacePainter.defaultMainTextColor(scheme, textDef().appearance),
        )
        assertEquals(
            scheme.specialKeyText,
            KeyFacePainter.defaultMainTextColor(
                scheme, textDef(KeyDef.Appearance.Variant.Alternative).appearance,
            ),
        )
    }

    @Test
    fun iconKeyHelpers_previewDrawsIconNotBlank() {
        // 纯图标键（上档/退格/回车/中英）：预览须拿到图标资源与
        // 尺寸（缺省 24dp，与真机 ImageKeyView 同口径），不画空白键。
        val def = KeyDef(
            appearance = KeyDef.Appearance.Image(src = 123, percentWidth = 0.15f),
            behaviors = emptySet(),
        )
        assertEquals(123, KeyFacePainter.iconSrcOf(def))
        assertEquals(24f, KeyFacePainter.iconSizeDpOf(def))
        val sized = KeyDef(
            appearance = KeyDef.Appearance.Image(
                src = 123, percentWidth = 0.15f, iconSizeDp = 19f,
            ),
            behaviors = emptySet(),
        )
        assertEquals(19f, KeyFacePainter.iconSizeDpOf(sized))
    }

    @Test
    fun imageTextLabel_previewShowsText() {
        val def = KeyDef(
            appearance = KeyDef.Appearance.ImageText(
                displayText = "中", textSize = 16f, src = 123,
            ),
            behaviors = emptySet(),
        )
        assertEquals("中", KeyFacePainter.labelOf(def))
        assertEquals(123, KeyFacePainter.iconSrcOf(def))
    }

    @Test
    fun labelHelpers() {
        val def = textDef()
        assertEquals("q", KeyFacePainter.labelOf(def))
        assertEquals(22f, KeyFacePainter.labelSizeDpOf(def))
    }
}
