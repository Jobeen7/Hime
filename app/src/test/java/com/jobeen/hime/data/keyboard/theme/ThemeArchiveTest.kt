// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.theme.CompactTheme
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤包归档（ZIP）导出/导入：与二维码分享并存的新口径，不替换
 * 二维码。归档内 theme.json 与二维码体是同一份 CompactTheme
 * JSON（同一序列化，不另造一套）；manifest.json 只做格式校验。
 * 纯 JVM 逻辑，不触 Android 框架，可主机单测。
 */
class ThemeArchiveTest {

    private fun sampleTheme() = KeyboardTheme(
        id = "custom_archive_test",
        name = "归档测试",
        colors = KeyboardColors.ColorScheme(
            keyBackground = 0xFF1A3F4E.toInt(),
            keyPressed = 0xFF24546A.toInt(),
            keyBorderStroke = 0xFF2F6280.toInt(),
            specialKeyBackground = 0xFF16333F.toInt(),
            specialKeyPressed = 0xFF205067.toInt(),
            specialKeyBorderStroke = 0xFF2F6280.toInt(),
            accentKeyBackground = 0xFF2EC2E6.toInt(),
            accentKeyPressed = 0xFF6BD6EF.toInt(),
            accentKeyBorderStroke = 0xFF2EC2E6.toInt(),
            keyText = 0xFFE8F6FA.toInt(),
            specialKeyText = 0xFF8FC3D4.toInt(),
            accentKeyText = 0xFF062331.toInt(),
            altText = 0xFF6FA8BC.toInt(),
            background = 0xFF0F2A33.toInt(),
            panel = KeyboardColors.ColorScheme.PanelColors(
                background = 0xFF0F2A33.toInt(),
                toolbarText = 0xFFE8F6FA.toInt(),
                toolbarActived = 0xFF2EC2E6.toInt(),
                toolbarIcon = 0xFF8FC3D4.toInt(),
                candidateBackground = 0xFF1A3F4E.toInt(),
                candidateText = 0xFFE8F6FA.toInt(),
                candidateIndex = 0xFF6FA8BC.toInt(),
                candidateDivider = 0xFF6FA8BC.toInt(),
                toolbarPressed = 0xFF24546A.toInt(),
            ),
            pinner = KeyboardColors.ColorScheme.PinnerColors(
                background = 0xFF1A3F4E.toInt(),
                textColor = 0xFFE8F6FA.toInt(),
                secondaryTextColor = 0xFF6FA8BC.toInt(),
            ),
        ),
    )

