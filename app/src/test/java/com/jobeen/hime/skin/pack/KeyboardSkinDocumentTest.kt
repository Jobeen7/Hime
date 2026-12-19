// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.compat.LayoutModelJson
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardSkinDocumentTest {
    private fun layout(name: String): kotlinx.serialization.json.JsonObject {
        val model = LayoutModel(
            layoutId = "test-$name",
            name = name,
            rows = listOf(
                listOf(
                    LayoutKeyModel(
                        stableId = "key-$name", label = "q", widthWeight = 1.0,
                        rowSpan = 1, alignSpanEnd = false, tap = SkinAction.Text("q"),
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                ),
            ),
        )
        return Json.parseToJsonElement(LayoutModelJson.encode(model)).jsonObject
    }

    private fun document() = KeyboardSkinDocument(
        defaultPage = "letters",
        pages = mapOf(
            "letters" to KeyboardSkinPage(
                layout("Letters"),
                lightStyle = SkinStyle(
                    backgroundImage = "resources/bg.png",
                    keyStyles = mapOf(
                        "letter" to SkinStyle.KeyFaceStyle(
                            normalImage = SkinImageRef("resources/key.webp", "normal"),
                            layers = listOf(CskinSkinLayer(
                                type = "image",
                                normalImage = SkinImageRef("resources/layer.png", "normal"),
                            )),
                        ),
                    ),
                ),
                darkStyle = SkinStyle(darkBackgroundImage = "resources/dark.jpg"),
                sprites = Json.parseToJsonElement("""{"resources/sheet.webp":{"base":{"rect":{"x":0,"y":0,"width":1,"height":1}}}}""").jsonObject,
            ),
            "digits" to KeyboardSkinPage(layout("Digits")),
        ),
        routes = mapOf(
            "phone:portrait:pinyin" to "letters",
            "phone:landscape:numeric" to "digits",
        ),
    )

    private fun png(): ByteArray = ByteArray(33).apply {
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
        signature.copyInto(this)
        this[11] = 13
        "IHDR".toByteArray().copyInto(this, 12)
        this[19] = 1
        this[23] = 1
    }

    private fun jpeg(): ByteArray = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte())

    private fun webp(): ByteArray = ByteArray(20).apply {
        "RIFF".toByteArray().copyInto(this, 0)
        this[4] = 12
        "WEBPVP8 ".toByteArray().copyInto(this, 8)
    }

    private fun assets() = mapOf(
        "resources/bg.png" to png(),
        "resources/dark.jpg" to jpeg(),
        "resources/key.webp" to webp(),
        "resources/sheet.webp" to webp(),
        "resources/layer.png" to png(),
    )

    @Test fun roundTripKeepsPageLayoutStylesAndRoutes() {
        val decoded = KeyboardSkinDocument.decode(document().encode())
        assertNotNull(decoded)
        decoded!!
        assertEquals("Letters", decoded.layoutModel("letters")?.name)
        assertEquals("Digits", decoded.layoutModel("digits")?.name)
        assertEquals("digits", decoded.resolvePage("numeric", landscape = true))
        assertEquals("letters", decoded.resolvePage("pinyin"))
        assertEquals("digits", decoded.resolvePage("digits", landscape = true))
        assertTrue(decoded.validateAssets(assets()))
    }

    @Test fun rejectsMissingDefaultBadRoutesAndUnsafeOrMissingImages() {
        assertNull(document().copy(defaultPage = "absent").let { KeyboardSkinDocument.decode(it.encode()) })
        assertNull(document().copy(routes = mapOf("../../x" to "letters")).let { KeyboardSkinDocument.decode(it.encode()) })
        val unsafeStyle = SkinStyle(backgroundImage = "resources/../escape.png")
        val unsafe = document().copy(pages = mapOf("letters" to KeyboardSkinPage(layout("x"), unsafeStyle)))
        assertNull(KeyboardSkinDocument.decode(unsafe.encode()))
        assertFalse(document().validateAssets(assets() - "resources/key.webp"))
        assertFalse(document().validateAssets(assets() + ("resources/orphan.png" to png())))
        assertFalse(document().validateAssets(assets() + ("resources/bg.png" to byteArrayOf(1, 2, 3))))
    }

    @Test fun storeSavesLoadsAndInvalidatesDocumentAndImageCache() {
        val root = Files.createTempDirectory("keyboard-skin-store").toFile()
        try {
            assertTrue(KeyboardSkinStore.save(root, "test-skin", document(), assets()))
            val first = KeyboardSkinStore.load(root, "test-skin")
            assertNotNull(first)
            assertEquals("letters", first?.defaultPage)
            assertEquals(5, KeyboardSkinStore.assets(root, "test-skin", first!!)?.size)
            assertEquals(
                File(root, "skins/test-skin/keyboard-assets"),
                KeyboardSkinStore.assetDir(root, "test-skin"),
            )
            assertTrue(KeyboardSkinStore.save(root, "test-skin", document().copy(defaultPage = "digits"), assets()))
            assertEquals("digits", KeyboardSkinStore.load(root, "test-skin")?.defaultPage)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun storedImageChangesAndMissingFilesInvalidateAssetCache() {
        val root = Files.createTempDirectory("keyboard-skin-assets").toFile()
        try {
            val document = document()
            assertTrue(KeyboardSkinStore.save(root, "test-skin", document, assets()))
            assertNotNull(KeyboardSkinStore.assets(root, "test-skin", document))
            val image = File(KeyboardSkinStore.assetDir(root, "test-skin"), "resources/bg.png")
            image.writeBytes(byteArrayOf(1, 2, 3))
            assertNull(KeyboardSkinStore.assets(root, "test-skin", document))
            assertTrue(KeyboardSkinStore.save(root, "test-skin", document, assets()))
            assertTrue(image.delete())
            assertNull(KeyboardSkinStore.assets(root, "test-skin", document))
            assertFalse(KeyboardSkinStore.save(root, "../escape", document, assets()))
            assertNull(KeyboardSkinStore.load(root, "../escape"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun bitmapAssetsHaveTheirOwnLimitAndRejectMismatchedExtensions() {
        val largerPng = png().copyOf(32 * 1024)
        assertTrue(KeyboardSkinDocument.isValidImage("resources/key.png", largerPng))
        assertFalse(KeyboardSkinDocument.isValidImage("resources/key.jpg", largerPng))
        assertFalse(KeyboardSkinDocument.isValidImage("resources/key.svg", largerPng))
        assertFalse(KeyboardSkinDocument.isSafeAssetPath("resources/../../escape.png"))
        assertFalse(KeyboardSkinDocument.isSafeAssetPath("resources/evil\\\\key.png"))
    }

    @Test fun emptyKeyboardAndMalformedSpriteFramesAreRejectedBeforePersistence() {
        val empty = document().copy(pages = mapOf("letters" to KeyboardSkinPage(
            Json.parseToJsonElement("""{"name":"empty","rows":[]}""").jsonObject,
        )))
        assertNull(KeyboardSkinDocument.decode(empty.encode()))
        val base = document()
        val bad = base.copy(pages = base.pages + ("letters" to base.pages.getValue("letters").copy(
            sprites = Json.parseToJsonElement("""{"resources/sheet.webp":{"bad":{"rect":{"x":-1,"y":0,"width":1,"height":1}}}}""").jsonObject,
        )))
        assertNull(KeyboardSkinDocument.decode(bad.encode()))
        assertFalse(KeyboardSkinDocument.isSafeAssetPath("resources/a b.png"))
    }

    @Test fun failedReplacementPreservesOldSkinAndSuccessfulReplacementRemovesStaleAssets() {
        val root = Files.createTempDirectory("keyboard-skin-replacement").toFile()
        try {
            val original = document()
            assertTrue(KeyboardSkinStore.save(root, "test-skin", original, assets()))
            val broken = assets() - "resources/bg.png"
            assertFalse(KeyboardSkinStore.save(root, "test-skin", original.copy(defaultPage = "digits"), broken))
            assertEquals("letters", KeyboardSkinStore.load(root, "test-skin")?.defaultPage)
            assertEquals(5, KeyboardSkinStore.assets(root, "test-skin", original)?.size)

            val replacement = KeyboardSkinDocument("digits", mapOf("digits" to original.pages.getValue("digits")))
            assertTrue(KeyboardSkinStore.save(root, "test-skin", replacement, emptyMap()))
            assertEquals("digits", KeyboardSkinStore.load(root, "test-skin")?.defaultPage)
            assertEquals(emptyMap<String, ByteArray>(), KeyboardSkinStore.assets(root, "test-skin", replacement))
            assertFalse(File(KeyboardSkinStore.assetDir(root, "test-skin"), "resources/bg.png").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun returnedAssetBytesCannotMutateThePersistedOrCachedCopy() {
        val root = Files.createTempDirectory("keyboard-skin-copy").toFile()
        try {
            val document = document()
            assertTrue(KeyboardSkinStore.save(root, "test-skin", document, assets()))
            val first = KeyboardSkinStore.assets(root, "test-skin", document)!!
            first.getValue("resources/bg.png")[0] = 0
            val next = KeyboardSkinStore.assets(root, "test-skin", document)!!
            assertEquals(0x89.toByte(), next.getValue("resources/bg.png")[0])
            File(KeyboardSkinStore.assetDir(root, "test-skin"), "resources/orphan.png").writeBytes(png())
            assertNull(KeyboardSkinStore.assets(root, "test-skin", document))
        } finally {
            root.deleteRecursively()
        }
    }
}
