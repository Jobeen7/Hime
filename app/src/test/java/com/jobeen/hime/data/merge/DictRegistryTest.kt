// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** [DictRegistry] 纯文件逻辑单测（不碰 Context/SharedPreferences，见 `removeImported` 等）。 */
class DictRegistryTest {

    private lateinit var root: File
    private lateinit var dictsDir: File
    private lateinit var importDir: File

    @Before fun setUp() {
        root = Files.createTempDirectory("dict-registry-test").toFile()
        dictsDir = File(root, "dicts").apply { mkdirs() }
        importDir = File(root, "hime-userdict").apply { mkdirs() }
    }

    @After fun tearDown() {
        root.deleteRecursively()
    }

    @Test fun builtinsScannedWithEntryCounts() {
        File(dictsDir, "wanxiang_lite.dict.yaml").writeText(
            "---\nname: wanxiang_lite\nversion: \"1\"\n...\n你\tni\n好\thao\n坏行无制表符\n",
            Charsets.UTF_8,
        )
        File(dictsDir, "en.dict.yaml").writeText("---\n...\nhello\the\n", Charsets.UTF_8)
        val entries = DictRegistry.listBuiltins(dictsDir)
        assertEquals(2, entries.size)
        val main = entries.first { it.id == "wanxiang_lite" }
        assertEquals(DictRegistry.Source.BUILTIN, main.source)
        assertTrue(main.enabled)
        assertEquals(3L, main.entryCount)
        assertEquals("en", entries.first { it.id == "en" }.id)
    }

    @Test fun builtinsSkipNonDictFilesAndMissingDir() {
        File(dictsDir, "notes.txt").writeText("x", Charsets.UTF_8)
        assertEquals(0, DictRegistry.listBuiltins(dictsDir).size)
        assertEquals(0, DictRegistry.listBuiltins(File(root, "no-such-dir")).size)
    }

    @Test fun importedPlainCountsNonBlankLines() {
        File(importDir, "wanxiang.txt").writeText("你好 100\n世界 90\n\n", Charsets.UTF_8)
        val entries = DictRegistry.listImported(importDir)
        assertEquals(1, entries.size)
        assertEquals(DictRegistry.Source.IMPORTED, entries[0].source)
        assertEquals(2L, entries[0].entryCount)
    }

    @Test fun userEntriesHaveNoFabricatedCounts() {
        val entries = DictRegistry.listUser(listOf("wanxiang", "wanxiang_lite"))
        assertEquals(2, entries.size)
        assertEquals(DictRegistry.Source.USER, entries[0].source)
        assertNull(entries[0].entryCount)
        assertNull(entries[0].path)
        assertNull(entries[0].lastModifiedMs)
    }

    @Test fun disabledIdsHideEntries() {
        File(dictsDir, "wanxiang_lite.dict.yaml").writeText("---\n...\n你\tni\n", Charsets.UTF_8)
        val entries = DictRegistry.listBuiltins(dictsDir, disabled = setOf("wanxiang_lite"))
        assertEquals(1, entries.size)
        assertFalse(entries[0].enabled)
    }

    @Test fun removeImportedOnlyDeletesTxtAndRejectsTraversal() {
        File(importDir, "custom.txt").writeText("你好 100\n", Charsets.UTF_8)
        assertTrue(DictRegistry.removeImported(importDir, "custom"))
        assertFalse(File(importDir, "custom.txt").exists())
        assertFalse(DictRegistry.removeImported(importDir, "../wanxiang_lite"))
        assertFalse(DictRegistry.removeImported(importDir, "missing"))
        assertFalse(DictRegistry.isSafeId("../x"))
        assertTrue(DictRegistry.isSafeId("wanxiang"))
    }

    @Test fun countDictEntriesStopsAtHeaderEnd() {
        val file = File(dictsDir, "a.dict.yaml")
        file.writeText("---\n...\n", Charsets.UTF_8)
        assertEquals(0L, DictRegistry.countDictEntries(file))
        assertNull(DictRegistry.countDictEntries(File(dictsDir, "missing.dict.yaml")))
    }
}
