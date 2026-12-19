// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.skin.image.UserBackgroundStore
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SkinBundleInstallerSurfaceAssetsTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun png(color: Int = -1): ByteArray = ByteArrayOutputStream().use { output ->
        val image = BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, color) }
        check(ImageIO.write(image, "png", output)); output.toByteArray()
    }
    private fun root() = temporary.newFolder()

    @Test fun installUsesRendererAssetDirectoryAndContentIds_thenPortableExportRoundTrips() {
        val root = root()
        val bytes = png()
        val installed = SkinBundleInstaller.installSurfaceAssets(root, mapOf("source/candidate.9.png" to bytes))
        val id = installed.assetIds.getValue("source/candidate.9.png")
        val file = UserBackgroundStore.resolveFile(root, id)
        assertTrue(id.startsWith("user_background/bundle_surface_"))
        assertArrayEquals(bytes, file.readBytes())
        val raw = javaClass.getResourceAsStream("/bundled-themes/minimal-light.json")!!.use { it.readBytes() }
        val pack = (ThemePackParser.parse(raw, "user:test", "test.json") as ThemePackResult.Ok).pack
            .copy(candidateSurfaceImage = id, floatingSurfaceImage = id)
        val assets = SkinBundleInstaller.collectSurfaceAssets(root, setOf(id))!!
        val archive = SkinBundleArchive.export(SkinBundleArchive.Components("Installed surfaces",
            lightThemeJson = UserThemePack.encode(pack), surfaceAssets = assets))!!
        assertArrayEquals(bytes, SkinBundleArchive.import(archive)!!.surfaceAssets[id])
    }

    @Test fun keySurfaceNormalAndPressedPathsAreRebasedToInstalledContentIds() {
        val root = root()
        val normal = png(0xff123456.toInt())
        val pressed = png(0xffabcdef.toInt())
        val installed = SkinBundleInstaller.installSurfaceAssets(root, mapOf(
            "source/key.png" to normal,
            "source/key-pressed.png" to pressed,
        ))
        val raw = javaClass.getResourceAsStream("/bundled-themes/minimal-light.json")!!.use { it.readBytes() }
        val source = (ThemePackParser.parse(raw, "user:test", "test.json") as ThemePackResult.Ok).pack
            .copy(keySurfaces = mapOf(
                "key" to ThemePackKeySurface("source/key.png", "source/key-pressed.png"),
                "space" to ThemePackKeySurface("source/key.png", null),
            ))
        val installedPack = SkinBundleInstaller.rebaseSurfaceAssetIds(source, installed.assetIds)
        assertEquals(installed.assetIds.getValue("source/key.png"), installedPack.keySurfaces.getValue("key").normal)
        assertEquals(installed.assetIds.getValue("source/key-pressed.png"), installedPack.keySurfaces.getValue("key").pressed)
        assertEquals(installed.assetIds.getValue("source/key.png"), installedPack.keySurfaces.getValue("space").normal)
        assertEquals(installed.assetIds.values.toSet(), SkinBundleArchive.surfaceAssetRefs(listOf(installedPack)))
        val archive = SkinBundleArchive.export(SkinBundleArchive.Components(
            "Key art", UserThemePack.encode(installedPack),
            surfaceAssets = SkinBundleInstaller.collectSurfaceAssets(root, SkinBundleArchive.surfaceAssetRefs(listOf(installedPack)))!!,
        ))!!
        val restored = SkinBundleArchive.import(archive)!!
        assertEquals(installedPack.keySurfaces, restored.lightTheme!!.keySurfaces)
        assertArrayEquals(
            pressed,
            restored.surfaceAssets.getValue(installedPack.keySurfaces.getValue("key").pressed!!),
        )
    }

    @Test fun repeatedImportReusesImageAndRollbackNeverDeletesPreviousImage() {
        val root = root()
        val assets = mapOf("a.png" to png(), "b.png" to png())
        val first = SkinBundleInstaller.installSurfaceAssets(root, assets)
        assertEquals(1, first.createdFiles.size)
        val second = SkinBundleInstaller.installSurfaceAssets(root, assets)
        assertTrue(second.createdFiles.isEmpty())
        assertEquals(first.assetIds, second.assetIds)
        second.rollback()
        assertTrue(first.createdFiles.single().isFile)
        assertArrayEquals(png(), first.createdFiles.single().readBytes())
    }

    @Test fun failedSecondWriteRollsBackNewImagesAndPreservesUnrelatedFiles() {
        val root = root()
        val existing = UserBackgroundStore.resolveFile(root, "existing.png").apply { parentFile.mkdirs(); writeBytes(png()) }
        var writes = 0
        val result = runCatching {
            SkinBundleInstaller.installSurfaceAssets(root, linkedMapOf("a.png" to png(0xff123456.toInt()), "b.png" to png())) { file, data ->
                AtomicFiles.write(file, data)
                if (++writes == 2) throw IOException("injected failure after write")
            }
        }
        assertTrue(result.isFailure)
        assertArrayEquals(png(), existing.readBytes())
        assertEquals(listOf(existing.canonicalFile), File(root, "assets").walkTopDown().filter { it.isFile }.map { it.canonicalFile }.toList())
    }

    @Test fun sameNamedDifferentSourceImagesNeverOverwriteExistingImports() {
        val root = root()
        val first = SkinBundleInstaller.installSurfaceAssets(root, mapOf("candidate.png" to png(0xff112233.toInt())))
        val second = SkinBundleInstaller.installSurfaceAssets(root, mapOf("candidate.png" to png(0xff445566.toInt())))
        assertNotEquals(first.assetIds, second.assetIds)
        assertTrue(first.createdFiles.single().isFile)
        second.rollback()
        assertTrue(first.createdFiles.single().isFile)
        assertFalse(second.createdFiles.single().exists())
    }

    @Test fun unsafeMissingDamagedAndOversizedAssetsCannotBeExportedOrInstalled() {
        val root = root()
        assertNull(SkinBundleInstaller.collectSurfaceAssets(root, setOf("missing.png")))
        assertNull(SkinBundleInstaller.collectSurfaceAssets(root, setOf("../outside.png")))
        val damaged = UserBackgroundStore.resolveFile(root, "damaged.png").apply { parentFile.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        assertNull(SkinBundleInstaller.collectSurfaceAssets(root, setOf("damaged.png")))
        assertNull(SkinBundleInstaller.collectSurfaceAssets(root, setOf("builtin.png")) { ByteArray(1_048_577) })
        assertTrue(runCatching { SkinBundleInstaller.installSurfaceAssets(root, mapOf("../outside.png" to png())) }.isFailure)
        assertArrayEquals(byteArrayOf(1, 2, 3), damaged.readBytes())
    }

    @Test fun builtinSurfaceCanBeEmbeddedAndContentConflictIsNeverOverwritten() {
        val root = root()
        val bytes = png()
        val collected = SkinBundleInstaller.collectSurfaceAssets(root, setOf("builtin.png")) { if (it == "builtin.png") bytes else null }!!
        assertArrayEquals(bytes, collected["builtin.png"])
        val first = SkinBundleInstaller.installSurfaceAssets(root, collected)
        val target = first.createdFiles.single()
        target.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(runCatching { SkinBundleInstaller.installSurfaceAssets(root, collected) }.isFailure)
        assertArrayEquals(byteArrayOf(1, 2, 3), target.readBytes())
    }
}
