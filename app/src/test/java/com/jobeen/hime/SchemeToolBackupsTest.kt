// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeBackups
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 备份 .backup-时间戳：整目录备份（排除自有目录）、列出/恢复/删除、只认前缀目录。 */
class SchemeToolBackupsTest {

    private fun packageDir(): File {
        val dir = Files.createTempDirectory("backup-pkg").toFile()
        File(dir, "a.yaml").writeText("v1")
        File(dir, "sub").mkdirs()
        File(dir, "sub/b.yaml").writeText("v1")
        return dir
    }

    @Test
    fun createBackup_copiesFilesExcludesOwnedDirs() {
        val dir = packageDir()
        try {
            File(dir, ".staging").mkdirs()
            File(dir, ".staging/tmp.yaml").writeText("tmp")
            File(dir, "build").mkdirs()
            File(dir, "build/out.yaml").writeText("built")
            File(dir, ".backup-old").mkdirs()
            File(dir, ".backup-old/x.yaml").writeText("old")
            val backup = SchemeBackups.createBackup(dir)
            assertTrue(backup != null)
            assertTrue(File(backup!!, "a.yaml").exists())
            assertTrue(File(backup, "sub/b.yaml").exists())
            assertFalse(File(backup, ".staging").exists())
            assertFalse(File(backup, "build").exists())
            assertFalse(File(backup, ".backup-old").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun list_onlyPrefixDirsNewestFirst() {
        val dir = packageDir()
        try {
            File(dir, ".backup-20260101-000000").mkdirs()
            File(dir, ".backup-20261209-120000").mkdirs()
            File(dir, "plain").mkdirs()
            assertEquals(
                listOf(".backup-20261209-120000", ".backup-20260101-000000"),
                SchemeBackups.list(dir).map { it.name },
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restore_backsUpCurrentFirstThenRestoresOld() {
        val dir = packageDir()
        try {
            val backup = SchemeBackups.createBackup(dir)!!
            File(dir, "a.yaml").writeText("v2")
            assertTrue(SchemeBackups.restore(dir, backup))
            assertEquals("v1", File(dir, "a.yaml").readText())
            // 恢复前对当前状态又备了一份：备份数变为 2。
            assertEquals(2, SchemeBackups.list(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun restore_refusesBackupOutsidePackageDir() {
        val dir = packageDir()
        val outside = Files.createTempDirectory("backup-out").toFile()
        try {
            val foreign = File(outside, ".backup-20261209-000000").apply { mkdirs() }
            assertFalse(SchemeBackups.restore(dir, foreign))
            assertEquals("v1", File(dir, "a.yaml").readText())
        } finally {
            dir.deleteRecursively()
            outside.deleteRecursively()
        }
    }

    @Test
    fun delete_onlyPrefixDir() {
        val dir = packageDir()
        try {
            val backup = File(dir, ".backup-20261209-000000").apply { mkdirs() }
            val plain = File(dir, "plain").apply { mkdirs() }
            assertTrue(SchemeBackups.delete(backup))
            assertFalse(backup.exists())
            assertFalse(SchemeBackups.delete(plain))
            assertTrue(plain.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backupName_hasPrefixAndTimestampShape() {
        val name = SchemeBackups.backupName()
        assertTrue(name.startsWith(SchemeBackups.PREFIX))
        assertTrue(name.matches(Regex("\\.backup-\\d{8}-\\d{6}")))
    }
}
