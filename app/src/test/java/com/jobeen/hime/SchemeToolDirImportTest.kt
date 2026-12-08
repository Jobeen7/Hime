// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeDirImport
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 外部目录导入为方案包：复制进目标、跳过 .backup-*、目标已存在拒绝、空目录不产生空包。 */
class SchemeToolDirImportTest {

    @Test
    fun importAsPackage_copiesFilesSkipsBackups() {
        val root = Files.createTempDirectory("dirimport").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            File(src, "a.schema.yaml").writeText("schema:\n  schema_id: a\n")
            File(src, "sub").mkdirs()
            File(src, "sub/b.yaml").writeText("b")
            File(src, ".backup-20260101").mkdirs()
            File(src, ".backup-20260101/old.yaml").writeText("old")
            val target = File(root, "pkg")
            assertTrue(SchemeDirImport.importAsPackage(src, target))
            assertTrue(File(target, "a.schema.yaml").exists())
            assertTrue(File(target, "sub/b.yaml").exists())
            assertFalse(File(target, ".backup-20260101").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun importAsPackage_existingTargetRefused() {
        val root = Files.createTempDirectory("dirimport-exists").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            File(src, "a.yaml").writeText("a")
            val target = File(root, "pkg").apply { mkdirs() }
            File(target, "keep.yaml").writeText("keep")
            assertFalse(SchemeDirImport.importAsPackage(src, target))
            assertEquals("keep", File(target, "keep.yaml").readText())
            assertFalse(File(target, "a.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun importAsPackage_emptySourceNoPackage() {
        val root = Files.createTempDirectory("dirimport-empty").toFile()
        try {
            val src = File(root, "src").apply { mkdirs() }
            val target = File(root, "pkg")
            assertFalse(SchemeDirImport.importAsPackage(src, target))
            assertFalse(target.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun isEmptyDir_states() {
        val root = Files.createTempDirectory("dirimport-isempty").toFile()
        try {
            val empty = File(root, "e").apply { mkdirs() }
            assertTrue(SchemeDirImport.isEmptyDir(empty))
            File(empty, "x").writeText("x")
            assertFalse(SchemeDirImport.isEmptyDir(empty))
            assertTrue(SchemeDirImport.isEmptyDir(File(root, "missing")))
        } finally {
            root.deleteRecursively()
        }
    }
}
