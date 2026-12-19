package com.jobeen.hime.base.util

import com.jobeen.hime.base.speech.OfflineAsrModelCatalog
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B-L9：.tar.bz2 解压不处理符号链接／硬链接条目，不跟随既有链接写出。 */
class TarBz2ExtractorTest {

    private sealed interface TarEntry {
        data class File(val name: String, val content: ByteArray) : TarEntry
        data class Symlink(val name: String, val target: String) : TarEntry
        data class Hardlink(val name: String, val target: String) : TarEntry
    }

    private fun buildArchive(file: File, entries: List<TarEntry>) {
        BZip2CompressorOutputStream(FileOutputStream(file)).use { bzOut ->
            TarArchiveOutputStream(bzOut).use { tarOut ->
                for (entry in entries) {
                    when (entry) {
                        is TarEntry.File -> {
                            val tarEntry = TarArchiveEntry(entry.name)
                            tarEntry.size = entry.content.size.toLong()
                            tarOut.putArchiveEntry(tarEntry)
                            tarOut.write(entry.content)
                            tarOut.closeArchiveEntry()
                        }
                        is TarEntry.Symlink -> {
                            val tarEntry =
                                TarArchiveEntry(entry.name, TarArchiveEntry.LF_SYMLINK)
                            tarEntry.linkName = entry.target
                            tarOut.putArchiveEntry(tarEntry)
                            tarOut.closeArchiveEntry()
                        }
                        is TarEntry.Hardlink -> {
                            val tarEntry =
                                TarArchiveEntry(entry.name, TarArchiveEntry.LF_LINK)
                            tarEntry.linkName = entry.target
                            tarOut.putArchiveEntry(tarEntry)
                            tarOut.closeArchiveEntry()
                        }
                    }
                }
                tarOut.finish()
            }
        }
    }

    @Test
    fun symlinkEntry_skipped_noLinkCreated() {
        runWithTempDir { root ->
            val archive = File(root, "test.tar.bz2")
            buildArchive(
                archive,
                listOf(
                    TarEntry.File("victim.txt", "keep".toByteArray()),
                    TarEntry.Symlink("mylink", "victim.txt"),
                ),
            )
            val dest = File(root, "dest")
            TarBz2ExtractorUtil.extract(archive, dest)
            assertFalse(File(dest, "mylink").exists())
            assertEquals("keep", File(dest, "victim.txt").readText())
        }
    }

    @Test
    fun hardlinkEntry_skipped() {
        runWithTempDir { root ->
            val archive = File(root, "test.tar.bz2")
            buildArchive(
                archive,
                listOf(
                    TarEntry.File("victim.txt", "keep".toByteArray()),
                    TarEntry.Hardlink("hard", "victim.txt"),
                ),
            )
            val dest = File(root, "dest")
            TarBz2ExtractorUtil.extract(archive, dest)
            assertFalse(File(dest, "hard").exists())
            assertEquals("keep", File(dest, "victim.txt").readText())
        }
    }

    @Test
    fun fileEntry_doesNotFollowPreexistingSymlink() {
        runWithTempDir { root ->
            val dest = File(root, "dest").apply { mkdirs() }
            val victim = File(dest, "victim.txt").apply { writeText("keep") }
            // 解压前目标位置已是符号链接（指向 dest 内的受害文件）
            com.jobeen.hime.testsupport.createSymlinkOrAssumeOnWindows(File(dest, "link").toPath(), victim.toPath())
            val archive = File(root, "test.tar.bz2")
            buildArchive(archive, listOf(TarEntry.File("link", "pwned".toByteArray())))
            TarBz2ExtractorUtil.extract(archive, dest)
            // 链接被删、写成真实文件；受害文件原样
            assertFalse(Files.isSymbolicLink(File(dest, "link").toPath()))
            assertEquals("pwned", File(dest, "link").readText())
            assertEquals("keep", victim.readText())
        }
    }

    @Test
    fun normalFiles_stillExtract() {
        runWithTempDir { root ->
            val archive = File(root, "test.tar.bz2")
            buildArchive(
                archive,
                listOf(
                    TarEntry.File("a.txt", "a".toByteArray()),
                    TarEntry.File("sub/b.txt", "b".toByteArray()),
                ),
            )
            val dest = File(root, "dest")
            TarBz2ExtractorUtil.extract(archive, dest)
            assertEquals("a", File(dest, "a.txt").readText())
            assertEquals("b", File(dest, "sub/b.txt").readText())
        }
    }

    /**
     * 口径守卫：tar 上限有意大于资源 ZIP 上限（256MiB/512MiB），因为 tar
     * 通道装离线语音模型包。编目最大包压缩后已近 1GB（见
     * OfflineAsrModelCatalog），解压后只会更大；总量上限若被收紧到
     * 该包体积之下，该模型将永远无法安装。收紧 tar 上限前须先核对编目。
     */
    @Test
    fun entryCountBeyondLimit_rejected() {
        runWithTempDir { root ->
            val archive = File(root, "many.tar.bz2")
            buildArchive(
                archive,
                listOf(
                    TarEntry.File("a.txt", "a".toByteArray()),
                    TarEntry.File("b.txt", "b".toByteArray()),
                    TarEntry.File("c.txt", "c".toByteArray()),
                ),
            )
            assertThrows(TarBz2ExtractorUtil.ExtractLimitException::class.java) {
                TarBz2ExtractorUtil.extract(archive, File(root, "out"), maxEntries = 2)
            }
        }
    }

    @Test
    fun tarLimits_coverLargestCatalogModel() {
        val largestArchive = OfflineAsrModelCatalog.MODELS.maxOf { it.sizeBytes }
        assertTrue(TarBz2ExtractorUtil.MAX_TOTAL_BYTES > largestArchive)
        assertTrue(TarBz2ExtractorUtil.MAX_ENTRY_BYTES > ResourceExtractorUtil.MAX_ENTRY_BYTES)
        assertTrue(TarBz2ExtractorUtil.MAX_TOTAL_BYTES > ResourceExtractorUtil.MAX_TOTAL_BYTES)
    }
}
