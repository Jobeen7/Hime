// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyboardTypes
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinPage
import com.jobeen.hime.skin.pack.KeyboardSkinStore
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSkinRuntimeTest {
    @Test fun globalTypographyWeightReachesLabelsAndKeyOverrideWins() {
        val root = Files.createTempDirectory("skin-weight").toFile()
        try {
            val style = SkinStyle(typography = SkinStyle.Typography(weight = "semibold"))
            val skin = active(KeyboardSkinDocument("chinese", mapOf("chinese" to page(style))))
            val snapshot = KeyboardSkinRuntime.snapshotFor(skin, "chinese", root)!!
            assertEquals(600, KeyboardSkinRuntime.rowsFor(snapshot).single().single().appearance.skinFontWeight)
            val patched = snapshot.copy(style = style.copy(keyStyles = mapOf("letter" to SkinStyle.KeyFaceStyle(
                values = mapOf("fontWeight" to "400"),
            ))))
            assertEquals(400, KeyboardSkinRuntime.rowsFor(patched).single().single().appearance.skinFontWeight)
        } finally { root.deleteRecursively() }
    }

    private fun page(style: SkinStyle = SkinStyle(), darkStyle: SkinStyle? = null): KeyboardSkinPage {
        val model = LayoutModel("source", "Source", listOf(listOf(LayoutKeyModel(
            stableId = "letter", label = "q", widthWeight = 1.0, rowSpan = 1,
            alignSpanEnd = false, tap = SkinAction.Text("q"), swipeUp = null,
            swipeDown = null, longPress = null, styleRef = "letter",
        ))))
        return KeyboardSkinPage(
            Json.parseToJsonElement(LayoutModelJson.encode(model)).jsonObject,
            style, darkStyle,
        )
    }

    private fun active(document: KeyboardSkinDocument) = KeyboardSkinRuntime.ActiveSkin(
        skinId = "fixture-pack", name = "Test", boundLayoutId = "test-main",
        document = document, dark = false,
    )

    private fun document() = KeyboardSkinDocument(
        defaultPage = "chinese",
        pages = mapOf("chinese" to page(), "latin" to page(), "digits" to page(), "wide" to page()),
        routes = mapOf(
            "phone:portrait:pinyin" to "chinese",
            "phone:portrait:alphabetic" to "latin",
            "phone:portrait:numeric" to "digits",
            "phone:landscape:alphabetic" to "wide",
        ),
    )

    @After fun clearRuntimeCache() = KeyboardSkinRuntime.invalidate()

    @Test fun undeclaredToolPagesDoNotFallBackToTheChinesePage() {
        val document = document()
        assertEquals("chinese", KeyboardSkinRuntime.pageForType(document, KeyboardTypes.PINYIN))
        assertNull(KeyboardSkinRuntime.pageForType(document, KeyboardTypes.SYMBOLIC))
        assertNull(KeyboardSkinRuntime.pageForType(document, KeyboardTypes.EMOJIS))
        assertNull(KeyboardSkinRuntime.pageForType(document, KeyboardTypes.FLOAT_PANEL))
        assertNull(KeyboardSkinRuntime.pageForType(document, "unknown"))
    }

    @Test fun numberPadAliasAndDeviceOrientationFallbackUseDeclaredRoutes() {
        val document = document()
        assertEquals("digits", KeyboardSkinRuntime.pageForType(document, KeyboardTypes.NUMBER_PAD))
        assertEquals("wide", KeyboardSkinRuntime.pageForType(document, KeyboardTypes.ALPHABETIC, true))
        assertEquals("wide", KeyboardSkinRuntime.pageForType(document, KeyboardTypes.ALPHABETIC, true, "tablet"))
        assertEquals("digits", KeyboardSkinRuntime.pageForType(document, KeyboardTypes.NUMERIC, true))
        val tablet = document.copy(routes = document.routes + ("tablet:landscape:alphabetic" to "latin"))
        assertEquals("latin", KeyboardSkinRuntime.pageForType(tablet, KeyboardTypes.ALPHABETIC, true, "tablet"))
    }

    @Test fun generatedNamesRoundTripWithTypesAndDoNotCaptureStandaloneLayouts() {
        val active = active(document())
        assertEquals("custom:test-main", KeyboardSkinRuntime.resolveType(active, KeyboardTypes.PINYIN))
        val latin = KeyboardSkinRuntime.resolveType(active, KeyboardTypes.ALPHABETIC)!!
        assertEquals("latin", KeyboardSkinRuntime.pageIdForName(active, latin))
        assertEquals(KeyboardTypes.ALPHABETIC, KeyboardSkinRuntime.typeForPageName(active, latin))
        assertEquals(KeyboardTypes.PINYIN, KeyboardSkinRuntime.typeForPageName(active, "custom:test-main"))
        assertNull(KeyboardSkinRuntime.pageIdForName(active, "custom:standalone"))
        assertNull(KeyboardSkinRuntime.pageIdForName(active, "custom:skinpage.pack:other.latin"))
        assertNull(KeyboardSkinRuntime.pageIdForName(active, latin + "-missing"))
    }

    @Test fun directBuiltinRequestsRouteOnlyToDeclaredPages() {
        val active = active(document())
        val numeric = KeyboardSkinRuntime.resolveSwitchTarget(active, NumberKeyboard.NAME, "schema")!!
        assertEquals("digits", KeyboardSkinRuntime.pageIdForName(active, numeric))
        val alphabetic = KeyboardSkinRuntime.resolveSwitchTarget(active, QwertyKeyboard.NAME, "schema")!!
        assertEquals("latin", KeyboardSkinRuntime.pageIdForName(active, alphabetic))
        assertEquals("custom:test-main", KeyboardSkinRuntime.resolveSwitchTarget(active, "schema", "schema"))
        assertNull(KeyboardSkinRuntime.resolveSwitchTarget(active, SymbolKeyboard.NAME, "schema"))
        assertNull(KeyboardSkinRuntime.resolveSwitchTarget(active, "custom:standalone", "schema"))
        assertEquals(numeric, KeyboardSkinRuntime.resolveSwitchTarget(active, numeric, "schema"))
    }

    @Test fun snapshotIsCachedAndRebasesImageAndSpritePathsIntoTheSkinNamespace() {
        val style = SkinStyle(
            colors = mapOf("text" to "#112233"), darkColors = mapOf("text" to "#FFFFFF"),
            backgroundImage = "resources/background.png",
            keyStyles = mapOf("letter" to SkinStyle.KeyFaceStyle(
                values = mapOf(
                    "text" to "text", "visibleWidthFraction" to "0.73",
                    "visibleAlignment" to "right",
                ),
                normalImage = SkinImageRef("resources/sheet.png", "letter"),
                normalImageContentMode = ImageContentMode.CENTER,
            )),
        )
        val main = page(style).copy(sprites = Json.parseToJsonElement(
            """{"resources/sheet.png":{"letter":{"rect":{"x":0,"y":0,"width":10,"height":10}}}}""",
        ).jsonObject)
        val active = active(KeyboardSkinDocument("chinese", mapOf("chinese" to main)))
        val roundTrip = KeyboardSkinDocument.decode(active.document.encode())!!
        assertEquals(ImageContentMode.CENTER,
            roundTrip.pages.getValue("chinese").lightStyle.keyStyles.getValue("letter").normalImageContentMode)
        val root = Files.createTempDirectory("keyboard-skin-runtime").toFile()
        try {
            val snapshot = KeyboardSkinRuntime.snapshotFor(active, "chinese", root)!!
            assertSame(snapshot, KeyboardSkinRuntime.snapshotFor(active, "chinese", root))
            assertEquals("test-main", snapshot.layout.layoutId)
            assertEquals("#112233", snapshot.style.colors["text"])
            assertTrue(snapshot.style.darkColors.isEmpty())
            val imagePath = KeyboardSkinStore.assetId(active.skinId, "resources/sheet.png")
            assertEquals(imagePath, snapshot.style.keyStyles["letter"]?.normalImage?.file)
            assertNotNull(snapshot.spriteMaps[imagePath]?.get("letter"))
            val rows = KeyboardSkinRuntime.rowsFor(snapshot)
            assertEquals(0xff112233.toInt(), rows.single().single().appearance.skinTextColor)
            assertEquals(imagePath, rows.single().single().appearance.skinFaceSpriteRef?.file)
            assertEquals(ImageContentMode.CENTER, rows.single().single().appearance.skinFaceContentMode)
            assertEquals(.73f, rows.single().single().appearance.skinVisibleBounds?.widthFraction)
            assertEquals(com.jobeen.hime.skin.model.KeyBoundsHorizontal.RIGHT,
                rows.single().single().appearance.skinVisibleBounds?.horizontal)
            val dark = KeyboardSkinRuntime.snapshotFor(active.copy(dark = true), "chinese", root)!!
            assertEquals("#FFFFFF", dark.style.colors["text"])
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun layoutRoutingKeepsItsPreviousFallbackWhenThereIsNoApplication() {
        assertEquals(QwertyKeyboard.NAME, LayoutTypeRouting.resolveTypeTarget(KeyboardTypes.ALPHABETIC, "schema"))
        assertEquals("schema", LayoutTypeRouting.resolveTypeTarget(KeyboardTypes.PINYIN, "schema"))
        assertEquals("custom:standalone", LayoutTypeRouting.resolveSwitchTarget("custom:standalone", "schema"))
        assertEquals(KeyboardTypes.ALPHABETIC, LayoutTypeRouting.typeForLayoutName("custom:standalone"))
        assertNull(LayoutTypeRouting.typeForLayoutName("unknown"))
    }

    @Test fun orderedLayersAndTheirPressedAtlasImagesReachKeyAppearanceWithoutChangingSource() {
        val normal = SkinImageRef("resources/face.png", "normal")
        val pressed = SkinImageRef("resources/face.png", "pressed")
        val layers = listOf(
            CskinSkinLayer(type = "geometry", normalColor = "#03FFFFFF", z = -1.0),
            CskinSkinLayer(type = "image", normalImage = normal, highlightImage = pressed),
        )
        val style = SkinStyle(keyStyles = mapOf("letter" to SkinStyle.KeyFaceStyle(
            values = mapOf("text" to "#112233", "face" to "#03FFFFFF"), layers = layers,
        )))
        val main = page(style).copy(sprites = Json.parseToJsonElement(
            """{"resources/face.png":{
                "normal":{"rect":{"x":0,"y":0,"width":20,"height":20}},
                "pressed":{"rect":{"x":20,"y":0,"width":20,"height":20}}
            }}""",
        ).jsonObject)
        val active = active(KeyboardSkinDocument("chinese", mapOf("chinese" to main)))
            .copy(skinId = "user:bundle-test")
        val root = Files.createTempDirectory("keyboard-skin-layers").toFile()
        try {
            val snapshot = KeyboardSkinRuntime.snapshotFor(active, "chinese", root)!!
            val runtimeLayers = snapshot.style.keyStyles.getValue("letter").layers
            val path = KeyboardSkinStore.assetId("user:bundle-test", "resources/face.png")
            assertEquals(listOf("geometry", "image"), runtimeLayers.map { it.type })
            assertEquals("#03FFFFFF", runtimeLayers.first().normalColor)
            assertEquals(SkinImageRef(path, "normal"), runtimeLayers.last().normalImage)
            assertEquals(SkinImageRef(path, "pressed"), runtimeLayers.last().highlightImage)
            assertEquals(normal, layers.last().normalImage)
            assertEquals(pressed, layers.last().highlightImage)
            val withOverride = snapshot.copy(layout = snapshot.layout.copy(rows =
                snapshot.layout.rows.map { row -> row.map { key ->
                    key.copy(styleOverrides = mapOf(KeyStyleRole.TEXT to "#445566"))
                } },
            ))
            val appearance = KeyboardSkinRuntime.rowsFor(withOverride).single().single().appearance
            assertEquals(0xff445566.toInt(), appearance.skinTextColor)
            assertEquals(0x03ffffff, appearance.skinFaceColor)
            assertEquals(runtimeLayers, appearance.skinCskinLayers)
            assertSame(snapshot.spriteMaps, appearance.skinSpriteMaps)
            assertNotNull(appearance.skinSpriteMaps[path]?.get("pressed"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun snapshotCacheDoesNotReuseAssetDirectoriesFromAnotherLibrary() {
        val active = active(document())
        val firstRoot = Files.createTempDirectory("keyboard-skin-first").toFile()
        val secondRoot = Files.createTempDirectory("keyboard-skin-second").toFile()
        try {
            val first = KeyboardSkinRuntime.snapshotFor(active, "chinese", firstRoot)!!
            val second = KeyboardSkinRuntime.snapshotFor(active, "chinese", secondRoot)!!
            assertTrue(first.assetDir.absolutePath.startsWith(firstRoot.absolutePath))
            assertTrue(second.assetDir.absolutePath.startsWith(secondRoot.absolutePath))
        } finally {
            firstRoot.deleteRecursively()
            secondRoot.deleteRecursively()
        }
    }

    @Test fun aSharedSourcePageRetainsTheTypeThatOpenedIt() {
        val shared = document().copy(routes = document().routes + mapOf(
            "phone:portrait:symbolic" to "digits",
        ))
        val active = active(shared)
        val numericName = KeyboardSkinRuntime.resolveType(active, KeyboardTypes.NUMERIC)!!
        val symbolicName = KeyboardSkinRuntime.resolveType(active, KeyboardTypes.SYMBOLIC)!!
        assertTrue(numericName != symbolicName)
        assertEquals("digits", KeyboardSkinRuntime.pageIdForName(active, numericName))
        assertEquals("digits", KeyboardSkinRuntime.pageIdForName(active, symbolicName))
        assertEquals(KeyboardTypes.NUMERIC, KeyboardSkinRuntime.typeForPageName(active, numericName))
        assertEquals(KeyboardTypes.SYMBOLIC, KeyboardSkinRuntime.typeForPageName(active, symbolicName))
        assertNull(KeyboardSkinRuntime.pageIdForName(active,
            "custom:skinpage.${active.skinId}.alphabetic:digits"))
        // A name emitted by the earlier routing implementation remains usable.
        assertEquals("digits", KeyboardSkinRuntime.pageIdForName(active,
            "custom:skinpage.${active.skinId}.digits"))
    }

    @Test fun aPageNameFromBeforeRotationResolvesToTheCurrentOrientationAndBack() {
        val document = document().copy(routes = document().routes + mapOf(
            "phone:landscape:numeric" to "wide",
            "tablet:portrait:numeric" to "latin",
        ))
        val portrait = active(document)
        val portraitName = KeyboardSkinRuntime.resolveType(portrait, KeyboardTypes.NUMERIC)!!
        val landscape = portrait.copy(landscape = true)
        assertEquals("wide", KeyboardSkinRuntime.pageIdForName(landscape, portraitName))
        assertEquals(KeyboardTypes.NUMERIC, KeyboardSkinRuntime.typeForPageName(landscape, portraitName))
        val landscapeName = KeyboardSkinRuntime.resolveSwitchTarget(landscape, portraitName, "schema")!!
        assertTrue(landscapeName != portraitName)
        assertEquals(KeyboardSkinRuntime.resolveType(landscape, KeyboardTypes.NUMERIC), landscapeName)
        assertEquals("digits", KeyboardSkinRuntime.pageIdForName(portrait, landscapeName))
        assertEquals(portraitName, KeyboardSkinRuntime.resolveSwitchTarget(portrait, landscapeName, "schema"))
        val tablet = portrait.copy(device = "tablet")
        assertEquals("latin", KeyboardSkinRuntime.pageIdForName(tablet, portraitName))
        assertEquals(KeyboardTypes.NUMERIC, KeyboardSkinRuntime.typeForPageName(tablet, portraitName))
    }

    @Test fun runtimeSnapshotsKeepParsedLegacyHeightRepairForEveryLayoutTier() {
        val main = page().let { source -> source.copy(layout = JsonObject(source.layout + mapOf(
            "heightPercent" to JsonPrimitive(97.2),
            "heightPercentLandscape" to JsonPrimitive(118.0),
            "heightPercentTablet" to JsonPrimitive(100.0),
            "heightPercentTabletLandscape" to JsonPrimitive(130.0),
        ))) }
        val active = active(KeyboardSkinDocument("chinese", mapOf("chinese" to main)))
        val root = Files.createTempDirectory("keyboard-skin-old-height").toFile()
        try {
            val snapshot = KeyboardSkinRuntime.snapshotFor(active, "chinese", root)!!
            for (tablet in listOf(false, true)) for (landscape in listOf(false, true)) {
                val height = snapshot.layout.heightPercentFor(tablet, landscape)!!
                assertTrue("tablet=$tablet landscape=$landscape height=$height", height in 20.0..50.0)
            }
            assertTrue(snapshot.layout.heightPercent!! in 32.0..34.0)
            assertEquals(JsonPrimitive(97.2), main.layout["heightPercent"])
        } finally {
            root.deleteRecursively()
        }
    }
}
