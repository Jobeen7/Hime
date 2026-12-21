// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import com.jobeen.hime.skin.pack.familyIdFor
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class ThemeBundleArchiveConverterTest {
    private fun theme(dark: Boolean = false, extra: Map<String, JsonElement> = emptyMap()) = JsonObject(
        ThemePackParser.REQUIRED_COLOR_ROLES.associateWith { JsonPrimitive(0xff123456.toInt()) } + mapOf(
            "name" to JsonPrimitive("Source variant"), "isDark" to JsonPrimitive(dark),
            "version" to JsonPrimitive("2.1"), "backgroundImage" to JsonNull,
        ) + extra,
    ).toString().toByteArray()

    private fun manifest(extra: Map<String, JsonElement> = emptyMap()) = JsonObject(mapOf(
        "type" to JsonPrimitive("tig" + "citr_theme_bundle"), "version" to JsonPrimitive(1), "name" to JsonPrimitive("Portable family"),
    ) + extra).toString().toByteArray()

    private fun ref(name: String, path: String) = buildJsonObject { put("name", name); put("entry", path) }
    private fun png() = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jg5kAAAAASUVORK5CYII=")
    private fun zip(vararg files: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { out ->
        ZipOutputStream(out).use { archive -> files.forEach { (name, bytes) ->
            archive.putNextEntry(ZipEntry(name)); archive.write(bytes); archive.closeEntry()
        } }
        out.toByteArray()
    }
    private fun convert(bytes: ByteArray) = ThemeBundleArchiveConverter.convert(bytes) ?: error("valid source bundle rejected")
    private fun bundle(component: SkinBundleArchive.Components) = SkinBundleArchive.import(
        SkinBundleArchive.export(component) ?: error("invalid target bundle"),
    ) ?: error("target bundle roundtrip failed")

    @Test fun defaultPathsAndTwoVariantFallbackUseTheDeclaredFamilyName() {
        val bytes = zip("manifest.json" to manifest(), "theme/theme.json" to theme(), "theme_dark/theme.json" to theme(true))
        assertTrue(ThemeBundleArchiveConverter.isCandidate(bytes))
        val result = convert(bytes)
        assertEquals(1, result.components.size)
        val installed = bundle(result.components.single())
        assertEquals("Portable family", installed.name)
        assertEquals(0xff123456.toInt(), installed.lightTheme!!.color("keyTextColor"))
        assertTrue(installed.darkTheme!!.isDark)
        assertNull(installed.layout)
        assertTrue(installed.sounds.isEmpty())
    }

    @Test fun candidateSurfaceAndInlineIconBindingSurviveBundleRoundtrip() {
        val icon = buildJsonObject {
            put("name", "Source icons"); put("version", 1); put("toolbar_icon_scale", 1.2); put("key_icon_scale", .8)
            put("disabled_categories", buildJsonArray { add("letters") })
            put("icons", buildJsonObject { put("keys.backspace", "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\"><path d=\"M0 0h24v24H0z\"/></svg>") })
        }
        val bytes = zip("manifest.json" to manifest(mapOf("iconTheme" to ref("Portable icons", "icons/icon_theme.json"))),
            "theme/theme.json" to theme(extra = mapOf("surfaceImages" to buildJsonObject { put("CANDIDATE", "art/candidate.png") }, "boundIconTheme" to JsonPrimitive("old-name"))),
            "theme/art/candidate.png" to png(), "icons/icon_theme.json" to icon.toString().toByteArray())
        val result = convert(bytes)
        val installed = bundle(result.components.single())
        val imageId = installed.lightTheme!!.candidateSurfaceImage!!
        assertArrayEquals(png(), installed.surfaceAssets[imageId])
        assertEquals("Portable icons", installed.lightTheme!!.binding.iconThemeId)
        assertEquals("Portable icons", installed.iconTheme!!.name)
        assertEquals(1.2f, installed.iconTheme!!.toolbarIconScale, .0001f)
        assertTrue("letters" in installed.iconTheme!!.disabledCategories)
        assertTrue(installed.lightTheme!!.candidateBarUsesNinePatch)
        assertNull(installed.background)
        assertFalse(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.OMITTED_BINDING })
    }

    @Test fun differentVariantBackgroundsAreBothRetainedWithDistinctNames() {
        fun bg() = buildJsonObject { put("croppedFilePath", "crop.png"); put("srcFilePath", "crop.png"); put("brightness", 70) }
        val secondImage = png() + byteArrayOf(0)
        val bytes = zip("manifest.json" to manifest(),
            "theme/theme.json" to theme(extra = mapOf("backgroundImage" to bg())), "theme/crop.png" to png(),
            "theme_dark/theme.json" to theme(true, mapOf("backgroundImage" to bg())), "theme_dark/crop.png" to secondImage)
        val result = convert(bytes)
        assertEquals(2, result.components.size)
        assertTrue(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.FAMILY_SPLIT })
        val first = bundle(result.components[0]); val second = bundle(result.components[1])
        assertArrayEquals(png(), first.background!!.bytes)
        assertArrayEquals(secondImage, second.background!!.bytes)
        assertNotEquals(familyIdFor(first.lightTheme!!.name), familyIdFor(second.darkTheme!!.name))
        assertNotEquals(first.name, second.name)
    }

    @Test fun unsupportedComponentsAndBindingsAreExplicitAndCannotExecuteSourceActions() {
        val bytes = zip("manifest.json" to manifest(mapOf(
            "layout" to ref("Source layout", "layout/source.json"), "soundSet" to ref("Source sound", "sound/source.json"),
            "fontSet" to ref("Source fonts", "fonts/fontset.json"))),
            "theme/theme.json" to theme(extra = mapOf("boundKeyboardLayout" to JsonPrimitive("source"),
                "boundSoundSet" to JsonPrimitive("source"), "boundFontSet" to JsonPrimitive("source"))),
            "layout/source.json" to "{\"action\":\"execute\"}".toByteArray())
        val result = convert(bytes)
        assertEquals(3, result.issues.count { it.code == ThemeBundleArchiveConverter.IssueCode.UNSUPPORTED_COMPONENT })
        assertEquals(3, result.issues.count { it.code == ThemeBundleArchiveConverter.IssueCode.OMITTED_BINDING })
        assertTrue(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.MISSING_RESOURCE })
        val installed = bundle(result.components.single())
        assertNull(installed.layout); assertNull(installed.font); assertTrue(installed.sounds.isEmpty())
        assertTrue(installed.lightTheme!!.binding.isEmpty)
    }

    @Test fun missingImagesUnmappedSurfacesAndFileIconsAreReported() {
        val icons = buildJsonObject { put("name", "Files"); put("icons", buildJsonObject { put("keys.backspace", "file:art/delete.png") }) }
        val bytes = zip("manifest.json" to manifest(mapOf("iconTheme" to ref("Files", "icons/theme.json"))),
            "theme/theme.json" to theme(extra = mapOf("surfaceImages" to buildJsonObject { put("BAR", "bar.png"); put("CANDIDATE", "other.png") },
                "boundIconTheme" to JsonPrimitive("Files"))), "icons/theme.json" to icons.toString().toByteArray())
        val result = convert(bytes)
        assertTrue(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.UNSUPPORTED_SURFACE })
        assertTrue(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.MISSING_RESOURCE })
        assertTrue(result.issues.any { it.code == ThemeBundleArchiveConverter.IssueCode.ICON_OMITTED })
        assertNull(bundle(result.components.single()).iconTheme)
    }

    @Test fun keySpaceEnterBackspaceAndPressedSurfacesInstallAndReachRuntime() {
        val keySurfaces = buildJsonObject {
            put("KEY", buildJsonObject { put("normal", "key.png"); put("pressed", "key-down.png") })
            put("SPACE", buildJsonObject { put("normal", "space.png") })
            put("ENTER", buildJsonObject { put("normal", "enter.png"); put("pressed", "enter-down.png") })
            put("BACKSPACE", buildJsonObject { put("normal", "delete.png"); put("pressed", "delete-down.png") })
            put("KEY_Q", buildJsonObject { put("normal", "q.png") })
        }
        val source = zip(
            "manifest.json" to manifest(),
            "theme/theme.json" to theme(extra = mapOf("keySurfaceImages" to keySurfaces)),
            "theme/key.png" to png(), "theme/key-down.png" to png(),
            "theme/space.png" to png(), "theme/enter.png" to png(), "theme/enter-down.png" to png(),
            "theme/delete.png" to png(), "theme/delete-down.png" to png(), "theme/q.png" to png(),
        )
        val converted = convert(source)
        val installed = bundle(converted.components.single())
        val pack = installed.lightTheme!!
        assertEquals(setOf("key", "space", "enter", "backspace", "id:key_q"), pack.keySurfaces.keys)
        assertNotNull(pack.keySurfaces.getValue("key").normal)
        assertNotNull(pack.keySurfaces.getValue("key").pressed)
        assertNotNull(pack.keySurfaces.getValue("enter").pressed)
        assertTrue(installed.surfaceAssets.containsKey(pack.keySurfaces.getValue("key").normal!!))
        val rows = listOf(listOf(
            KeyDef(KeyDef.Appearance.Text("a", 18f), emptySet(), id = "KEY_A"),
            KeyDef(KeyDef.Appearance.Text("space", 18f), emptySet(), id = "KEY_SPACE"),
            KeyDef(KeyDef.Appearance.Text("enter", 18f, variant = KeyDef.Appearance.Variant.Accent), emptySet(), id = "KEY_ENTER"),
            KeyDef(KeyDef.Appearance.Text("delete", 18f, variant = KeyDef.Appearance.Variant.Alternative), emptySet(), id = "KEY_DELETE"),
            KeyDef(KeyDef.Appearance.Text("q", 18f), emptySet(), id = "KEY_Q"),
            KeyDef(KeyDef.Appearance.Text("r", 18f), emptySet(), id = "KEY_R"),
            KeyDef(KeyDef.Appearance.Text("s", 18f), emptySet(), id = "KEY_S").also {
                it.appearance.skinImageAssetId = "skin/explicit.png"
            },
        ))
        // No theme-bound layout is present in this imported colour pack; the
        // runtime entry point must still apply its semantic key artwork.
        val rendered = KeyboardSkinRuntime.applyThemePackStyles(rows, pack).single()
        assertEquals(pack.keySurfaces.getValue("key").normal, rendered[0].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("key").pressed, rendered[0].appearance.skinPressedImageAssetId)
        assertEquals(pack.keySurfaces.getValue("space").normal, rendered[1].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("enter").pressed, rendered[2].appearance.skinPressedImageAssetId)
        assertEquals(pack.keySurfaces.getValue("backspace").normal, rendered[3].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("id:key_q").normal, rendered[4].appearance.skinImageAssetId)
        assertEquals(pack.keySurfaces.getValue("key").normal, rendered[5].appearance.skinImageAssetId)
        assertSame(rows.single()[6], rendered[6])
        assertNull(pack.binding.layoutId)
    }

    @Test fun onlyVerifiedVersionsAndOneLightOneDarkAreAccepted() {
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(mapOf("version" to JsonPrimitive(2))), "theme/theme.json" to theme())))
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(), "theme/theme.json" to theme(extra = mapOf("version" to JsonPrimitive("1.0"))))))
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(), "theme/theme.json" to theme(), "theme_dark/theme.json" to theme())))
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(mapOf("themeEntry" to JsonPrimitive("../theme.json"))), "theme/theme.json" to theme())))
    }

    @Test fun boundedArchiveRejectsUnsafeDuplicatesLargeManifestAndBrokenCrc() {
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(), "theme/theme.json" to theme(), "../outside" to byteArrayOf(1))))
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to manifest(), "theme/theme.json" to theme(), "A.png" to png(), "a.png" to png())))
        assertNull(ThemeBundleArchiveConverter.convert(zip("manifest.json" to ByteArray(64 * 1024 + 1), "theme/theme.json" to theme())))
        val stored = ByteArrayOutputStream().use { out ->
            ZipOutputStream(out).use { archive ->
                val data = manifest()
                val entry = ZipEntry("manifest.json").apply { method = ZipEntry.STORED; size = data.size.toLong(); compressedSize = size; crc = CRC32().apply { update(data) }.value }
                archive.putNextEntry(entry); archive.write(data); archive.closeEntry()
            }
            out.toByteArray()
        }
        val start = 30 + "manifest.json".toByteArray().size
        stored[start] = (stored[start].toInt() xor 1).toByte()
        assertNull(ThemeBundleArchiveConverter.convert(stored))
    }
}
