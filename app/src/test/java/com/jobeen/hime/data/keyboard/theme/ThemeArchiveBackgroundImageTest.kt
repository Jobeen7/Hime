// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.keyboard.theme

import com.jobeen.hime.base.util.JsonUtil
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-H8 守门（虎鹅对照 M-8）：主题 ZIP 分享/备份须含背景图资产。
 * 现状：`ThemeArchive` v1 只有 theme.json + manifest.json，导入遇未知条目
 * 直接拒收——背景图无处可放，分享/备份后主题只剩配色。修法：归档格式扩到
 * 图片条目（条目名即资产 id，统一格式见 ThemeArchive KDoc；与 theme.json
 * 的 `bi` 资产 id 交叉核对）；导入带回图片字节与
 * `backgroundImageMissing` 标志（有图无条目时不静默丢图，调用方须提示）。
 * UI 入口（⋮ 菜单“导出归档 ZIP”）归 D 批 L1，本批只做格式层。
 */
class ThemeArchiveBackgroundImageTest {

    /** 真实 1x1 PNG（PIL 生成，与 UserBackgroundDecodableTest 同夹具）。 */
    private val pngBytes: ByteArray = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4z8AAAAMBAQDJ/pLvAAAAAElFTkSuQmCC",
    )

    private fun sampleTheme(withImage: Boolean) = KeyboardTheme(
        id = "custom_archive_bg_test",
        name = "归档背景图测试",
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
            backgroundImageAsset = if (withImage) "skins/pack-x/assets/bg.png" else null,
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

    private fun entryNames(bytes: ByteArray): List<String> {
        val names = ArrayList<String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                names.add(entry.name)
                entry = zip.nextEntry
            }
        }
        return names
    }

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

    @Test fun exportWithBackgroundImage_roundTripsBytes() {
        val theme = sampleTheme(withImage = true)
        val bytes = ThemeArchive.export(
            theme,
            ThemeArchive.BackgroundAsset("skins/pack-x/assets/bg.png", pngBytes),
        )
        assertTrue(entryNames(bytes).contains("skins/pack-x/assets/bg.png"))
        val restored = ThemeArchive.importWithAssets(bytes)!!
        assertEquals(theme.id, restored.theme.id)
        assertEquals("skins/pack-x/assets/bg.png", restored.backgroundAsset?.assetId)
        assertArrayEquals(pngBytes, restored.backgroundAsset?.bytes)
        assertFalse(restored.backgroundImageMissing)
        // 旧 import() 口径不变：仍只返主题。
        assertEquals(theme.id, ThemeArchive.import(bytes)!!.id)
    }

    @Test fun exportWithoutBytes_flagsMissingOnImport() {
        val theme = sampleTheme(withImage = true)
        val bytes = ThemeArchive.export(theme)
        val restored = ThemeArchive.importWithAssets(bytes)!!
        assertEquals(theme.id, restored.theme.id)
        assertNull(restored.backgroundAsset)
        assertTrue(restored.backgroundImageMissing)
    }

    @Test fun exportWithoutImage_unchangedTwoEntries() {
        val theme = sampleTheme(withImage = false)
        val bytes = ThemeArchive.export(theme)
        assertEquals(
            listOf(ThemeArchive.THEME_ENTRY, ThemeArchive.MANIFEST_ENTRY),
            entryNames(bytes),
        )
        val restored = ThemeArchive.importWithAssets(bytes)!!
        assertNull(restored.backgroundAsset)
        assertFalse(restored.backgroundImageMissing)
    }

    @Test fun importRejectsUnsafeImageEntry() {
        val theme = sampleTheme(withImage = true)
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
                "assets/../../evil.png" to pngBytes,
            ),
        )
        assertNull(ThemeArchive.importWithAssets(bytes))
        assertNull(ThemeArchive.import(bytes))
    }

    @Test fun importRejectsSecondImageEntry() {
        val theme = sampleTheme(withImage = true)
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
                "assets/bg.png" to pngBytes,
                "assets/bg2.png" to pngBytes,
            ),
        )
        assertNull(ThemeArchive.importWithAssets(bytes))
    }

    @Test fun importRejectsImageEntryWithoutThemeImage() {
        val theme = sampleTheme(withImage = false)
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
                "assets/bg.png" to pngBytes,
            ),
        )
        assertNull(ThemeArchive.importWithAssets(bytes))
    }

    @Test fun importRejectsImageEntryNameMismatch() {
        val theme = sampleTheme(withImage = true)
        val themeJson = readEntry(ThemeArchive.export(theme), ThemeArchive.THEME_ENTRY)!!
        val manifest = readEntry(ThemeArchive.export(theme), ThemeArchive.MANIFEST_ENTRY)!!
        val bytes = zipEntries(
            mapOf(
                ThemeArchive.THEME_ENTRY to themeJson.toByteArray(Charsets.UTF_8),
                ThemeArchive.MANIFEST_ENTRY to manifest.toByteArray(Charsets.UTF_8),
                "assets/other.png" to pngBytes,
            ),
        )
        assertNull(ThemeArchive.importWithAssets(bytes))
    }

    @Test fun manifestVersionIsTwo() {
        val manifest = JsonUtil.lenient.decodeFromString<ThemeArchive.Manifest>(
            readEntry(ThemeArchive.export(sampleTheme(withImage = false)), ThemeArchive.MANIFEST_ENTRY)!!,
        )
        assertEquals(2, manifest.version)
    }
}
