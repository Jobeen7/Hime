// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.FixKind
import com.jobeen.hime.data.scheme.HealthFix
import com.jobeen.hime.data.scheme.SchemeRepair
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检测修复：default.yaml 生成、schema_list 行级改写（保缩进/换行/注释）、合并同文件修复、备份+原子写。 */
class SchemeToolRepairTest {

    @Test
    fun buildDefaultYaml_listsAllSchemas() {
        val text = SchemeRepair.buildDefaultYaml(listOf("a", "b"))
        assertEquals("schema_list:\n  - schema: a\n  - schema: b\n", text)
    }

    @Test
    fun patchSchemaList_addPreservesIndentAndComments() {
        val before = "# header\nschema_list:\n  - schema: a # keep\n"
        val after = SchemeRepair.patchSchemaList(before, add = listOf("b"), remove = emptyList())
        assertEquals("# header\nschema_list:\n  - schema: a # keep\n  - schema: b\n", after)
    }

    @Test
    fun patchSchemaList_removeStaleAndNullLiteral() {
        val before = "schema_list:\n  - schema: a\n  - schema: ghost\n  - schema: null\n"
        val after = SchemeRepair.patchSchemaList(before, add = emptyList(), remove = listOf("ghost", "null"))
        assertEquals("schema_list:\n  - schema: a\n", after)
    }

    @Test
    fun patchSchemaList_preservesCrlf() {
        val before = "schema_list:\r\n  - schema: a\r\n"
        val after = SchemeRepair.patchSchemaList(before, add = listOf("b"), remove = emptyList())
        assertEquals("schema_list:\r\n  - schema: a\r\n  - schema: b\r\n", after)
    }

    @Test
    fun patchSchemaList_noListSection_appendsSection() {
        val after = SchemeRepair.patchSchemaList("patch:\n  x: 1\n", add = listOf("a"), remove = emptyList())
        assertTrue(after.contains("schema_list:\n  - schema: a\n"))
    }

    @Test
    fun plan_mergesSameFileFixes() {
        val root = Files.createTempDirectory("repair-plan").toFile()
        try {
            File(root, "default.yaml").writeText("schema_list:\n  - schema: a\n  - schema: ghost\n")
            val plan = SchemeRepair.plan(
                root,
                listOf(
                    HealthFix(FixKind.APPEND_TO_LIST, "default.yaml", "b", ""),
                    HealthFix(FixKind.REMOVE_FROM_LIST, "default.yaml", "ghost", ""),
                ),
            )
            assertEquals(1, plan.changes.size)
            assertEquals(
                "schema_list:\n  - schema: a\n  - schema: b\n",
                plan.changes.single().newText,
            )
            assertFalse(plan.isEmpty)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun apply_nonCreateBacksUpFirstAndWritesAtomically() {
        val root = Files.createTempDirectory("repair-apply").toFile()
        try {
            File(root, "default.yaml").writeText("schema_list:\n  - schema: a\n")
            File(root, "a.schema.yaml").writeText("schema:\n  schema_id: a\n")
            val plan = SchemeRepair.plan(
                root,
                listOf(HealthFix(FixKind.APPEND_TO_LIST, "default.yaml", "a", "")),
            )
            // append "a" 已存在时 plan 为空：改用真正缺项的 b。
            assertTrue(plan.isEmpty)
            val plan2 = SchemeRepair.plan(
                root,
                listOf(HealthFix(FixKind.APPEND_TO_LIST, "default.yaml", "b", "")),
            )
            val result = SchemeRepair.apply(root, plan2)
            assertEquals(listOf("default.yaml"), result.written)
            assertTrue(result.failures.isEmpty())
            assertTrue(result.backupDir != null)
            assertEquals("schema_list:\n  - schema: a\n  - schema: b\n", File(root, "default.yaml").readText())
            assertEquals("schema_list:\n  - schema: a\n", File(result.backupDir!!, "default.yaml").readText())
            assertFalse(File(root, "default.yaml.tmp").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun apply_createOnlyNeedsNoBackup() {
        val root = Files.createTempDirectory("repair-create").toFile()
        try {
            File(root, "a.schema.yaml").writeText("schema:\n  schema_id: a\n")
            val plan = SchemeRepair.plan(
                root,
                listOf(HealthFix(FixKind.CREATE_DEFAULT, "default.yaml", null, "")),
            )
            val result = SchemeRepair.apply(root, plan)
            assertEquals(listOf("default.yaml"), result.written)
            assertEquals(null, result.backupDir)
            assertTrue(File(root, "default.yaml").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun apply_stripBom() {
        val root = Files.createTempDirectory("repair-bom").toFile()
        try {
            File(root, "default.yaml").writeBytes(
                ("\uFEFFschema_list:\n  - schema: a\n").toByteArray(Charsets.UTF_8),
            )
            val plan = SchemeRepair.plan(
                root,
                listOf(HealthFix(FixKind.REMOVE_BOM, "default.yaml", null, "")),
            )
            val result = SchemeRepair.apply(root, plan)
            assertTrue(result.written.contains("default.yaml"))
            assertFalse(File(root, "default.yaml").readBytes().take(3) == listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        } finally {
            root.deleteRecursively()
        }
    }
}
