// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.util.DigestUtil
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** B5(a) 附件传输纯函数：MIME 分流、命名、SHA-256、有界复制、staging、淘汰。 */
class ClipAttachmentTransferTest {

    @Test
    fun typeForMime_splitsImageAndFile() {
        assertEquals(ClipKind.IMAGE, ClipAttachmentTransfer.typeForMime("image/png"))
        assertEquals(ClipKind.IMAGE, ClipAttachmentTransfer.typeForMime("IMAGE/JPEG"))
        assertEquals(ClipKind.FILE, ClipAttachmentTransfer.typeForMime("application/pdf"))
        assertEquals(ClipKind.FILE, ClipAttachmentTransfer.typeForMime(null))
    }

    @Test
    fun fileNameFor_usesSha256AndMimeExtension() {
        val sha = "a".repeat(64)
        assertEquals("$sha.png", ClipAttachmentTransfer.fileNameFor(sha, "image/png"))
        assertEquals("$sha.jpg", ClipAttachmentTransfer.fileNameFor(sha, "image/jpeg"))
        assertEquals("$sha.bin", ClipAttachmentTransfer.fileNameFor(sha, "application/octet-stream"))
        assertEquals("$sha.bin", ClipAttachmentTransfer.fileNameFor(sha, null))
    }

    @Test
    fun digestUtilSha256Hex_matchesKnownVector() {
        val dir = Files.createTempDirectory("attach-test").toFile()
        val file = File(dir, "abc.txt").apply { writeBytes("abc".toByteArray(Charsets.UTF_8)) }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DigestUtil.sha256Hex(file),
        )
    }

    @Test
    fun isSha256Hex_onlyAccepts64Hex() {
        assertTrue(ClipAttachmentTransfer.isSha256Hex("a".repeat(64)))
        assertTrue(ClipAttachmentTransfer.isSha256Hex("A1".repeat(32)))
        assertFalse(ClipAttachmentTransfer.isSha256Hex("a".repeat(63)))
        assertFalse(ClipAttachmentTransfer.isSha256Hex("g".repeat(64)))
        assertFalse(ClipAttachmentTransfer.isSha256Hex("abcdef12"))
    }

    @Test
    fun copyBounded_exactFitPasses() {
        val out = ByteArrayOutputStream()
        val n = ClipAttachmentTransfer.copyBounded(
            ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)), out, 5,
        )
        assertEquals(5L, n)
        assertEquals("hello", out.toString(Charsets.UTF_8))
    }

    @Test
    fun copyBounded_overLimitThrows() {
        val out = ByteArrayOutputStream()
        runCatching {
            ClipAttachmentTransfer.copyBounded(
                ByteArrayInputStream("hello!".toByteArray(Charsets.UTF_8)), out, 5,
            )
        }.onSuccess { throw AssertionError("over-limit copy must throw") }
            .onFailure { assertTrue(it is IOException) }
    }

    @Test
    fun stageStream_namesByContentHash() {
        val cache = Files.createTempDirectory("attach-cache").toFile()
        val staged = ClipAttachmentTransfer.stageStream(
            ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)), "image/png", cache,
        )
        assertEquals(
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824.png",
            staged.fileName,
        )
        assertEquals(5L, staged.sizeBytes)
        assertEquals(ClipKind.IMAGE, staged.kind)
        assertTrue(staged.file.isFile)
        assertEquals("hello", staged.file.readText(Charsets.UTF_8))
        // 同内容再 stage 一次复用同一文件，不留重复。
        val again = ClipAttachmentTransfer.stageStream(
            ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)), "image/png", cache,
        )
        assertEquals(staged.file, again.file)
    }

    @Test
    fun stageStream_overLimitThrowsAndLeavesNoStrayFile() {
        val cache = Files.createTempDirectory("attach-cache-over").toFile()
        val big = ByteArray((ClipAttachmentTransfer.MAX_ATTACHMENT_BYTES + 1).toInt())
        runCatching {
            ClipAttachmentTransfer.stageStream(ByteArrayInputStream(big), "image/png", cache)
        }.onSuccess { throw AssertionError("over-limit stage must throw") }
            .onFailure { assertTrue(it is IOException) }
        assertEquals(0, ClipAttachmentTransfer.attachmentDir(cache).listFiles()?.size ?: 0)
    }

    @Test
    fun pruneAttachments_keepsNewest32() {
        val cache = Files.createTempDirectory("attach-prune").toFile()
        val dir = ClipAttachmentTransfer.attachmentDir(cache).apply { mkdirs() }
        val now = System.currentTimeMillis()
        for (i in 0 until 35) {
            File(dir, "f$i.bin").apply {
                writeBytes(byteArrayOf(i.toByte()))
                setLastModified(now - (35 - i) * 1000L)
            }
        }
        ClipAttachmentTransfer.pruneAttachments(dir)
        val kept = dir.listFiles()?.map { it.name }?.toSet().orEmpty()
        assertEquals(32, kept.size)
        assertFalse(kept.contains("f0.bin"))
        assertFalse(kept.contains("f2.bin"))
        assertTrue(kept.contains("f34.bin"))
    }

    @Test
    fun attachmentFileForName_stripsDirectories() {
        val cache = Files.createTempDirectory("attach-name").toFile()
        assertEquals(
            "evil.png",
            ClipAttachmentTransfer.attachmentFileForName(cache, "../evil.png").name,
        )
        assertEquals(
            "c.png",
            ClipAttachmentTransfer.attachmentFileForName(cache, "a/b/c.png").name,
        )
        assertEquals(
            "attachment.bin",
            ClipAttachmentTransfer.attachmentFileForName(cache, "").name,
        )
        assertEquals(
            "attachment.bin",
            ClipAttachmentTransfer.attachmentFileForName(cache, "..").name,
        )
    }
}
