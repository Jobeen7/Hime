// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeDigest
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Test

/** 摘要：git blob sha1 与 sha256，含已知向量与流式跨 buffer 一致性。 */
class SchemeToolDigestTest {

    @Test
    fun gitBlobSha1_emptyFile_matchesKnownEmptyBlob() {
        val file = Files.createTempFile("digest-empty", ".txt").toFile()
        try {
            assertEquals(
                "e69de29bb2d1d6434b8b29ae775ad8c2e48c5391",
                SchemeDigest.gitBlobSha1(file),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun gitBlobSha1_helloNewline_matchesGitHashObject() {
        // echo hello | git hash-object --stdin
        val bytes = "hello\n".toByteArray(Charsets.UTF_8)
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", SchemeDigest.gitBlobSha1(bytes))
        val file = Files.createTempFile("digest-hello", ".txt").toFile()
        try {
            file.writeBytes(bytes)
            assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", SchemeDigest.gitBlobSha1(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun sha256_knownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            SchemeDigest.sha256(ByteArray(0)),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            SchemeDigest.sha256("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun gitBlobSha1_largeFile_fileAndBytesAgreeAcrossBuffer() {
        // 20KB 跨 8KB 流式 buffer：文件流式读与内存版结果一致。
        val bytes = ByteArray(20 * 1024) { (it % 251).toByte() }
        val file = Files.createTempFile("digest-large", ".bin").toFile()
        try {
            file.writeBytes(bytes)
            assertEquals(SchemeDigest.gitBlobSha1(bytes), SchemeDigest.gitBlobSha1(file))
            assertEquals(
                SchemeDigest.gitBlobSha1(bytes),
                SchemeDigest.of(file, SchemeDigest.ShaKind.GIT_BLOB_SHA1),
            )
            assertEquals(
                SchemeDigest.sha256(bytes),
                SchemeDigest.of(file, SchemeDigest.ShaKind.SHA256),
            )
        } finally {
            file.delete()
        }
    }
}
