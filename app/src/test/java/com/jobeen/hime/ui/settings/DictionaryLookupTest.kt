// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** [DictionaryLookup] 纯文件逻辑单测：流式扫表、`import_tables` 递归、坏行跳过。 */
class DictionaryLookupTest {

    private lateinit var root: File
    private lateinit var dictsDir: File
    private lateinit var importDir: File

    @Before fun setUp() {
        root = Files.createTempDirectory("dict-lookup-test").toFile()
        dictsDir = File(root, "dicts").apply { mkdirs() }
        importDir = File(root, "hime-userdict").apply { mkdirs() }
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    private fun writeMain() {
        File(dictsDir, "wanxiang_lite.dict.yaml").writeText(
            "---\nname: wanxiang_lite\nimport_tables:\n  - cn_dicts/base\n  - en\n...\n你\tni\n好\thao\n你\tni3\n",
            Charsets.UTF_8,
        )
        File(dictsDir, "cn_dicts").apply { mkdirs() }
        File(dictsDir, "cn_dicts/base.dict.yaml").writeText(
            "---\n...\n你\tni\n世界\tshijie\n",
            Charsets.UTF_8,
        )
        File(dictsDir, "en.dict.yaml").writeText("---\n...\nhello\the\n", Charsets.UTF_8)
    }

    @Test fun findMergesCodesAcrossImportedTables() {
        writeMain()
        val hits = DictionaryLookup.find(dictsDir, importDir, "你")
        assertEquals(1, hits.size)
        assertEquals(DictSource.BuiltIn, hits[0].source)
        // 主表 ni/ni3 + base 表 ni，去重后两码。
        assertEquals(listOf("ni", "ni3"), hits[0].codes)
    }

    @Test fun findReturnsEmptyForMissingWord() {
        writeMain()
        assertTrue(DictionaryLookup.find(dictsDir, importDir, "不存在的词").isEmpty())
        assertTrue(DictionaryLookup.find(dictsDir, importDir, "   ").isEmpty())
    }

    @Test fun builtInTablesFollowsImportTablesRecursively() {
        writeMain()
        val tables = DictionaryLookup.builtInTables(dictsDir)
        assertEquals(
            listOf("wanxiang_lite.dict.yaml", "base.dict.yaml", "en.dict.yaml"),
            tables.map { it.name },
        )
    }

    @Test fun importTablesStopsAtHeaderEndAndSkipsBadLines() {
        val file = File(dictsDir, "x.dict.yaml")
        file.writeText(
            "---\nimport_tables:\n  - a\n  - b # 注释\n  坏行\n  - c\n...\n",
            Charsets.UTF_8,
        )
        // 坏行结束列表：c 不应被收录。
        assertEquals(listOf("a", "b"), DictionaryLookup.importTables(file))
    }

    @Test fun codesOnlyReadsBodyAfterHeaderEnd() {
        val file = File(dictsDir, "y.dict.yaml")
        file.writeText("---\n你\tni\n...\n你\tni\n好\thao\n", Charsets.UTF_8)
        // 表头里的「你 ni」不算；正文去重后一码。
        assertEquals(listOf("ni"), DictionaryLookup.codes(file, "你"))
        assertEquals(listOf("hao"), DictionaryLookup.codes(file, "好"))
    }

    @Test fun importedPlainHitHasNoCodes() {
        writeMain()
        File(importDir, "custom.txt").writeText("你好 100\n世界 90\n", Charsets.UTF_8)
        val hits = DictionaryLookup.find(dictsDir, importDir, "你好")
        assertEquals(1, hits.size)
        assertEquals(DictSource.Imported("custom"), hits[0].source)
        // PLAIN 格式无编码列：不编造编码。
        assertTrue(hits[0].codes.isEmpty())
        assertTrue(DictionaryLookup.containsPlain(File(importDir, "custom.txt"), "世界"))
    }

    @Test fun missingMainTableDoesNotCrash() {
        val hits = DictionaryLookup.find(dictsDir, importDir, "你")
        assertTrue(hits.isEmpty())
        assertTrue(DictionaryLookup.builtInTables(dictsDir).isEmpty())
    }
}