    private fun zipEntries(entries: Map<String, ByteArray>): ByteArray =
        ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zos ->
                entries.forEach { (name, bytes) ->
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }
        }.toByteArray()

    private fun readEntry(bytes: ByteArray, wanted: String): String? {
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == wanted) return zip.readBytes().toString(Charsets.UTF_8)
                entry = zip.nextEntry
            }
        }
        return null
    }

    @Test
    fun exportImportRoundTrips() {
        val theme = sampleTheme()
        val restored = ThemeArchive.import(ThemeArchive.export(theme))!!
        assertEquals(theme.id, restored.id)
        assertEquals(theme.name, restored.name)
        assertEquals(theme.colors.keyBackground, restored.colors.keyBackground)
        assertEquals(theme.colors.accentKeyBackground, restored.colors.accentKeyBackground)
        assertEquals(
            theme.colors.panel.candidateBackground,
            restored.colors.panel.candidateBackground,
        )
        assertEquals(theme.colors.pinner.textColor, restored.colors.pinner.textColor)
    }

    @Test
    fun themeJsonEqualsQrBody() {
        // 归档与二维码共用同一份 CompactTheme 序列化：theme.json 必须
        // 等于 ThemeCode.encode 去掉前缀后的体，不另造一套。
        val theme = sampleTheme()
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        assertEquals(
            ThemeCode.encode(theme).removePrefix(ThemeCode.PREFIX),
            themeJson,
        )
        // 且它本身就是合法的 CompactTheme，可直接走二维码解码链路。
        assertEquals(
            theme.id,
            JsonUtil.lenient.decodeFromString<CompactTheme>(themeJson).id,
        )
    }

    @Test
    fun manifestDescribesArchive() {
        val theme = sampleTheme()
        val manifest = JsonUtil.lenient.decodeFromString<ThemeArchive.Manifest>(
            readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!,
        )
        assertEquals(ThemeArchive.FORMAT, manifest.format)
        assertEquals(ThemeArchive.VERSION, manifest.version)
        assertEquals(theme.id, manifest.themeId)
        assertEquals(theme.name, manifest.themeName)
    }

    @Test
    fun importRejectsNonZip() {
        assertNull(ThemeArchive.import(ByteArray(0)))
        assertNull(ThemeArchive.import("not a zip".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun importRejectsZipWithoutThemeJson() {
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.MANIFEST_ENTRY to
                    """{"format":"${ThemeArchive.FORMAT}","version":1,"themeId":"x","themeName":"x"}"""
                        .toByteArray(Charsets.UTF_8),
            ),
        )
        assertNull(ThemeArchive.import(bytes))
    }

    @Test
    fun importRejectsManifestMismatch() {
        val theme = sampleTheme()
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to
                    """{"format":"${ThemeArchive.FORMAT}","version":1,"themeId":"other_id","themeName":"x"}"""
                        .toByteArray(Charsets.UTF_8),
            ),
        )
        assertNull(ThemeArchive.import(bytes))
    }

    @Test
    fun importRejectsWrongFormatOrVersion() {
        val theme = sampleTheme()
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val wrongFormat = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to
                    """{"format":"other-format","version":1,"themeId":"${theme.id}","themeName":"x"}"""
                        .toByteArray(Charsets.UTF_8),
            ),
        )
        assertNull(ThemeArchive.import(wrongFormat))
        val wrongVersion = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to
                    """{"format":"${ThemeArchive.FORMAT}","version":99,"themeId":"${theme.id}","themeName":"x"}"""
                        .toByteArray(Charsets.UTF_8),
            ),
        )
        assertNull(ThemeArchive.import(wrongVersion))
    }

    @Test
    fun importRejectsUnknownEntry() {
        val theme = sampleTheme()
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
                "../evil.txt" to "x".toByteArray(Charsets.UTF_8),
            ),
        )
        assertNull(ThemeArchive.import(bytes))
    }

    @Test
    fun importRejectsOversizedEntry() {
        val big = ByteArray(ThemeArchive.MAX_ENTRY_BYTES + 1) { 'x'.code.toByte() }
        val bytes = zipEntries(mapOf(ThemeArchive.THEME_ENTRY to big))
        assertNull(ThemeArchive.import(bytes))
    }

    @Test
    fun archiveFileNameSanitizesId() {
        assertEquals(
            "hime-theme-custom_archive_test.zip",
            ThemeArchive.archiveFileName(sampleTheme()),
        )
        val weird = sampleTheme().copy(id = "a/b c:d")
        assertEquals("hime-theme-a_b_c_d.zip", ThemeArchive.archiveFileName(weird))
        assertTrue(ThemeArchive.archiveFileName(sampleTheme()).endsWith(".zip"))
    }

    @Test
    fun writeArchiveZipWritesReadableFile() {
        val dir = Files.createTempDirectory("theme-archive-test").toFile()
        val file = ThemeArchive.writeArchiveZip(
            java.io.File(dir, ThemeArchive.archiveFileName(sampleTheme())),
            sampleTheme(),
        )
        assertTrue(file.isFile)
        val restored = ThemeArchive.import(file.readBytes())!!
        assertEquals(sampleTheme().id, restored.id)
    }

    /**
     * 守门测试（D 批 L1）：归档须含背景图资产——主题自带背景 id
     * 的用户图字节随包走，导入后主题逐字段相等且背景字节原样回来；
     * 背景条目写在 theme.json 之前也须认领（顺序不限）。
     */
    @Test
    fun exportImportRoundTripsWithBackground() {
        val bgId = "user_background/background_0123456789ab.png"
        val theme = sampleTheme().copy(
            colors = sampleTheme().colors.copy(backgroundImageAsset = bgId),
        )
        val bgBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val zip = ThemeArchive.export(
            theme,
            ThemeArchive.BackgroundAsset(bgId, bgBytes),
        )
        // 背景条目在包内，且 import() 老口径仍能读回主题。
        assertTrue(readEntry(zip, bgId) != null)
        val restored = ThemeArchive.import(zip)!!
        assertEquals(theme.id, restored.id)
        assertEquals(bgId, restored.colors.backgroundImageAsset)
        val withAssets = ThemeArchive.importWithAssets(zip)!!
        assertEquals(bgId, withAssets.backgroundAsset?.assetId)
        assertTrue(bgBytes.contentEquals(withAssets.backgroundAsset?.bytes ?: byteArrayOf()))
    }

    @Test
    fun importWithAssets_claimsBackgroundRegardlessOfEntryOrder() {
        val bgId = "user_background/background_0123456789ab.png"
        val theme = sampleTheme().copy(
            colors = sampleTheme().colors.copy(backgroundImageAsset = bgId),
        )
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        // 背景条目放最前：流式读到它时 theme.json 还没解析，须先收候选再认领。
        val bytes = zipEntries(
            mapOf(
                bgId to byteArrayOf(9, 8, 7),
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
            ),
        )
        val withAssets = ThemeArchive.importWithAssets(bytes)!!
        assertEquals(bgId, withAssets.backgroundAsset?.assetId)
        assertTrue(byteArrayOf(9, 8, 7).contentEquals(withAssets.backgroundAsset?.bytes ?: byteArrayOf()))
    }

    @Test
    fun exportSkipsMismatchedOrOversizedBackground() {
        val theme = sampleTheme().copy(
            colors = sampleTheme().colors.copy(
                backgroundImageAsset = "user_background/background_0123456789ab.png",
            ),
        )
        // id 与主题声明不一致：不嵌。
        val mismatched = ThemeArchive.export(
            theme,
            ThemeArchive.BackgroundAsset("user_background/background_deadbeef1234.png", byteArrayOf(1)),
        )
        assertNull(ThemeArchive.importWithAssets(mismatched)?.backgroundAsset)
        assertNull(readEntry(mismatched, "user_background/background_deadbeef1234.png"))
        // 超单条目上限：不嵌。
        val big = ThemeArchive.export(
            theme,
            ThemeArchive.BackgroundAsset(
                "user_background/background_0123456789ab.png",
                ByteArray(ThemeArchive.MAX_ENTRY_BYTES + 1),
            ),
        )
        assertNull(ThemeArchive.importWithAssets(big)?.backgroundAsset)
    }
}
