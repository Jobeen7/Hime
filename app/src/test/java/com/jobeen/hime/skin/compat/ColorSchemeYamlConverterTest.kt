// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePack
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import com.jobeen.hime.skin.pack.UserThemePack
import com.jobeen.hime.skin.pack.toColorScheme
import com.jobeen.hime.skin.pack.toSkinStyle
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import com.jobeen.hime.input.keyboard.key.KeyDef
import org.junit.Assert.*
import org.junit.Test

class ColorSchemeYamlConverterTest {
    private fun convert(text: String) = ColorSchemeYamlConverter.convert(text.trimIndent().toByteArray())
    private fun pack(bytes: ByteArray) = (ThemePackParser.parse(bytes, "scheme:test", "test.json") as ThemePackResult.Ok).pack
    private fun light(result: ColorSchemeYamlConverter.Conversion): ThemePack = pack(result.components.lightThemeJson!!)
    private fun dark(result: ColorSchemeYamlConverter.Conversion): ThemePack = pack(result.components.darkThemeJson!!)
    private fun layout(result: ColorSchemeYamlConverter.Conversion) =
        LayoutModelJson.decode(result.components.layoutJson!!.toString(Charsets.UTF_8), "test")!!.model

    @Test fun pinnedUpstreamFixture_convertsRealSchemaAndValidatedBundle() {
        // Exact upstream 外部.yaml at Cyletix/外部皮肤 6ed9d3bda951e6226933b1d933a03bc106e5c6d3.
        val bytes = javaClass.getResourceAsStream("/skins/color-scheme-yaml/pinned-theme.yaml")!!.use { it.readBytes() }
        assertTrue(ColorSchemeYamlConverter.isCandidate(bytes))
        val result = ColorSchemeYamlConverter.convert(bytes).single()
        assertEquals("薰衣草紫", result.components.name)
        assertEquals(0xffeee8f4.toInt(), light(result).color("keyboardColor"))
        assertEquals(0xff211e28.toInt(), dark(result).color("keyboardColor"))
        assertEquals(0xfffffbff.toInt(), light(result).color("keyBackgroundColor"))
        assertEquals(0xff38333f.toInt(), dark(result).color("keyBackgroundColor"))
        val model = layout(result)
        assertEquals(4, model.rows.size)
        assertEquals(SkinAction.Text("q"), model.rows[0][0].tap)
        assertEquals(SkinAction.Text("1"), model.rows[0][0].swipeUp)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), model.rows[0][0].swipeDown)
        assertEquals(listOf(SkinAction.Text("q"), SkinAction.Text("Q")), model.rows[0][0].longPress)
        assertEquals(SkinAction.Text("~"), model.rows[1][0].swipeUp)
        assertEquals("，", model.rows[3][1].label)
        assertEquals(SkinAction.Text(","), model.rows[3][1].tap)
        assertEquals(SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE), model.rows[3][3].tap)
        assertEquals(listOf(SkinAction.Command(WhitelistAction.OPEN_SYSTEM_IME_PICKER)), model.rows[3][3].longPress)
        assertTrue(model.rows.all { it.sumOf { key -> key.widthWeight } <= 1.000001 })
        assertNull(model.heightPercent)
        assertNotNull(SkinBundleArchive.import(SkinBundleArchive.export(result.components)!!))
        assertTrue(result.issues.any { it.contains("keyboard.qwerty_en") })
    }

    @Test fun globalColorsAndUnsignedAlpha_arePreservedWithHalfMargins() {
        val result = convert("""
            color_schemes:
              custom: {name: Custom, primary_color: 0x123456}
            keyboard:
              colors:
                key_bg_color: 0x10ABCDEF
                key_bg_color_dark: 0x60FFFFFF
                key_text_color: 0x102030
              key: {corner_radius: 12, spacing_x: 8, spacing_y: 6}
        """).single()
        assertEquals(0x10abcdef, light(result).color("keyBackgroundColor"))
        assertEquals(0x60ffffff, dark(result).color("keyBackgroundColor"))
        assertEquals(0xff102030.toInt(), light(result).color("keyTextColor"))
        assertEquals(12f, light(result).cornerRadiusDp)
        assertEquals(4f, light(result).keyHMarginDp)
        assertEquals(3f, light(result).keyVMarginDp)
        assertNull(result.components.layoutJson)
    }

    @Test fun multipleSchemesProduceDistinctValidatedDualModeComponents() {
        val results = convert("""
            color_schemes:
              first: {name: First, primary_color: 0x112233}
              second: {name: Second, primary_color: 0x445566}
        """)
        assertEquals(listOf("First", "Second"), results.map { it.components.name })
        results.forEach {
            assertFalse(light(it).isDark)
            assertTrue(dark(it).isDark)
            assertNotNull(SkinBundleArchive.export(it.components))
        }
        assertNotEquals(light(results[0]).color("genericActiveBackgroundColor"), light(results[1]).color("genericActiveBackgroundColor"))
    }

    private fun withQwerty(keys: String) = """
        color_schemes: {custom: {name: Custom}}
        keyboard:
          qwerty:
            layout: {rows: [[a], [b], [c]]}
            keys:
    """.trimIndent() + "\n" + keys.trimIndent().lines().joinToString("\n") { "      $it" }

    @Test fun labelsDoNotReplaceValues_andUnknownActionsStayDisabled() {
        val result = convert(withQwerty("""
            a:
              tap: {label: Display, value: output}
              swipe_up: {label: No output, action: none, value: not-committed}
              swipe_down: {label: Unknown, action: execute_lua, value: dangerous}
              swipe_left: {action: line_start}
              swipe_right: {action: commit, label: Literal}
              long_press: {display: bubble, values: [{label: A, action: commit, value: upper}, {label: Copy, action: copy}]}
        """)).single()
        val key = layout(result).rows[0][0]
        assertEquals("Display", key.label)
        assertEquals(SkinAction.Text("output"), key.tap)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), key.swipeUp)
        assertEquals(SkinAction.Command(WhitelistAction.NONE), key.swipeDown)
        assertEquals(SkinAction.Command(WhitelistAction.HASH_LINE_START), key.swipeLeft)
        assertEquals(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "Literal"), key.swipeRight)
        assertEquals(listOf(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "upper"),
            SkinAction.Command(WhitelistAction.HASH_COPY)), key.longPress)
        assertTrue(result.issues.any { it.contains("execute_lua") })
    }

    @Test fun mergedKeysAreNotMistakenForText_andThemeStillImports() {
        val result = convert("""
            color_schemes: {custom: {name: Custom}}
            keyboard:
              qwerty:
                layout: {rows: [[[q, w]], [a], [z]]}
        """).single()
        assertNull(result.components.layoutJson)
        assertTrue(result.issues.any { it.contains("merged/nested") })
        assertNotNull(SkinBundleArchive.export(result.components))
    }

    @Test fun imageDynamicFontLossesAreExplicit_andGradientDoesNotReadExternalFiles() {
        val result = convert("""
            color_schemes:
              custom:
                name: Custom
                dynamic_color: true
                keyboard_background: {type: image, src: 'C:/Windows/win.ini'}
                key_background: {type: gradient, colors: [0x112233, 0x445566], angle: 45}
            keyboard:
              fonts: {key_font: ../../private.ttf}
        """).single()
        assertNull(result.components.background)
        assertNull(result.components.font)
        assertNull(light(result).backgroundImage)
        assertEquals(0xff112233.toInt(), light(result).color("keyBackgroundColor"))
        assertTrue(result.issues.any { it.contains("image bytes absent") })
        assertEquals(listOf("#112233", "#445566"), light(result).keyBackgroundGradient!!.colors)
        assertEquals("diagonal", light(result).keyBackgroundGradient!!.direction)
        assertFalse(result.issues.any { it.contains("gradient reduced") })
        assertTrue(result.issues.any { it.contains("device-derived") })
        assertTrue(result.issues.any { it.contains("font bytes are absent") })
    }

    @Test fun layoutlessGradientsReachRuntimeAndSurviveUserSaveAndBundleRoundTrip() {
        val result = convert("""
            color_schemes:
              custom:
                name: Ramp
                keyboard_background:
                  type: gradient
                  colors: [0x80112233, 0x445566, 0x778899]
                  colors_dark: [0x112233, 0x223344]
                  angle: 270
                key_background:
                  type: gradient
                  colors: [0xFF0000, 0x00FF00, 0x0000FF]
                  angle: 0
        """).single()
        assertNull(result.components.layoutJson)
        val pack = light(result)
        assertEquals(listOf("#778899", "#445566", "#80112233"), pack.backgroundGradient!!.colors)
        assertEquals("vertical", pack.backgroundGradient!!.direction)
        assertEquals(pack.backgroundGradient, pack.toColorScheme().backgroundGradient)
        assertEquals(pack.backgroundGradient, pack.toSkinStyle().backgroundGradient)
        assertEquals(listOf("#223344", "#112233"), dark(result).backgroundGradient!!.colors)
        val original = KeyDef(KeyDef.Appearance.Text("q", 18f), emptySet(), id = "q")
        val rows = listOf(listOf(original))
        val rendered = KeyboardSkinRuntime.applyThemePackStyles(rows, pack).single().single()
        assertNotSame(original, rendered)
        assertNull(original.appearance.skinGradient)
        assertEquals(listOf(0xffff0000.toInt(), 0xff00ff00.toInt(), 0xff0000ff.toInt()), rendered.appearance.skinGradient!!.colors)
        assertEquals(0f, rendered.appearance.skinGradient!!.startPoint!!.x)
        assertEquals(1f, rendered.appearance.skinGradient!!.endPoint!!.x)
        assertSame(original.behaviors, rendered.behaviors)
        val saved = this.pack(UserThemePack.encode(pack))
        assertEquals(pack.backgroundGradient, saved.backgroundGradient)
        assertEquals(pack.keyBackgroundGradient, saved.keyBackgroundGradient)
        val bundle = SkinBundleArchive.import(SkinBundleArchive.export(result.components)!!)!!
        assertEquals(pack.backgroundGradient, bundle.lightTheme!!.backgroundGradient)
        assertEquals(pack.keyBackgroundGradient, bundle.lightTheme!!.keyBackgroundGradient)
    }

    @Test fun unsupportedGradientAngleAndManyStopsReportProjection_withoutChangingHeight() {
        val result = convert("""
            color_schemes:
              custom:
                name: Projection
                keyboard_background: {type: gradient, colors: [0x111111, 0x222222, 0x333333, 0x444444, 0x555555, 0x666666], angle: 17}
                candidate_bar_background: {type: gradient, colors: [0x112233, 0x445566], angle: 90}
        """).single()
        val gradient = light(result).backgroundGradient!!
        assertEquals(4, gradient.colors.size)
        assertEquals("#111111", gradient.colors.first())
        assertEquals("#666666", gradient.colors.last())
        assertEquals("horizontal", gradient.direction)
        assertTrue(result.issues.any { it.contains("projected") })
        assertTrue(result.issues.any { it.contains("sampled to 4") })
        assertTrue(result.issues.any { it.contains("candidate surface uses the first color") })
        assertNull(light(result).keyboardHeight)
        assertNull(result.components.layoutJson)
    }

    @Test fun invalidGeometryAndColorsUseExplicitSafeFallback_withoutImportingHeight() {
        val result = convert("""
            color_schemes:
              custom: {name: Custom, key_bg_color: -1, key_text_color: 0x100000000}
            keyboard:
              key: {corner_radius: 9999, spacing_x: .inf, spacing_y: 2}
              height: 10000
        """).single()
        assertEquals(-1, light(result).color("keyBackgroundColor"))
        assertEquals(8f, light(result).cornerRadiusDp)
        assertEquals(2.25f, light(result).keyHMarginDp)
        assertEquals(2.75f, light(result).keyVMarginDp)
        assertNull(light(result).keyboardHeight)
        assertTrue(result.issues.any { it.contains("invalid unsigned") })
        assertTrue(result.issues.any { it.contains("out-of-range geometry") })
        assertTrue(result.issues.any { it.contains("keyboard.height") })
    }

    @Test fun malformedDuplicateTaggedOverLimitAndUnrelatedDocumentsAreRejected() {
        assertTrue(convert("color_schemes: [").isEmpty())
        assertTrue(convert("color_schemes: {one: {name: One}, one: {name: Two}}").isEmpty())
        assertTrue(convert("color_schemes: !!java/object:java.lang.Runtime {}").isEmpty())
        assertTrue(ColorSchemeYamlConverter.convert(byteArrayOf(0xc3.toByte(), 0x28)).isEmpty())
        assertFalse(ColorSchemeYamlConverter.isCandidate("preset_color_schemes: {}".toByteArray()))
        assertTrue(convert("color_schemes: {} ").isEmpty())
        assertTrue(convert("color_schemes:\n" + (0..64).joinToString("\n") { "  s$it: {name: S$it}" }).isEmpty())
        assertTrue(ColorSchemeYamlConverter.convert(ByteArray(2 * 1024 * 1024 + 1) { 32 }).isEmpty())
    }
}
