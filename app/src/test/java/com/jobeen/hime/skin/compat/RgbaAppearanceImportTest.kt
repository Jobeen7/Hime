// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.store.SkinCatalog
import com.jobeen.hime.skin.store.SkinImporter
import com.jobeen.hime.skin.store.SkinSnapshotFactory
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RgbaAppearanceImportTest {
    private fun skin(variants: String, version: Int = 2) =
        """{"formatVersion":$version,"id":"外观","name":"外观 fixture","variants":{$variants}}"""
    private val png = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/lAAAAABJRU5ErkJggg=="

    @Test fun explicitSourceConvertsRgbaAndLeavesLegacyArgbAlone() {
        val text = skin(""""light":{"colors":{"key":"#11223380"}}""")
        assertEquals("#80112233", AppearanceJsonReader.decodeRgbaAppearance(text)!!.style!!.colors["key"])
        assertEquals("#11223380", AppearanceJsonReader.decode(text)!!.style!!.colors["key"])
        assertEquals("rgba-appearance-v2", AppearanceJsonReader.decodeRgbaAppearance(text)!!.sourceFormat)
    }

    @Test fun gradientKeepsAllStopsAndExplicitDarkSolidClearsLightGradient() {
        val text = skin("""
            "light":{"background":{"type":"linearGradient","colors":["#11223380","#445566","#778899"],"direction":"diagonal"}},
            "dark":{"background":{"type":"solid","color":"#112233"}}
        """.trimIndent())
        val style = AppearanceJsonReader.decode(text)!!.style!!
        assertEquals(listOf("#80112233", "#445566", "#778899"), style.backgroundGradientFor(false)!!.colors)
        assertEquals("diagonal", style.backgroundGradientFor(false)!!.direction)
        assertNull(style.backgroundGradientFor(true))
        assertEquals("#112233", style.backgroundColorFor(true))
        assertTrue(style.explicitBackgroundVariants)
    }

    @Test fun sourceVersionAndBackgroundShapeAreValidated() {
        val cases = listOf(
            skin(""""light":{"colors":{"key":"#11223380"}}""", version = 1),
            skin(""""light":{"background":{"type":"linearGradient","colors":["#112233"],"direction":"vertical"}}"""),
            skin(""""light":{"background":{"type":"linearGradient","from":"#112233","to":"#445566","direction":"horizontal"}}"""),
            skin(""""light":{"background":{"type":"solid","color":"#112233","image":"bad"}}"""),
        )
        cases.forEach { assertNull(it, AppearanceJsonReader.decodeRgbaAppearance(it)) }
    }

    @Test fun imagePayloadBecomesOwnedAssetAndPreservesAlignment() {
        val text = imageSkin()
        val decoded = AppearanceJsonReader.decodeRgbaAppearance(text)!!
        assertEquals(1, decoded.embeddedAssets.size)
        assertEquals(decoded.embeddedAssets.keys.single(), decoded.style!!.backgroundImage)
        assertEquals("top", decoded.style!!.backgroundImageAlignFor(false))
        assertNull(AppearanceJsonReader.decodeRgbaAppearance(text.replace("image/png", "image/jpeg")))
        assertNull(AppearanceJsonReader.decodeRgbaAppearance(text.replace("base64,", "base64,\n")))
        assertTrue("Unmarked image-only Hime JSON keeps historical color semantics",
            AppearanceJsonReader.decode(text)!!.embeddedAssets.isEmpty())
    }

    @Test fun explicitSourceAndImageSurviveCatalogReloadAndLayoutPairing() {
        val root = Files.createTempDirectory("外观-reload").toFile()
        try {
            val imported = SkinImporter.import(root, imageSkin().toByteArray(), "theme.song" + "yanskin.json", "appearance-fixture")
            assertEquals("appearance-fixture", imported.skinId)
            assertEquals("rgba-appearance-v2", SkinCatalog.get(root, "appearance-fixture")!!.styleFormat)
            // Use the real public layout fixture, not a second layout schema guessed for this test.
            val realLayout = javaClass.classLoader!!.getResourceAsStream("layout-qwerty26.json")!!.readBytes()
            val paired = SkinImporter.import(root, realLayout, "layout.json", "appearance-fixture")
            assertNotNull(paired.snapshot)
            SkinSnapshotFactory.invalidateAll()
            SkinCatalog.invalidate(root)
            assertEquals("rgba-appearance-v2", SkinCatalog.get(root, "appearance-fixture")!!.styleFormat)
            val rebuilt = SkinSnapshotFactory.peek("appearance-fixture")!!
            assertEquals("#80112233", rebuilt.style.colors["key"])
            val image = rebuilt.style.backgroundImage!!
            assertTrue(java.io.File(SkinCatalog.assetDir(root, "appearance-fixture"), image).isFile)
            assertEquals("top", rebuilt.style.backgroundImageAlignFor(false))
        } finally { root.deleteRecursively() }
    }

    @Test fun failedPublishRemovesNewAssetsAndKeepsAlreadyInstalledBytes() {
        val root = Files.createTempDirectory("外观-rollback").toFile()
        try {
            val decoded = AppearanceJsonReader.decodeRgbaAppearance(imageSkin())!!
            assertFalse(AppearanceBackgroundAssets.install(root, "appearance-fixture", decoded) { false })
            val target = java.io.File(SkinCatalog.assetDir(root, "appearance-fixture"), decoded.embeddedAssets.keys.single())
            assertFalse(target.exists())
            assertTrue(AppearanceBackgroundAssets.install(root, "appearance-fixture", decoded))
            val original = target.readBytes()
            assertFalse(AppearanceBackgroundAssets.install(root, "appearance-fixture", decoded) { false })
            assertArrayEquals(original, target.readBytes())
        } finally { root.deleteRecursively() }
    }

    @Test fun himeExportRetainsGradientColorsAndTypographyWeight() {
        val decoded = AppearanceJsonReader.decodeRgbaAppearance(skin(""""light":{"background":{"type":"linearGradient","colors":["#11223380","#445566"],"direction":"horizontal"}}"""))!!
        val source = decoded.style!!.copy(typography = decoded.style!!.typography.copy(weight = "semibold"))
        val exported = CrossDeviceJson.appearanceFromStyle(source, "外观", "Fixture")
        val back = CrossDeviceJson.decodeAppearance(exported.encode())!!
        assertEquals(source.backgroundGradient, back.style.backgroundGradient)
        assertEquals("semibold", back.style.typography.weight)
    }

    @Test fun himeRoundTripNeverInheritsAnotherBackgroundKindAcrossVariants() {
        val backgrounds = listOf(
            """{"type":"solid","color":"#11223380"}""",
            """{"type":"linearGradient","colors":["#11223380","#445566"],"direction":"horizontal"}""",
            """{"type":"image","image":"data:image/png;base64,$png","align":"bottom"}""",
        )
        for ((lightIndex, light) in backgrounds.withIndex()) for ((darkIndex, dark) in backgrounds.withIndex()) {
            if (lightIndex == darkIndex) continue
            val source = AppearanceJsonReader.decodeRgbaAppearance(skin(""""light":{"background":$light},"dark":{"background":$dark}"""))!!.style!!
            val back = CrossDeviceJson.decodeAppearance(CrossDeviceJson.appearanceFromStyle(source, "外观", "Fixture").encode())!!.style
            for (isDark in listOf(false, true)) {
                assertEquals("$lightIndex/$darkIndex/$isDark color", source.backgroundColorFor(isDark), back.backgroundColorFor(isDark))
                assertEquals("$lightIndex/$darkIndex/$isDark image", source.backgroundImageFor(isDark), back.backgroundImageFor(isDark))
                assertEquals("$lightIndex/$darkIndex/$isDark gradient", source.backgroundGradientFor(isDark), back.backgroundGradientFor(isDark))
                assertEquals("$lightIndex/$darkIndex/$isDark alignment", source.backgroundImageAlignFor(isDark), back.backgroundImageAlignFor(isDark))
            }
        }
    }

    @Test fun lightOnlyIndependentBackgroundMarkerSurvivesHimeExportReload() {
        val source = AppearanceJsonReader.decodeRgbaAppearance(skin(
            """"light":{"background":{"type":"linearGradient","colors":["#11223380","#445566"],"direction":"horizontal"}}""",
        ))!!.style!!
        assertTrue(source.explicitBackgroundVariants)
        val encoded = CrossDeviceJson.appearanceFromStyle(source, "外观", "Fixture").encode()
        assertTrue(encoded.contains("\"explicitBackgroundVariants\""))
        val decoded = CrossDeviceJson.decodeAppearance(encoded)!!.style
        assertTrue(decoded.explicitBackgroundVariants)
        assertEquals(source.backgroundGradientFor(false), decoded.backgroundGradientFor(false))
        assertNull(decoded.backgroundGradientFor(true))
        assertNull(decoded.backgroundImageFor(true))
        assertNull(decoded.backgroundColorFor(true))
    }

    private fun imageSkin() = skin(""""light":{"colors":{"key":"#11223380"},"background":{"type":"image","image":"data:image/png;base64,$png","align":"top"}}""")
}
