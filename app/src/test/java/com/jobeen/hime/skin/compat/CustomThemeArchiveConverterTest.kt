// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class CustomThemeArchiveConverterTest {
    private fun theme(background: JsonElement = JsonNull, dark: Boolean = false, extras: Map<String, JsonElement> = emptyMap()): ByteArray =
        JsonObject(ThemePackParser.REQUIRED_COLOR_ROLES.associateWith { JsonPrimitive(0xFF123456.toInt()) } + mapOf(
            "name" to JsonPrimitive("Portable palette"), "version" to JsonPrimitive("2.1"),
            "isDark" to JsonPrimitive(dark), "backgroundImage" to background,
        ) + extras).toString().toByteArray()

    private fun background(crop: String = "images/cropped.png", source: String = "images/source.png") = buildJsonObject {
        put("croppedFilePath", crop); put("srcFilePath", source)
        put("brightness", 65); put("blurRadius", 12.5)
        put("cropRect", JsonNull); put("cropRotation", 0)
    }

    private fun png(): ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jg5kAAAAASUVORK5CYII=",
    )

    private fun zip(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { out ->
        ZipOutputStream(out).use { archive -> entries.forEach { (name, bytes) ->
            archive.putNextEntry(ZipEntry(name)); archive.write(bytes); archive.closeEntry()
        } }
        out.toByteArray()
    }

    private fun bundle(converted: CustomThemeArchiveConverter.Conversion): SkinBundleArchive.Bundle =
        SkinBundleArchive.import(SkinBundleArchive.export(converted.components) ?: error("bundle export failed"))
            ?: error("bundle import failed")

    @Test fun rawV21PalettePreservesAllColorsThroughValidatedBundle() {
        val bytes = theme()
        assertTrue(CustomThemeArchiveConverter.isCandidate(bytes))
        val result = CustomThemeArchiveConverter.convert(bytes) ?: error("valid palette rejected")
        assertTrue(result.issues.isEmpty())
        val pack = bundle(result).lightTheme!!
        assertEquals("Portable palette", pack.name)
        assertEquals(ThemePackParser.REQUIRED_COLOR_ROLES.toSet(), pack.colors.keys)
        assertTrue(pack.colors.values.all { it == 0xFF123456.toInt() })
        assertNull(pack.backgroundImage)
    }

    @Test fun bareSourceBindingsCannotResolveAgainstUnrelatedLocalComponents() {
        val bindings = setOf("bindFont", "bindFontSet", "bindIconTheme", "bindLayout", "bindSound",
            "boundFont", "boundFontSet", "boundIconTheme", "boundKeyboardLayout", "boundSoundSet")
        val result = CustomThemeArchiveConverter.convert(theme(extras = bindings.associateWith { JsonPrimitive("same-name-local-component") }))!!
        assertTrue(bundle(result).lightTheme!!.binding.isEmpty)
        assertEquals(bindings, result.issues.filter { it.code == CustomThemeArchiveConverter.IssueCode.BINDING_NOT_RETAINED }.map { it.detail }.toSet())
    }

    @Test fun archiveUsesCroppedImageAndConvertsBrightnessAndBlur() {
        val data = png()
        assertTrue(UserBackgroundStoreLogic.isValidImage(data))
        val result = CustomThemeArchiveConverter.convert(zip(mapOf(
            "palette/theme.json" to theme(background(), dark = true),
            "palette/images/cropped.png" to data,
            "palette/images/source.png" to data,
        ))) ?: error("valid archive rejected")
        val output = bundle(result)
        val pack = output.darkTheme!!
        assertNull(output.lightTheme)
        assertEquals(.65f, pack.backgroundBrightness, .0001f)
        assertEquals(12.5f, pack.backgroundBlurRadius, .0001f)
        assertEquals(UserBackgroundStoreLogic.assetIdFor(data), pack.backgroundImage)
        assertArrayEquals(data, output.background!!.bytes)
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.SOURCE_IMAGE_NOT_RETAINED })
    }

    @Test fun absoluteSourceMetadataResolvesOnlyAnUnambiguousArchiveBasename() {
        val result = CustomThemeArchiveConverter.convert(zip(mapOf(
            "theme.json" to theme(background("/data/user/0/app/cropped.png", "C:\\app\\source.png")),
            "images/cropped.png" to png(), "images/source.png" to png(),
        ))) ?: error("archive path repair failed")
        assertNotNull(bundle(result).background)
        assertFalse(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.BACKGROUND_FILES_MISSING })
    }

    @Test fun rawJsonWithUnprovidedBackgroundReportsLossAndImportsPalette() {
        val result = CustomThemeArchiveConverter.convert(theme(background())) ?: error("palette fallback rejected")
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.BACKGROUND_FILES_MISSING })
        val output = bundle(result)
        assertNull(output.background)
        assertNull(output.lightTheme!!.backgroundImage)
    }

    @Test fun missingCropFallsBackToSourceAndReportsCropEditingLoss() {
        val bg = JsonObject(background() + mapOf("cropRotation" to JsonPrimitive(90)))
        val result = CustomThemeArchiveConverter.convert(zip(mapOf(
            "theme.json" to theme(bg), "images/source.png" to png(),
        ))) ?: error("source fallback rejected")
        assertNotNull(bundle(result).background)
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.BACKGROUND_FILES_MISSING })
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.CROP_METADATA_NOT_RETAINED })
        assertFalse(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.SOURCE_IMAGE_NOT_RETAINED })
    }

    @Test fun unsupportedFieldsAndUnclaimedFilesAreVisibleInConversionIssues() {
        val bg = JsonObject(background() + mapOf("futureEffect" to JsonPrimitive(true)))
        val result = CustomThemeArchiveConverter.convert(zip(mapOf(
            "theme.json" to theme(bg, extras = mapOf("futureTop" to JsonPrimitive("x"))),
            "images/cropped.png" to png(), "images/source.png" to png(), "extra.txt" to byteArrayOf(1),
        ))) ?: error("compatible extension rejected")
        assertNotNull(bundle(result))
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.UNKNOWN_THEME_FIELDS && "futureTop" in it.detail })
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.UNKNOWN_BACKGROUND_FIELDS && "futureEffect" in it.detail })
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.UNUSED_ARCHIVE_FILES && "extra.txt" in it.detail })
    }

    @Test fun invalidVersionsMissingRolesAndInvalidBackgroundValuesAreRejected() {
        val root = Json.parseToJsonElement(theme().decodeToString()).jsonObject
        assertNull(CustomThemeArchiveConverter.convert(JsonObject(root - "keyTextColor").toString().toByteArray()))
        assertNull(CustomThemeArchiveConverter.convert(theme(extras = mapOf("version" to JsonPrimitive("3.0")))))
        assertNull(CustomThemeArchiveConverter.convert(theme(extras = mapOf("version" to JsonPrimitive("2.9")))))
        assertNull(CustomThemeArchiveConverter.convert(theme(JsonPrimitive("unexpected.png"))))
        assertNull(CustomThemeArchiveConverter.convert(theme(JsonObject(background() + mapOf("blurRadius" to JsonPrimitive("bad"))))))
        assertFalse(CustomThemeArchiveConverter.isCandidate("{\"id\":\"x\",\"variants\":{}}".toByteArray()))
        assertNull(CustomThemeArchiveConverter.convert("{}".toByteArray()))
    }

    @Test fun outOfRangeBackgroundSettingsAreBoundedAndReported() {
        val bg = JsonObject(background() + mapOf("brightness" to JsonPrimitive(150), "blurRadius" to JsonPrimitive(-5)))
        val converted = CustomThemeArchiveConverter.convert(zip(mapOf(
            "theme.json" to theme(bg), "images/cropped.png" to png(), "images/source.png" to png(),
        ))) ?: error("bounded compatible settings rejected")
        val pack = bundle(converted).lightTheme!!
        assertEquals(1f, pack.backgroundBrightness, .0001f)
        assertEquals(0f, pack.backgroundBlurRadius, .0001f)
        assertEquals(2, converted.issues.count { it.code == CustomThemeArchiveConverter.IssueCode.BACKGROUND_SETTING_CLAMPED })
    }

    @Test fun archiveRejectsUnsafePathsAmbiguousJsonAndOverlargeEntries() {
        assertNull(CustomThemeArchiveConverter.convert(zip(mapOf("../theme.json" to theme()))))
        assertNull(CustomThemeArchiveConverter.convert(zip(mapOf("theme.json" to theme(), "THEME.JSON" to theme()))))
        assertNull(CustomThemeArchiveConverter.convert(zip(mapOf("one.json" to theme(), "two.json" to theme()))))
        assertNull(CustomThemeArchiveConverter.convert(zip(mapOf("theme.json" to theme(), "big.bin" to ByteArray(2 * 1024 * 1024 + 1)))))
        val result = CustomThemeArchiveConverter.convert(zip(mapOf(
            "theme.json" to theme(background(source = "missing")),
            "a/cropped.png" to png(), "b/cropped.png" to png(),
        ))) ?: error("ambiguous images should keep palette with a warning")
        assertNull(bundle(result).background)
        assertTrue(result.issues.any { it.code == CustomThemeArchiveConverter.IssueCode.BACKGROUND_FILES_MISSING })
    }
}
