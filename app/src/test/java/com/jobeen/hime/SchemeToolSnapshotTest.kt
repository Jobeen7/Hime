// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeDigest
import com.jobeen.hime.data.scheme.SchemeSnapshot
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 目录快照：相对路径（/ 分隔）、大小、哈希；过滤器生效；进度回调。 */
class SchemeToolSnapshotTest {

    @Test
    fun fromDirectory_listsFilesWithSizeAndSha() {
        val root = Files.createTempDirectory("snap-root").toFile()
        try {
            File(root, "a.yaml").writeText("a: 1\n")
            File(root, "sub").mkdirs()
            File(root, "sub/b.yaml").writeText("b: 2\n")
            val entries = SchemeSnapshot.fromDirectory(root, SchemeDigest.ShaKind.GIT_BLOB_SHA1)
            assertEquals(listOf("a.yaml", "sub/b.yaml"), entries.map { it.path })
            val a = entries.single { it.path == "a.yaml" }
            assertEquals(5L, a.size)
            assertEquals(SchemeDigest.gitBlobSha1(File(root, "a.yaml")), a.sha)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fromDirectory_filterExcludesBlacklisted() {
        val root = Files.createTempDirectory("snap-filter").toFile()
        try {
            File(root, "keep.yaml").writeText("x")
            File(root, "skip.png").writeText("x")
            File(root, ".git").mkdirs()
            File(root, ".git/config").writeText("x")
            val entries = SchemeSnapshot.fromDirectory(
                root,
                SchemeDigest.ShaKind.SHA256,
                filter = { path -> com.jobeen.hime.data.scheme.SchemeFilter.keep(path) },
            )
            assertEquals(listOf("keep.yaml"), entries.map { it.path })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fromDirectory_progressCalled() {
        val root = Files.createTempDirectory("snap-progress").toFile()
        try {
            repeat(3) { File(root, "f$it.yaml").writeText("x") }
            var last = 0
            SchemeSnapshot.fromDirectory(root, SchemeDigest.ShaKind.SHA256) { last = it }
            assertEquals(3, last)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun fromDirectory_missingRoot_empty() {
        val missing = File(Files.createTempDirectory("snap-missing").toFile(), "nope")
        assertTrue(SchemeSnapshot.fromDirectory(missing, SchemeDigest.ShaKind.SHA256).isEmpty())
    }
}
