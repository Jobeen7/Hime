// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class SkinBundleSurfaceAssetsTest {
    private fun png(color: Int = -1, width: Int = 2): ByteArray = ByteArrayOutputStream().use { output ->
        val image = BufferedImage(width, 2, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, color)
        check(ImageIO.write(image, "png", output))
        output.toByteArray()
    }

    private fun theme(dark: Boolean = false, candidate: String? = null, floating: String? = null): ByteArray {
        val raw = javaClass.getResourceAsStream("/bundled-themes/minimal-light.json")!!.use { it.readBytes() }
        val pack = (ThemePackParser.parse(raw, "user:surface", "theme.json") as ThemePackResult.Ok).pack
        return UserThemePack.encode(pack.copy(isDark = dark, candidateSurfaceImage = candidate,
            floatingSurfaceImage = floating, candidateBarUsesNinePatch = true, floatingCandidatesUseNinePatch = true))
    }

    private fun components() = SkinBundleArchive.Components(
        name = "Portable surfaces",
        lightThemeJson = theme(candidate = "surface/light-candidate.9.png", floating = "surface/light-floating.png"),
        darkThemeJson = theme(true, "surface/dark-candidate.png", "surface/dark-floating.png"),
        surfaceAssets = linkedMapOf("surface/light-candidate.9.png" to png(0xff112233.toInt()),
            "surface/light-floating.png" to png(0xff445566.toInt()),
            "surface/dark-candidate.png" to png(0xff778899.toInt()),
            "surface/dark-floating.png" to png(0xffabcdef.toInt())),
    )

    @Test fun fourActualSurfaceImagesAndNinePatchFlagsRoundTrip() {
        val input = components()
        val zip = SkinBundleArchive.export(input)!!
        val bundle = SkinBundleArchive.import(zip)!!
        val light = bundle.lightTheme!!
        val dark = bundle.darkTheme!!
        assertEquals(input.surfaceAssets.keys, bundle.surfaceAssets.keys)
        input.surfaceAssets.forEach { (id, bytes) -> assertArrayEquals(bytes, bundle.surfaceAssets[id]) }
        assertEquals("surface/light-candidate.9.png", light.candidateSurfaceImage)
        assertEquals("surface/dark-floating.png", dark.floatingSurfaceImage)
        assertTrue(light.candidateBarUsesNinePatch)
        assertTrue(dark.floatingCandidatesUseNinePatch)
        assertEquals(4, unzip(zip).keys.count { it.startsWith(SkinBundleArchive.SURFACE_ASSET_DIR_PREFIX) })
    }

    @Test fun sharedAssetIsDeduplicatedAndNoSurfacePayloadRemainsOptional() {
        val bytes = png()
        val one = SkinBundleArchive.Components("Shared", theme(candidate = "shared.png", floating = "shared.png"),
            theme(true, "shared.png", "shared.png"), surfaceAssets = mapOf("shared.png" to bytes))
        assertEquals(1, SkinBundleArchive.import(SkinBundleArchive.export(one)!!)!!.surfaceAssets.size)
        assertNotNull(SkinBundleArchive.export(SkinBundleArchive.Components("Legacy", theme())))
    }

    @Test fun missingOrphanInvalidMismatchedAndOversizedImagesAreRejected() {
        val input = components()
        assertNull(SkinBundleArchive.export(input.copy(surfaceAssets = input.surfaceAssets - "surface/light-floating.png")))
        assertNull(SkinBundleArchive.export(input.copy(surfaceAssets = input.surfaceAssets + ("unused.png" to png()))))
        val key = input.surfaceAssets.keys.first()
        assertNull(SkinBundleArchive.export(input.copy(surfaceAssets = input.surfaceAssets + (key to byteArrayOf(1, 2, 3)))))
        assertNull(SkinBundleArchive.export(SkinBundleArchive.Components("Bad extension", theme(candidate = "image.jpg"),
            surfaceAssets = mapOf("image.jpg" to png()))))
        assertNull(SkinBundleArchive.export(input.copy(surfaceAssets = input.surfaceAssets + (key to png(width = 5000)))))
        assertNull(SkinBundleArchive.export(input.copy(surfaceAssets = input.surfaceAssets + (key to ByteArray(1_048_577)))))
        val tooMany = (0..SkinBundleArchive.MAX_SURFACE_ASSETS).associate { "$it.png" to png(it) }
        assertFalse(SkinBundleArchive.validSurfaceAssets(tooMany.keys, tooMany))
    }

    @Test fun unsafeAndNonCanonicalSurfacePathsAreRejectedBeforeArchiveOrInstall() {
        for (path in listOf("../outside.png", "/outside.png", "C:/outside.png", "a\\b.png", "a/./b.png", "a//b.png", "a/b.png/", "a/../b.png")) {
            assertFalse(path, SkinBundleArchive.isSafeSurfaceAssetId(path))
            assertFalse(path, SkinBundleArchive.validSurfaceAssets(setOf(path), mapOf(path to png())))
        }
    }

    @Test fun forgedManifestMissingImageAndUnclaimedSurfaceEntryAreRejected() {
        val raw = unzip(SkinBundleArchive.export(components())!!)
        val surface = raw.keys.first { it.startsWith(SkinBundleArchive.SURFACE_ASSET_DIR_PREFIX) }
        assertNull(SkinBundleArchive.import(zip(raw - surface)))
        val noDeclaration = raw + (SkinBundleArchive.MANIFEST_ENTRY to raw.getValue(SkinBundleArchive.MANIFEST_ENTRY)
            .toString(Charsets.UTF_8).replace(",\"surfaceAssets\"", "").toByteArray())
        assertNull(SkinBundleArchive.import(zip(noDeclaration)))
        assertNull(SkinBundleArchive.import(zip(raw + ("surface-assets/orphan.png" to png()))))
        assertNull(SkinBundleArchive.import(zip(raw + ("surface-assets/../outside.png" to png()))))
    }

    private fun unzip(bytes: ByteArray): Map<String, ByteArray> = linkedMapOf<String, ByteArray>().apply {
        ZipInputStream(ByteArrayInputStream(bytes)).use { input ->
            var entry = input.nextEntry
            while (entry != null) { put(entry.name, input.readBytes()); entry = input.nextEntry }
        }
    }
    private fun zip(entries: Map<String, ByteArray>): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip -> entries.forEach { (name, data) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
        } }
        output.toByteArray()
    }
}
