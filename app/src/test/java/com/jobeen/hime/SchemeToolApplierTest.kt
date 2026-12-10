// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeDigest
import com.jobeen.hime.data.scheme.SchemeToolApplier
import com.jobeen.hime.data.scheme.StagedSyncFile
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步写入器：暂存校验后提交、失败收集不中断、备份、删除保护、空写集不建备份。 */
class SchemeToolApplierTest {

    private fun staged(dir: File, rel: String, content: String): StagedSyncFile {
        val f = File(dir, rel)
        f.parentFile.mkdirs()
        f.writeText(content)
        val bytes = content.toByteArray(Charsets.UTF_8)
        return StagedSyncFile(rel, f, bytes.size.toLong(), SchemeDigest.gitBlobSha1(bytes))
    }

    @Test
    fun commit_writesVerifiedFiles() {
        val root = Files.createTempDirectory("applier").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "old.yaml").writeText("old")
            val staging = File(root, "staging").apply { mkdirs() }
            val files = listOf(staged(staging, "a.yaml", "hello\n"), staged(staging, "sub/b.yaml", "world\n"))
            val result = SchemeToolApplier.commit(target, files, SchemeToolApplier.Disposition.DIRECT)
            assertEquals(listOf("a.yaml", "sub/b.yaml"), result.written.sorted())
            assertTrue(result.failures.isEmpty())
            assertEquals("hello\n", File(target, "a.yaml").readText())
            assertEquals("old", File(target, "old.yaml").readText())
            assertEquals(null, result.backupDir)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commit_backupDispositionCreatesBackupFirst() {
        val root = Files.createTempDirectory("applier-backup").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "old.yaml").writeText("old")
            val staging = File(root, "staging").apply { mkdirs() }
            val result = SchemeToolApplier.commit(
                target,
                listOf(staged(staging, "a.yaml", "new\n")),
                SchemeToolApplier.Disposition.BACKUP,
            )
            assertTrue(result.written.contains("a.yaml"))
            assertTrue(result.backupDir != null)
            assertEquals("old", File(result.backupDir!!, "old.yaml").readText())
            assertEquals("new\n", File(target, "a.yaml").readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commit_corruptStagedFileCollectedNotWritten() {
        val root = Files.createTempDirectory("applier-corrupt").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            val staging = File(root, "staging").apply { mkdirs() }
            val good = staged(staging, "good.yaml", "good\n")
            val badFile = File(staging, "bad.yaml").apply { writeText("tampered\n") }
            val bad = StagedSyncFile("bad.yaml", badFile, 5, "deadbeef")
            val result = SchemeToolApplier.commit(target, listOf(good, bad), SchemeToolApplier.Disposition.DIRECT)
            assertEquals(listOf("good.yaml"), result.written)
            assertEquals(1, result.failures.size)
            assertTrue(result.failures.single().contains("bad.yaml"))
            assertFalse(File(target, "bad.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commit_emptyWriteSet_noBackupNoWrite() {
        val root = Files.createTempDirectory("applier-empty").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "a.yaml").writeText("a")
            val result = SchemeToolApplier.commit(target, emptyList(), SchemeToolApplier.Disposition.BACKUP)
            assertTrue(result.written.isEmpty())
            assertTrue(result.failures.isEmpty())
            assertEquals(null, result.backupDir)
            assertEquals(0, com.jobeen.hime.data.scheme.SchemeBackups.list(target).size)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commit_clearRemovesExistingExceptBackups() {
        val root = Files.createTempDirectory("applier-clear").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "old.yaml").writeText("old")
            File(target, ".backup-keep").mkdirs()
            File(target, ".backup-keep/x.yaml").writeText("x")
            File(target, ".hime-scheme.json").writeText("{}")
            File(target, ".hime-history.json").writeText("[]")
            val staging = File(root, "staging").apply { mkdirs() }
            val result = SchemeToolApplier.commit(
                target,
                listOf(staged(staging, "new.yaml", "new\n")),
                SchemeToolApplier.Disposition.CLEAR,
            )
            assertFalse(File(target, "old.yaml").exists())
            assertTrue(File(target, ".backup-keep/x.yaml").exists())
            assertTrue(File(target, ".hime-scheme.json").exists())
            assertTrue(File(target, ".hime-history.json").exists())
            assertTrue(File(target, "new.yaml").exists())
            assertTrue(result.failures.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun deleteRelative_refusesTraversalAndProtected() {
        val root = Files.createTempDirectory("applier-del").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "a.yaml").writeText("a")
            File(target, ".backup-x").mkdirs()
            assertFalse(SchemeToolApplier.deleteRelative(target, "../escape.yaml"))
            assertFalse(SchemeToolApplier.deleteRelative(target, ".backup-x/a.yaml"))
            assertFalse(SchemeToolApplier.deleteRelative(target, ".staging/a.yaml"))
            assertTrue(SchemeToolApplier.deleteRelative(target, "a.yaml"))
            assertFalse(File(target, "a.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun commit_traversalStagedFileRejected() {
        // S3 回归钉子：commit 收到 relPath 为 ../escape.yaml 的 staged
        // 文件时拒绝写入（守卫在 SchemeZipRoot.safeTarget，见
        // SchemeToolApplier.commit）；written 为空、failures 含该项、
        // 目标目录外无文件。
        val root = Files.createTempDirectory("applier-traversal").toFile()
        try {
            val target = File(root, "pkg").apply { mkdirs() }
            val staging = File(root, "staging").apply { mkdirs() }
            val stagedFile = File(staging, "escape.yaml").apply { writeText("escape\n") }
            val bytes = "escape\n".toByteArray(Charsets.UTF_8)
            val item = StagedSyncFile(
                "../escape.yaml", stagedFile, bytes.size.toLong(), SchemeDigest.gitBlobSha1(bytes),
            )
            val result = SchemeToolApplier.commit(
                target, listOf(item), SchemeToolApplier.Disposition.DIRECT,
            )
            assertTrue(result.written.isEmpty())
            assertEquals(1, result.failures.size)
            assertTrue(result.failures.single().contains("../escape.yaml"))
            assertFalse(File(target, "escape.yaml").exists())
            assertFalse(File(root, "escape.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }
}
