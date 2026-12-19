// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalKeyboardSkinBuilderTest {
    @Test fun geometryLayersRetainLowerEdgesAndPressedGradientAndOrder() {
        val page = builder(emptyMap()).page(model("q", ""), tree("""
            q: {backgroundStyle: surface}
            surface:
              buttonStyleType: geometry
              normalColor: ['#FFFFFF', '#CCCCCC']
              highlightColor: ['#999999', '#222222']
              normalLowerEdgeColor: '#898A8D'
              highlightLowerEdgeColor: '#111111'
              pressedZPosition: 3
        """), null)
        val layer = page.lightStyle.keyStyles.getValue("q").layers.single()
        assertEquals("#FF898A8D", layer.lowerEdgeColor)
        assertEquals("#FF111111", layer.highlightLowerEdgeColor)
        assertEquals(listOf("#FF999999", "#FF222222"), layer.highlightGradientColors)
        assertEquals(3.0, layer.pressedZ)
    }

    @Test fun singleBackgroundAtlasRemainsNinePatchFaceAndKeepsIcon() {
        val png = tinyPng()
        val builder = builder(mapOf(
            "light/resources/base.png" to png,
            "light/resources/base.yaml" to atlasYaml(),
        ))
        val page = builder.page(model("q", "keys.backspace"), tree("""
            q: {backgroundStyle: [baseFace]}
            baseFace: {buttonStyleType: fileImage, normalImage: {file: base}, highlightImage: {file: base}}
        """), null)
        val face = page.lightStyle.keyStyles.getValue("q")

        assertEquals("resources/light/${com.jobeen.hime.base.util.DigestUtil.sha256Hex("light/resources/base.png".toByteArray()).take(20)}.png", face.normalImage?.file)
        assertEquals("default", face.normalImage?.image)
        assertEquals("default", face.pressedImage?.image)
        assertTrue("single image stays on the nine-patch path", face.layers.isEmpty())
        assertEquals("keys.backspace", LayoutModelJson.decode(page.layout.toString(), "test")!!.model.rows.single().single().iconSlot)
        assertEquals(1, page.sprites.size)
        assertTrue(page.sprites.values.single().toString().contains("insets"))
    }

    @Test fun layeredBackgroundAndConditionalDefaultKeepPhaseOrderAndForegroundIconSemantics() {
        val png = tinyPng()
        val builder = builder(mapOf(
            "light/resources/bg.png" to png,
            "light/resources/bg.yaml" to atlasYaml(),
            "light/resources/fg.png" to png,
            "light/resources/fg.yaml" to atlasYaml(),
        ))
        val page = builder.page(model("q", "keys.backspace"), tree("""
            q:
              backgroundStyle: [base, glassImage]
              foregroundStyle:
                when: {rimeOption: ascii_mode}
                default: [shine, foregroundImage]
            base: {buttonStyleType: geometry, normalColor: "#40FFFFFF"}
            glassImage: {buttonStyleType: fileImage, normalImage: {file: bg}}
            shine: {buttonStyleType: geometry, normalColor: "#00FFFFFF", highlightColor: "#20FFFFFF"}
            foregroundImage: {buttonStyleType: fileImage, normalImage: {file: fg}, contentMode: scaleAspectFit}
        """), null)
        val face = page.lightStyle.keyStyles.getValue("q")
        val layers = face.layers

        assertEquals("decorative layers must not erase functional icons", "keys.backspace",
            LayoutModelJson.decode(page.layout.toString(), "test")!!.model.rows.single().single().iconSlot)
        assertEquals("layered artwork must not leak an opaque base face", "#00000000", face.values["face"])
        assertEquals(4, layers.size)
        assertEquals(listOf("background", "background", "foreground", "foreground"), layers.map { it.phase })
        assertEquals(listOf("geometry", "image", "geometry", "image"), layers.map { it.type })
        assertEquals("#FF40FFFF", layers[0].normalColor)
        assertEquals("#FF00FFFF", layers[2].normalColor)
        assertEquals("default", layers[1].normalImage?.image)
        assertEquals("default", layers[3].normalImage?.image)
        assertEquals(com.jobeen.hime.skin.model.ImageContentMode.SCALE_ASPECT_FIT, layers[3].contentMode)
        assertTrue(page.sprites.size == 2)
    }

    @Test fun singleImageFacePreservesFitModeAndModeWithoutImageIsNotInvented() {
        val png = tinyPng()
        val builder = builder(mapOf(
            "light/resources/base.png" to png,
            "light/resources/base.yaml" to atlasYaml(),
        ))
        val page = builder.page(model("q", "keys.backspace"), tree("""
            q: {backgroundStyle: [baseFace], foregroundStyle: textFace, bounds: {width: "146/200", alignment: right}}
            baseFace: {buttonStyleType: fileImage, normalImage: {file: base}, highlightImage: {file: base}, contentMode: center}
            textFace: {buttonStyleType: text, text: q, normalColor: "#FFFFFF"}
        """), null)
        val face = page.lightStyle.keyStyles.getValue("q")
        assertEquals(com.jobeen.hime.skin.model.ImageContentMode.CENTER, face.normalImageContentMode)
        assertEquals(com.jobeen.hime.skin.model.ImageContentMode.CENTER, face.pressedImageContentMode)
        assertEquals("0.73", face.values["visibleWidthFraction"])
        assertEquals("right", face.values["visibleAlignment"])

        val layerOnly = builder.page(model("q", "keys.backspace"), tree("""
            q: {backgroundStyle: [surface]}
            surface: {buttonStyleType: geometry, normalColor: "#202020"}
        """), null).lightStyle.keyStyles.getValue("q")
        assertNull(layerOnly.normalImageContentMode)
        assertNull(layerOnly.pressedImageContentMode)
    }

    @Test fun fontFaceDefaultAndExplicitLabelFamiliesSurviveImport() {
        val builder = ExternalKeyboardSkinBuilder(
            read = { null }, issue = {},
            fontFaces = listOf(com.jobeen.hime.skin.model.SkinFontFace("PingFang-Regular", "fonts/a.ttf")),
        )
        val page = builder.page(model("q", "keys.backspace"), tree("""
            q: {foregroundStyle: [main, secondary, badge]}
            main: {buttonStyleType: text, text: q, fontSize: 24, fontFamily: TumanPUA}
            secondary: {buttonStyleType: text, text: "1", fontSize: 10, fontName: PingFang-Regular}
            badge: {buttonStyleType: text, text: "*", fontSize: 14, fontName: TumanPUA}
        """), null)
        val face = page.lightStyle.keyStyles.getValue("q")
        assertEquals("PingFang-Regular", page.lightStyle.typography.family)
        assertEquals("TumanPUA", face.values["fontFamily"])
        assertEquals("PingFang-Regular", face.values["altFontFamily"])
        val badge = face.layers.single()
        assertEquals("text", badge.type)
        assertEquals("*", badge.text)
        assertEquals("TumanPUA", badge.fontFamily)
    }

    @Test fun conditionKeyBranchesRetainFullAsciiAndReturnKeyFaces() {
        val png = tinyPng()
        val builder = builder(mapOf(
            "light/resources/cn.png" to png,
            "light/resources/en.png" to png,
        ))
        val page = builder.page(model("q", "keys.backspace"), tree("""
            q:
              foregroundStyle:
                - conditionKey: "rime${'$'}ascii_mode"
                  conditionValue: false
                  styleName: cn
                - conditionKey: "rime${'$'}ascii_mode"
                  conditionValue: true
                  styleName: en
            enter:
              backgroundStyle:
                - conditionKey: "${'$'}returnKeyType"
                  conditionValue: [0]
                  styleName: enterDefault
                - conditionKey: "${'$'}returnKeyType"
                  conditionValue: [1, 4]
                  styleName: enterGoNext
            cn: {buttonStyleType: fileImage, normalImage: {file: cn}}
            en: {buttonStyleType: fileImage, normalImage: {file: en}}
            enterDefault: {buttonStyleType: geometry, normalColor: "#101010"}
            enterGoNext: {buttonStyleType: geometry, normalColor: "#202020"}
        """), null)
        val face = page.lightStyle.keyStyles.getValue("q")
        val ascii = face.conditionalVariants.single { it.condition.optionValue == true }
        val latin = face.conditionalVariants.single { it.condition.optionValue == false }
        assertTrue(ascii.values["hidePrimaryText"] == "true")
        assertTrue(ascii.layers.first { it.type == "image" }.normalImage?.file !=
            latin.layers.first { it.type == "image" }.normalImage?.file)

        val enter = builder.page(model("enter", "keys.return.default"), tree("""
            enter:
              backgroundStyle:
                - conditionKey: "${'$'}returnKeyType"
                  conditionValue: [0]
                  styleName: enterDefault
                - conditionKey: "${'$'}returnKeyType"
                  conditionValue: [1, 4]
                  styleName: enterGoNext
            enterDefault: {buttonStyleType: geometry, normalColor: "#101010"}
            enterGoNext: {buttonStyleType: geometry, normalColor: "#202020"}
        """), null).lightStyle.keyStyles.getValue("enter")
        val go = enter.conditionalVariants.single { "GO" in it.condition.returnKeyTypes }
        val next = enter.conditionalVariants.single { "NEXT" in it.condition.returnKeyTypes }
        val enterDefault = enter.conditionalVariants.single { "ENTER" in it.condition.returnKeyTypes }
        assertEquals(go.layers.single().normalColor, next.layers.single().normalColor)
        assertTrue(go.layers.single().normalColor != enterDefault.layers.single().normalColor)
    }

    private fun builder(resources: Map<String, ByteArray>) = ExternalKeyboardSkinBuilder(
        read = resources::get,
        issue = {},
    )

    private fun model(id: String, iconSlot: String) = LayoutModel(
        layoutId = "fixture",
        name = "fixture",
        rows = listOf(listOf(
            LayoutKeyModel(
                stableId = id,
                label = id,
                widthWeight = 1.0,
                rowSpan = 1,
                alignSpanEnd = false,
                tap = SkinAction.Text(id),
                swipeUp = null,
                swipeDown = null,
                longPress = null,
                iconSlot = iconSlot,
            ),
        )),
    )

    private fun tree(yaml: String): Map<String, LayoutImport.YamlNode> =
        (LayoutImport.parseTree(yaml.trimIndent()) as LayoutImport.MapNode).entries.toMap()

    private fun atlasYaml() = """
        default:
          rect: {x: 0, y: 0, width: 1, height: 1}
          insets: {top: 0, bottom: 0, left: 0, right: 0}
    """.trimIndent().toByteArray()

    private fun tinyPng(): ByteArray = ByteArray(33).also { bytes ->
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        signature.copyInto(bytes)
        bytes[11] = 13
        "IHDR".toByteArray().copyInto(bytes, 12)
        bytes[19] = 1 // width
        bytes[23] = 1 // height
        bytes[24] = 8
        bytes[25] = 6
    }
}
