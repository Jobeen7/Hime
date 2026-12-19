package com.jobeen.hime.secfix

import com.jobeen.hime.base.log.DiagExport
import com.jobeen.hime.base.util.DifferentialResult
import com.jobeen.hime.base.util.ManifestEntry
import com.jobeen.hime.base.util.ResourceExtractorUtil
import com.jobeen.hime.base.util.ResourceManifest
import com.jobeen.hime.base.util.TarBz2ExtractorUtil
import com.jobeen.hime.base.util.extractDifferential
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.KeyboardThemePresets
import com.jobeen.hime.data.keyboard.theme.ThemeImport
import com.jobeen.hime.error.DeepErrorMapper
import com.jobeen.hime.testsupport.runWithTempDir
import com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** G 组：字体穿越、主题撞名、诊断清理、错误文案、资源差量/tar 上限。 */
class GResourceThemeTest {

    @Test
    fun fontChoiceParse_traversalFallsBack() {
        assertEquals(FontChoice.Follow, FontChoice.parse("file:../../evil.ttf"))
        assertEquals(FontChoice.Follow, FontChoice.parse("file:/sdcard/evil.ttf"))
        assertEquals(FontChoice.Follow, FontChoice.parse("file:sub/evil.ttf"))
        assertEquals(
            FontChoice.Imported("abc123.ttf"),
            FontChoice.parse("file:abc123.ttf"),
        )
    }

    @Test
    fun themeImport_takenIdsGetFreshId() {
        val existing = KeyboardThemePresets.Light.copy(id = "my_theme", name = "mine")
        KeyboardThemePresets.setCustomThemes(listOf(existing))
        try {
            val reserved = ThemeImport.withFreshIdIfTaken(
                KeyboardThemePresets.Light.copy(id = "amoled"),
            )
            assertTrue(reserved.id != "amoled")
            val collision = ThemeImport.withFreshIdIfTaken(
                KeyboardThemePresets.Light.copy(id = "my_theme", name = "evil"),
            )
            assertTrue(collision.id != "my_theme")
            val fresh = ThemeImport.withFreshIdIfTaken(
                KeyboardThemePresets.Light.copy(id = "brand_new"),
            )
            assertEquals("brand_new", fresh.id)
        } finally {
            KeyboardThemePresets.setCustomThemes(emptyList())
        }
    }

    @Test
    fun diagExport_prunesOldZips() {
        runWithTempDir { root ->
            val first = DiagExport.diagZipFile(root, "20260101-000000")
            DiagExport.writeDiagZip(first, "old")
            val second = DiagExport.diagZipFile(root, "20260102-000000")
            DiagExport.writeDiagZip(second, "new")
            assertFalse(first.exists())
            assertTrue(second.isFile)
        }
    }

    @Test
    fun deepErrorMapper_urlColonTailNotLeaked() {
        assertEquals(
            "M",
            DeepErrorMapper.sanitizeTail(
                "列出服务器文件失败：HTTP 500（https://user:pass@host/dav）",
                "M",
            ),
        )
        // 整条无特征的应用层提示保持原文。
        assertEquals(
            "move failed: skin1",
            DeepErrorMapper.sanitizeTail("move failed: skin1", "M"),
        )
    }

    private fun zipBytes(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun manifestEntry(path: String, content: String): ManifestEntry {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(bytes) }.value
        return ManifestEntry(path, bytes.size.toLong(), "%08x".format(crc))
    }

    @Test
    fun differential_luaEntryNeverSkippedOnCrc() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val lua = File(dest, "shared/lua/evil.lua").apply {
                parentFile.mkdirs()
                writeText("planted!")
            }
            // 清单 CRC 按植入内容算（模拟 CRC 碰撞）：仍须被包内覆写。
            val manifest = ResourceManifest(
                entries = listOf(manifestEntry("shared/lua/evil.lua", "planted!")),
            )
            val result = extractDifferential(
                ByteArrayInputStream(
                    zipBytes(mapOf("shared/lua/evil.lua" to "genuine!")),
                ),
                dest,
                manifest,
            )
            assertEquals(DifferentialResult.OK, result)
            assertEquals("genuine!", lua.readText())
        }
    }

    @Test
    fun differential_pruneDoesNotFollowSymlinkedDir() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val outside = File(root, "outside").apply { mkdirs() }
            val victim = File(outside, "keep.txt").apply { writeText("keep") }
            File(dest, "shared").mkdirs()
            createSymlinkOrAssumeOnWindows(
                File(dest, "shared/link").toPath(),
                outside.toPath(),
            )
            val manifest = ResourceManifest(
                entries = listOf(manifestEntry("shared/a.txt", "a")),
            )
            val result = extractDifferential(
                ByteArrayInputStream(zipBytes(mapOf("shared/a.txt" to "a"))),
                dest,
                manifest,
            )
            assertEquals(DifferentialResult.OK, result)
            assertTrue(victim.isFile)
            assertEquals("keep", victim.readText())
        }
    }

    @Test
    fun extractor_tmpSymlinkNotFollowed() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val victim = File(root, "victim.txt").apply { writeText("keep") }
            createSymlinkOrAssumeOnWindows(
                File(dest, "a.txt.tmp").toPath(),
                victim.toPath(),
            )
            val ok = ResourceExtractorUtil.extract(
                ByteArrayInputStream(zipBytes(mapOf("a.txt" to "new"))),
                dest,
            )
            assertTrue(ok)
            assertEquals("keep", victim.readText())
            assertEquals("new", File(dest, "a.txt").readText())
        }
    }

    private fun tarBytes(entries: List<Pair<String, ByteArray>>): File {
        val file = Files.createTempFile("g-tar-", ".tar.bz2").toFile()
        BZip2CompressorOutputStream(FileOutputStream(file)).use { bzOut ->
            TarArchiveOutputStream(bzOut).use { tarOut ->
                entries.forEach { (name, content) ->
                    val entry = TarArchiveEntry(name)
                    entry.size = content.size.toLong()
                    tarOut.putArchiveEntry(entry)
                    tarOut.write(content)
                    tarOut.closeArchiveEntry()
                }
                tarOut.finish()
            }
        }
        return file
    }

    @Test
    fun tar_filteredEntryCountsTowardLimit() {
        runWithTempDir { root ->
            val archive = tarBytes(listOf("big.bin" to ByteArray(4096)))
            assertThrows(TarBz2ExtractorUtil.ExtractLimitException::class.java) {
                TarBz2ExtractorUtil.extract(
                    archive,
                    File(root, "dest"),
                    filter = { false },
                    maxEntryBytes = 1024,
                )
            }
        }
    }

    @Test
    fun tar_unsafeEntryCountsTowardLimit() {
        runWithTempDir { root ->
            val archive = tarBytes(listOf("../evil.bin" to ByteArray(4096)))
            assertThrows(TarBz2ExtractorUtil.ExtractLimitException::class.java) {
                TarBz2ExtractorUtil.extract(
                    archive,
                    File(root, "dest"),
                    maxEntryBytes = 1024,
                )
            }
            assertFalse(File(root, "evil.bin").exists())
        }
    }
}
