// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class TypedThemeArchiveConverterTest {
    private fun theme(light: JsonElement? = buildJsonObject { put("keyboardColor", "#112233") }, dark: JsonElement? = null,
        extra: Map<String, JsonElement> = emptyMap()): ByteArray = buildJsonObject {
        put("type", "fo" + "xy.keyboard-theme"); put("name", "Portable theme")
        light?.let { put("light", it) }; dark?.let { put("dark", it) }
        extra.forEach { (key, value) -> put(key, value) }
    }.toString().toByteArray()

    private fun png() = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jg5kAAAAASUVORK5CYII=",
    )

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { archive -> entries.forEach { (name, bytes) ->
            archive.putNextEntry(ZipEntry(name)); archive.write(bytes); archive.closeEntry()
        } }
        output.toByteArray()
    }

    private fun convert(bytes: ByteArray) = TypedThemeArchiveConverter.convert(bytes) ?: error("valid theme rejected")
    private fun bundle(result: TypedThemeArchiveConverter.Conversion) = SkinBundleArchive.import(
        SkinBundleArchive.export(result.components) ?: error("bundle export failed"),
    ) ?: error("bundle import failed")

    @Test fun dualPalettesPreserveArgbAndFunctionActionRoles() {
        val light = buildJsonObject {
            put("keyboardColor", "#123456"); put("candidateTextColor", "#80ABCDEF"); put("toolTextColor", "red")
            put("keyTypes", buildJsonObject {
                put("FUNCTION", buildJsonObject { put("background", "#445566"); put("text", "#FFFFFF") })
                put("ACTION", buildJsonObject { put("background", "#778899"); put("text", "#000000") })
            })
        }
        val dark = buildJsonObject { put("keyboardColor", "#010203"); put("keyPressedColor", "#AABBCC") }
        val bytes = theme(light, dark)
        assertTrue(TypedThemeArchiveConverter.isCandidate(bytes))
        val installed = bundle(convert(bytes))
        assertEquals(0xff123456.toInt(), installed.lightTheme!!.color("keyboardColor"))
        assertEquals(0x80abcdef.toInt(), installed.lightTheme!!.color("candidateTextColor"))
        assertEquals(0xff445566.toInt(), installed.lightTheme!!.color("altKeyBackgroundColor"))
        assertEquals(0xff778899.toInt(), installed.lightTheme!!.color("accentKeyBackgroundColor"))
        assertEquals(0xffff0000.toInt(), installed.lightTheme!!.color("toolbarTextColor"))
        assertEquals(0xff010203.toInt(), installed.darkTheme!!.color("backgroundColor"))
        assertEquals(0xffaabbcc.toInt(), installed.darkTheme!!.color("keyPressHighlightColor"))
        assertNull(installed.layout)
    }

    @Test fun inlineCandidateArtworkIsASurfaceAndNeverAScreenBackground() {
        val image = png()
        val dataUrl = "data:image/png;base64," + Base64.getEncoder().encodeToString(image)
        val result = convert(theme(buildJsonObject { put("candidateBackgroundImage", dataUrl) }))
        val installed = bundle(result)
        val id = UserBackgroundStoreLogic.assetIdFor(image)
        assertEquals(id, installed.lightTheme!!.candidateSurfaceImage)
        assertArrayEquals(image, installed.surfaceAssets[id])
        assertNull(installed.lightTheme!!.backgroundImage)
        assertNull(installed.background)
        assertNull(installed.lightTheme!!.binding.layoutId)
        assertNull(installed.keyboardSkin)
    }

    @Test fun archiveReferencesAreRelativeToTheJsonDirectoryAndDeduplicateByContent() {
        val palette = buildJsonObject { put("candidateBackgroundImage", "images/candidate.png") }
        val result = convert(zip("folder/theme.json" to theme(palette, palette), "folder/images/candidate.png" to png()))
        val installed = bundle(result)
        assertEquals(1, installed.surfaceAssets.size)
        assertEquals(installed.lightTheme!!.candidateSurfaceImage, installed.darkTheme!!.candidateSurfaceImage)
        assertFalse(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.UNUSED_FILES })
    }

    @Test fun supportedKeyArtworkAndUnsupportedPanelArtAreReportedWithoutReplacingLayout() {
        val result = convert(zip("theme.json" to theme(buildJsonObject {
            put("keyboardColor", "#123456")
            put("keyBackgroundImage", "key.png"); put("preeditBackgroundImage", "key.png")
            put("cornerRadius", 99)
            put("keyTypes", buildJsonObject { put("LETTER", buildJsonObject { put("pressedImage", "key.png") }) })
        }), "key.png" to png(), "unused.png" to png()))
        assertEquals(1, result.issues.count { it.code == TypedThemeArchiveConverter.IssueCode.UNSUPPORTED_SURFACE })
        assertTrue(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.UNKNOWN_FIELDS && it.detail == "light.cornerRadius" })
        assertTrue(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.UNUSED_FILES })
        val installed = bundle(result)
        assertEquals(setOf("key", "letter"), installed.lightTheme!!.keySurfaces.keys)
        assertEquals(1, installed.surfaceAssets.size)
        assertNull(installed.layout)
        assertNull(installed.background)
    }

    @Test fun missingImagesAndInvalidColorProduceHonestFallbackIssues() {
        val result = convert(theme(buildJsonObject {
            put("keyTextColor", "#123456")
            put("candidateBackgroundImage", "../../host.png"); put("keyboardColor", "not-a-color")
        }))
        assertTrue(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.IMAGE_MISSING })
        assertTrue(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.INVALID_COLOR })
        assertNull(bundle(result).lightTheme!!.candidateSurfaceImage)
    }

    @Test fun dataUrlsRequireMatchingRasterMimeAndCanonicalBase64() {
        val base64 = Base64.getEncoder().encodeToString(png())
        for (url in listOf("data:image/jpeg;base64,$base64", "data:image/png;base64,not_base64", "data:image/svg+xml;base64,$base64")) {
            val result = convert(theme(buildJsonObject { put("keyTextColor", "#123456"); put("candidateBackgroundImage", url) }))
            assertTrue(result.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.IMAGE_INVALID })
            assertTrue(result.components.surfaceAssets.isEmpty())
        }
    }

    @Test fun zipReaderRejectsTraversalCaseDuplicatesMultipleJsonAndLargeEntries() {
        assertNull(TypedThemeArchiveConverter.convert(zip("theme.json" to theme(), "../key.png" to png())))
        assertNull(TypedThemeArchiveConverter.convert(zip("theme.json" to theme(), "KEY.png" to png(), "key.png" to png())))
        assertNull(TypedThemeArchiveConverter.convert(zip("theme.json" to theme(), "other.json" to theme())))
        assertNull(TypedThemeArchiveConverter.convert(zip("theme.json" to theme(), "key.png" to ByteArray(2 * 1024 * 1024 + 1))))
    }

    @Test fun recognizerRequiresTypedTypeAndARealPaletteAndAcceptsBom() {
        assertFalse(TypedThemeArchiveConverter.isCandidate("{\"name\":\"x\",\"light\":{}}".toByteArray()))
        assertNull(TypedThemeArchiveConverter.convert(theme(light = null)))
        assertNull(TypedThemeArchiveConverter.convert(theme(light = JsonPrimitive("bad"))))
        assertNotNull(TypedThemeArchiveConverter.convert("\uFEFF".toByteArray() + theme()))
        assertNull(TypedThemeArchiveConverter.convert(byteArrayOf(0xc3.toByte(), 0x28)))
    }

    @Test fun unsupportedOnlyPalettesCannotCountAsSuccessfulDefaultSkins() {
        assertNull(TypedThemeArchiveConverter.convert(theme(buildJsonObject { put("keyBackgroundImage", "missing.png") })))
        assertNull(TypedThemeArchiveConverter.convert(theme(buildJsonObject {})))
        val mixed = convert(theme(buildJsonObject {}, buildJsonObject { put("keyboardColor", "#123456") }))
        assertNull(mixed.components.lightThemeJson)
        assertNotNull(mixed.components.darkThemeJson)
        assertTrue(mixed.issues.any { it.code == TypedThemeArchiveConverter.IssueCode.PALETTE_NOT_RETAINED })
    }

    @Test fun keyAndKeyTypePressedArtworkInstallAndApplyBySemanticRole() {
        val light = buildJsonObject {
            put("keyboardColor", "#123456")
            put("keyBackgroundImage", "key.png")
            put("keyPressedImage", "key-pressed.png")
            put("keyTypes", buildJsonObject {
                put("LETTER", buildJsonObject { put("backgroundImage", "letter.png"); put("pressedImage", "letter-pressed.png") })
                put("FUNCTION", buildJsonObject { put("backgroundImage", "function.png"); put("pressedImage", "function-pressed.png") })
                put("ACTION", buildJsonObject { put("backgroundImage", "action.png"); put("pressedImage", "action-pressed.png") })
            })
        }
        val result = convert(zip(
            "theme.json" to theme(light),
            "key.png" to png(), "key-pressed.png" to png(),
            "letter.png" to png(), "letter-pressed.png" to png(),
            "function.png" to png(), "function-pressed.png" to png(),
            "action.png" to png(), "action-pressed.png" to png(),
        ))
        val installed = bundle(result)
        val pack = installed.lightTheme!!
        assertEquals(setOf("key", "letter", "function", "action"), pack.keySurfaces.keys)
        assertTrue(pack.keySurfaces.values.all { it.normal != null && it.pressed != null })
        assertTrue(installed.surfaceAssets.containsKey(pack.keySurfaces.getValue("key").normal!!))
        val rows = listOf(listOf(
            KeyDef(KeyDef.Appearance.Text("a", 18f), emptySet(), id = "KEY_A"),
            KeyDef(KeyDef.Appearance.Text("delete", 18f, variant = KeyDef.Appearance.Variant.Alternative), emptySet(), id = "KEY_DELETE"),
            KeyDef(KeyDef.Appearance.Text("go", 18f, variant = KeyDef.Appearance.Variant.Accent), emptySet(), id = "KEY_ENTER"),
            KeyDef(KeyDef.Appearance.Text("space", 18f), emptySet(), id = "KEY_SPACE"),
        ))
        val rendered = KeyboardSkinRuntime.applyThemePackStyles(rows, pack).single()
        assertEquals(pack.keySurfaces.getValue("letter").normal, rendered[0].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("letter").pressed, rendered[0].appearance.skinPressedImageAssetId)
        assertEquals(pack.keySurfaces.getValue("function").normal, rendered[1].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("action").pressed, rendered[2].appearance.skinPressedImageAssetId)
        assertEquals(pack.keySurfaces.getValue("key").normal, rendered[3].appearance.skinImageAssetId)
    }
}
