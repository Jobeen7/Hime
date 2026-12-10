// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeHistoryStore
import com.jobeen.hime.data.scheme.SchemeManifestStore
import com.jobeen.hime.data.scheme.SchemeSource
import com.jobeen.hime.data.scheme.SchemeToolFinish
import com.jobeen.hime.data.scheme.SyncMode
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 同步收尾：写清单+追加历史+词库自检+预选 schema；不自动部署（只写文件）。 */
class SchemeToolFinishTest {

    private fun pkgDir(): File {
        val dir = Files.createTempDirectory("finish-pkg").toFile()
        File(dir, "default.yaml").writeText("schema_list:\n  - schema: a\n")
        File(dir, "a.schema.yaml").writeText(
            "schema:\n  schema_id: a\ntranslator:\n  dictionary: lost_dict\n",
        )
        return dir
    }

    @Test
    fun finish_writesManifestHistorySelfCheckPreselect() {
        val dir = pkgDir()
        try {
            val result = SchemeToolFinish.finish(
                packageDir = dir,
                source = SchemeSource.GitRepo("github", "owner/repo", "main", ""),
                commit = "abc",
                mode = SyncMode.INCREMENTAL,
                disposition = "DIRECT",
                written = listOf("a.schema.yaml"),
                added = 1,
                modified = 0,
                deleted = 0,
                bytes = 100,
                failures = emptyList(),
                backupName = null,
                files = listOf(SchemeEntry("a.schema.yaml", 100, "sha-a")),
                catalogSchemaList = emptyList(),
            )
            assertTrue(result.manifestWritten)
            assertTrue(result.historyAppended)
            assertEquals("abc", SchemeManifestStore.read(dir)?.lastCommit)
            assertEquals(1, SchemeHistoryStore.read(dir).size)
            assertEquals(listOf("a" to "lost_dict"), result.selfCheckIssues.map { it.schemaId to it.dictionary })
            assertEquals(listOf("a"), result.preselected)
            assertTrue(result.preselectWritten)
            assertTrue(File(dir, "default.custom.yaml").exists())
            assertTrue(File(dir, "default.custom.yaml").readText().contains("- schema: a"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun finish_existingCustomYamlLeftUntouched() {
        val dir = pkgDir()
        try {
            File(dir, "default.custom.yaml").writeText("patch:\n  schema_list:\n    - schema: keep\n")
            val result = SchemeToolFinish.finish(
                packageDir = dir,
                source = SchemeSource.GitRepo("github", "owner/repo", "main", ""),
                commit = null,
                mode = SyncMode.OVERWRITE,
                disposition = "BACKUP",
                written = emptyList(),
                added = 0,
                modified = 0,
                deleted = 0,
                bytes = 0,
                failures = emptyList(),
                backupName = ".backup-20261209-000000",
                files = emptyList(),
                catalogSchemaList = listOf("a"),
            )
            assertFalse(result.preselectWritten)
            assertTrue(File(dir, "default.custom.yaml").readText().contains("- schema: keep"))
            assertEquals(".backup-20261209-000000", SchemeHistoryStore.read(dir).single().backupName)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun finish_preselectFallsBackToCatalogThenAllSchemas() {
        val dir = Files.createTempDirectory("finish-fallback").toFile()
        try {
            File(dir, "x.schema.yaml").writeText("schema:\n  schema_id: x\n")
            File(dir, "y.schema.yaml").writeText("schema:\n  schema_id: y\n")
            val result = SchemeToolFinish.finish(
                packageDir = dir,
                source = SchemeSource.GitRepo("github", "owner/repo", "main", ""),
                commit = null,
                mode = SyncMode.INCREMENTAL,
                disposition = "DIRECT",
                written = emptyList(),
                added = 0,
                modified = 0,
                deleted = 0,
                bytes = 0,
                failures = emptyList(),
                backupName = null,
                files = emptyList(),
                catalogSchemaList = listOf("x"),
            )
            assertEquals(listOf("x"), result.preselected)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun finish_preselectFallsBackToAllSchemasWhenCatalogEmpty() {
        // S5：补“全部 schema”回落断言——目录只有 x/y 两个 schema、
        // 无 default.yaml、catalogSchemaList 为空 → preselected 为
        // ["x", "y"]（按实现排序口径 existing.sorted())。
        val dir = Files.createTempDirectory("finish-fallback-all").toFile()
        try {
            File(dir, "x.schema.yaml").writeText("schema:\n  schema_id: x\n")
            File(dir, "y.schema.yaml").writeText("schema:\n  schema_id: y\n")
            val result = SchemeToolFinish.finish(
                packageDir = dir,
                source = SchemeSource.GitRepo("github", "owner/repo", "main", ""),
                commit = null,
                mode = SyncMode.INCREMENTAL,
                disposition = "DIRECT",
                written = emptyList(),
                added = 0,
                modified = 0,
                deleted = 0,
                bytes = 0,
                failures = emptyList(),
                backupName = null,
                files = emptyList(),
                catalogSchemaList = emptyList(),
            )
            assertEquals(listOf("x", "y"), result.preselected)
        } finally {
            dir.deleteRecursively()
        }
    }
}
