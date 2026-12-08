// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.FixKind
import com.jobeen.hime.data.scheme.ReportStatus
import com.jobeen.hime.data.scheme.SchemeChecker
import com.jobeen.hime.data.scheme.Severity
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 方案检测：缺 default.yaml、schema_list 缺项/失效项（含 null 字面量）、id 与文件名不一致、子目录 schema、BOM、根定位。 */
class SchemeToolCheckerTest {

    private fun pkg(vararg files: Pair<String, String>): File {
        val dir = Files.createTempDirectory("checker").toFile()
        for ((name, text) in files) {
            val f = File(dir, name)
            f.parentFile.mkdirs()
            f.writeText(text)
        }
        return dir
    }

    private val defaultYaml = "schema_list:\n  - schema: a\n  - schema: b\n"
    private val schemaA = "schema:\n  schema_id: a\n  name: A\n"
    private val schemaB = "schema:\n  schema_id: b\n  name: B\n"

    @Test
    fun check_healthy() {
        val dir = pkg("default.yaml" to defaultYaml, "a.schema.yaml" to schemaA, "b.schema.yaml" to schemaB)
        try {
            val report = SchemeChecker.check(dir)
            assertEquals(ReportStatus.HEALTHY, report.status)
            assertTrue(report.items.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_missingDefaultYaml_createDefaultFix() {
        val dir = pkg("a.schema.yaml" to schemaA, "b.schema.yaml" to schemaB)
        try {
            val report = SchemeChecker.check(dir)
            assertEquals(ReportStatus.REPAIRABLE, report.status)
            val item = report.items.single { it.fix?.kind == FixKind.CREATE_DEFAULT }
            assertEquals(Severity.ERROR, item.severity)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_schemaListMissingEntry_appendFix() {
        val dir = pkg(
            "default.yaml" to "schema_list:\n  - schema: a\n",
            "a.schema.yaml" to schemaA,
            "b.schema.yaml" to schemaB,
        )
        try {
            val report = SchemeChecker.check(dir)
            val fix = report.items.single { it.fix?.kind == FixKind.APPEND_TO_LIST }.fix!!
            assertEquals("b", fix.schemaId)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_schemaListStaleAndNullLiteral_removeFix() {
        val dir = pkg(
            "default.yaml" to "schema_list:\n  - schema: a\n  - schema: ghost\n  - schema: null\n",
            "a.schema.yaml" to schemaA,
        )
        try {
            val report = SchemeChecker.check(dir)
            val removed = report.items
                .filter { it.fix?.kind == FixKind.REMOVE_FROM_LIST }
                .map { it.fix!!.schemaId }
                .toSet()
            assertEquals(setOf("ghost", "null"), removed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_schemaIdMismatchWithFileName_warningNoFix() {
        val dir = pkg(
            "default.yaml" to "schema_list:\n  - schema: other\n",
            "a.schema.yaml" to "schema:\n  schema_id: other\n  name: A\n",
        )
        try {
            val report = SchemeChecker.check(dir)
            val item = report.items.single { it.severity == Severity.WARNING }
            assertEquals(null, item.fix)
            assertEquals(ReportStatus.REPAIRABLE, report.status)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_subdirSchema_warningNoMove() {
        val dir = pkg(
            "default.yaml" to "schema_list:\n  - schema: subbed\n",
            "sub/subbed.schema.yaml" to "schema:\n  schema_id: subbed\n",
        )
        try {
            val report = SchemeChecker.check(dir)
            assertTrue(report.items.any { it.severity == Severity.WARNING && it.fix == null })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_bom_removeBomFix() {
        val dir = Files.createTempDirectory("checker-bom").toFile()
        try {
            File(dir, "default.yaml").writeBytes(
                ("\uFEFF" + defaultYaml).toByteArray(Charsets.UTF_8),
            )
            File(dir, "a.schema.yaml").writeText(schemaA)
            File(dir, "b.schema.yaml").writeText(schemaB)
            val report = SchemeChecker.check(dir)
            assertTrue(report.items.any { it.fix?.kind == FixKind.REMOVE_BOM })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_noRoot_fatalBroken() {
        val dir = pkg("random.txt" to "hello")
        try {
            val report = SchemeChecker.check(dir)
            assertEquals(ReportStatus.BROKEN, report.status)
            assertTrue(report.items.any { it.severity == Severity.FATAL })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_rootFoundUpToThreeLevelsDeep() {
        val dir = pkg(
            "lvl1/lvl2/default.yaml" to defaultYaml,
            "lvl1/lvl2/a.schema.yaml" to schemaA,
            "lvl1/lvl2/b.schema.yaml" to schemaB,
        )
        try {
            assertEquals(ReportStatus.HEALTHY, SchemeChecker.check(dir).status)
        } finally {
            dir.deleteRecursively()
        }
    }
}
