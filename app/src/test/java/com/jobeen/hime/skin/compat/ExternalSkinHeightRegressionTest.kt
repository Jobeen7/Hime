// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.ThemePackResult
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression for old external imports treating 216 pt as 100% of the screen.
 * The supplied 10:45 diagnostic is version .28 and identifies LILIRIA only in
 * logs; its original skin bytes were not supplied. These are synthetic fixtures,
 * not a claim that LILIRIA or an installed .30 build was reproduced on a device.
 */
class ExternalSkinHeightRegressionTest {
    private val oldHeights = listOf(97.2, 118.0)

    @Test fun persistedLayoutHealsBothKnownLegacyScalesAndSurvivesReencoding() {
        for (old in oldHeights) {
            val decoded = LayoutModelJson.decode(layoutJson(old), "legacy-$old")
            assertNotNull(decoded)
            val healed = decoded!!.model.heightPercent!!
            assertTrue("legacy=$old healed=$healed", healed in 30.0..40.0)
            val encoded = LayoutModelJson.encode(decoded.model, decoded.sourceTree)
            val again = LayoutModelJson.decode(encoded, "legacy-$old")!!
            assertEquals(healed, again.model.heightPercent!!, 1e-9)
            assertEquals("q", again.model.rows.single().single().label)
        }
    }

    @Test fun persistedThemeHealsLegacyHeightAtPublicParserBoundary() {
        for (old in oldHeights) {
            val parsed = ThemePackParser.parse(themeJson(old), "legacy:$old", "theme.json")
            assertTrue("$parsed", parsed is ThemePackResult.Ok)
            val height = (parsed as ThemePackResult.Ok).pack.keyboardHeight!!.portrait!!
            assertTrue("legacy=$old healed=$height", height in 30.0..40.0)
        }
    }

    @Test fun syntheticBundleRoundTripNeverReactivatesRawLegacyHeight() {
        for (old in oldHeights) {
            val components = SkinBundleArchive.Components(
                name = "Legacy height $old",
                lightThemeJson = themeJson(old),
                layoutJson = layoutJson(old).toByteArray(Charsets.UTF_8),
            )
            // Archive preserves original component bytes; every import must heal
            // both height sources, including a freshly exported copy of old data.
            repeat(2) {
                val archive = SkinBundleArchive.export(components)
                assertNotNull(archive)
                val imported = SkinBundleArchive.import(archive!!)
                assertNotNull(imported)
                val themeHeight = imported!!.lightTheme!!.keyboardHeight!!.portrait!!
                val layoutHeight = imported.layout!!.model.heightPercent!!
                assertTrue(themeHeight in 30.0..40.0)
                assertTrue(layoutHeight in 30.0..40.0)
                assertEquals(themeHeight, layoutHeight, 1e-9)
            }
        }
    }

    @Test fun externalPtNumericAndVhInputsProduceEquivalentScreenFraction() {
        val heights = listOf("216", "216pt", "23.7vh").map { value ->
            val converted = ExternalSkinPackConverter.convert(externalPack(value))
            assertNotNull("conversion failed for $value", converted)
            assertEquals(6, converted!!.keyCount)
            val archive = SkinBundleArchive.export(converted.components)
            assertNotNull(archive)
            val bundle = SkinBundleArchive.import(archive!!)!!
            val themeHeight = bundle.lightTheme!!.keyboardHeight!!.portrait!!
            val layoutHeight = bundle.layout!!.model.heightPercent!!
            assertTrue("$value => $themeHeight", themeHeight in 30.0..40.0)
            assertEquals(themeHeight, layoutHeight, 1e-9)
            themeHeight
        }
        assertEquals(heights[0], heights[1], 1e-9)
        assertEquals(heights[0], heights[2], 1e-9)
    }

    @Test fun externalOversizedDeclarationStaysWithinPortraitLimit() {
        val converted = ExternalSkinPackConverter.convert(externalPack("2000pt"))!!
        val archive = SkinBundleArchive.export(converted.components)!!
        val bundle = SkinBundleArchive.import(archive)!!
        assertEquals(50.0, bundle.lightTheme!!.keyboardHeight!!.portrait!!, 1e-9)
        assertEquals(50.0, bundle.layout!!.model.heightPercent!!, 1e-9)
    }

    @Test fun externalLandscapeHeightUsesLandscapeReferenceCanvas() {
        val converted = ExternalSkinPackConverter.convert(externalPack("160"))!!
        val archive = SkinBundleArchive.export(converted.components)!!
        val bundle = SkinBundleArchive.import(archive)!!
        val layout = bundle.layout!!.model
        // A landscape composition of 160 + 44 + 20 pt is measured against
        // the 390 pt short edge; the portrait tier keeps the 844 pt canvas.
        assertEquals((160.0 + 44.0 + 20.0) / 390.0 * 100.0,
            layout.heightPercentLandscape!!, 1e-9)
        assertEquals((160.0 + 44.0 + 20.0) / 844.0 * 100.0,
            layout.heightPercent!!, 1e-9)
    }

    private fun layoutJson(height: Double): String = """
        {"name":"Synthetic height","heightPercent":$height,"rows":[{"keys":[
          {"stableId":"q","label":"q","width":1.0,"tap":{"kind":"text","value":"q"}}
        ]}]}
    """.trimIndent()

    private fun themeJson(height: Double): ByteArray = buildString {
        append("""{"name":"Synthetic height","isDark":false,"version":"2.1","keyboardHeight":{"heightPercent":$height}""")
        for (role in ThemePackParser.REQUIRED_COLOR_ROLES) append(""", "$role":-1""")
        append('}')
    }.toByteArray(Charsets.UTF_8)

    private fun externalPack(height: String): ByteArray {
        val layout = buildString {
            append("""
                keyboardHeight: $height
                toolbarHeight: 44
                preeditHeight: 20
                keyboardStyle: {backgroundStyle: background}
                background: {buttonStyleType: geometry, normalColor: "#EEEEEE"}
                face: {buttonStyleType: geometry, normalColor: "#FFFFFF", highlightColor: "#DDDDDD"}
                keyboardLayout:
                  - HStack:
                      subviews: [{Cell: q}, {Cell: w}, {Cell: e}]
                  - HStack:
                      subviews: [{Cell: a}, {Cell: s}, {Cell: d}]
            """.trimIndent())
            append('\n')
            for (key in listOf("q", "w", "e", "a", "s", "d")) {
                append("$key: {action: {character: $key}, backgroundStyle: face, foregroundStyle: ${key}Fg}\n")
                append("${key}Fg: {buttonStyleType: text, text: $key, fontSize: 20, normalColor: \"#111111\"}\n")
            }
        }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun put(path: String, text: String) {
                zip.putNextEntry(ZipEntry("Synthetic/$path"))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("config.yaml", "name: Synthetic\npinyin:\n  phone:\n    portrait: pinyin\n")
            put("light/pinyin.yaml", layout)
            put("dark/pinyin.yaml", layout)
        }
        return output.toByteArray()
    }
}
