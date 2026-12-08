// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.scheme.SchemeSelfCheck
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 轻量词库自检：translator.dictionary 与 import_tables 缺词典只提示、不阻塞。 */
class SchemeToolSelfCheckTest {

    private fun pkg(vararg files: Pair<String, String>): File {
        val dir = Files.createTempDirectory("selfcheck").toFile()
        for ((name, text) in files) {
            val f = File(dir, name)
            f.parentFile.mkdirs()
            f.writeText(text)
        }
        return dir
    }

    @Test
    fun check_dictPresentAsDictYaml_noIssue() {
        val dir = pkg(
            "test.schema.yaml" to "schema:\n  schema_id: test\ntranslator:\n  dictionary: mydict\n",
            "mydict.dict.yaml" to "---\nname: mydict\n",
        )
        try {
            assertTrue(SchemeSelfCheck.check(dir).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_dictPresentAsTxt_noIssue() {
        val dir = pkg(
            "test.schema.yaml" to "schema:\n  schema_id: test\ntranslator:\n  dictionary: mydict\n",
            "mydict.txt" to "word\n",
        )
        try {
            assertTrue(SchemeSelfCheck.check(dir).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_dictMissing_issueListed() {
        val dir = pkg(
            "test.schema.yaml" to "schema:\n  schema_id: test\ntranslator:\n  dictionary: gone\n",
        )
        try {
            val issues = SchemeSelfCheck.check(dir)
            assertEquals(listOf("test" to "gone"), issues.map { it.schemaId to it.dictionary })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_importTablesMissing_issueListed() {
        val dir = pkg(
            "test.schema.yaml" to "schema:\n  schema_id: test\ntranslator:\n  dictionary: ok\n  import_tables:\n    - ok\n    - lost\n",
            "ok.dict.yaml" to "---\n",
        )
        try {
            val issues = SchemeSelfCheck.check(dir)
            assertEquals(listOf("test" to "lost"), issues.map { it.schemaId to it.dictionary })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_schemaWithoutTranslator_noIssue() {
        val dir = pkg("plain.schema.yaml" to "schema:\n  schema_id: plain\n")
        try {
            assertTrue(SchemeSelfCheck.check(dir).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun check_subdirSchemaScanned() {
        val dir = pkg(
            "sub/deep.schema.yaml" to "schema:\n  schema_id: deep\ntranslator:\n  dictionary: lost\n",
        )
        try {
            assertEquals(1, SchemeSelfCheck.check(dir).size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
