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

    @Test fun disabledKeyIsSourceQualified() {
        assertEquals("BUILTIN/wanxiang", DictRegistry.disabledKey(DictRegistry.Source.BUILTIN, "wanxiang"))
        assertEquals("IMPORTED/wanxiang", DictRegistry.disabledKey(DictRegistry.Source.IMPORTED, "wanxiang"))
        assertEquals("USER/wanxiang", DictRegistry.disabledKey(DictRegistry.Source.USER, "wanxiang"))
    }

    @Test fun sameIdAcrossSourcesAreIndependentRows() {
        // D2 回归：同 id 出现在内置 + 导入 + 用户三个来源时是三行（按 (source, id) 区分，不去重丢行）；
        // 只停用其中一行（IMPORTED），其余两行状态不变。
        File(dictsDir, "wanxiang.dict.yaml").writeText("---\n...\n你\tni\n", Charsets.UTF_8)
        File(importDir, "wanxiang.txt").writeText("你好 100\n", Charsets.UTF_8)
        val disabled = setOf(DictRegistry.disabledKey(DictRegistry.Source.IMPORTED, "wanxiang"))
        val entries = DictRegistry.listBuiltins(dictsDir, disabled) +
            DictRegistry.listImported(importDir, disabled) +
            DictRegistry.listUser(listOf("wanxiang"), disabled)
        assertEquals(3, entries.size)
        assertEquals(3, entries.map { it.source to it.id }.distinct().size)
        assertTrue(entries.first { it.source == DictRegistry.Source.BUILTIN }.enabled)
        assertFalse(entries.first { it.source == DictRegistry.Source.IMPORTED }.enabled)
        assertTrue(entries.first { it.source == DictRegistry.Source.USER }.enabled)
    }

    @Test fun qualifiedDisabledKeyDoesNotLeakAcrossSources() {
        // 来源限定 key 只停用本来源同 id 行：BUILTIN 的 key 不影响 IMPORTED，反之亦然；USER 同理。
        File(dictsDir, "wanxiang.dict.yaml").writeText("---\n...\n你\tni\n", Charsets.UTF_8)
        File(importDir, "wanxiang.txt").writeText("你好 100\n", Charsets.UTF_8)
        assertTrue(DictRegistry.listBuiltins(dictsDir, setOf("IMPORTED/wanxiang")).single().enabled)
        assertTrue(DictRegistry.listImported(importDir, setOf("BUILTIN/wanxiang")).single().enabled)
        assertFalse(DictRegistry.listImported(importDir, setOf("IMPORTED/wanxiang")).single().enabled)
        assertFalse(DictRegistry.listBuiltins(dictsDir, setOf("BUILTIN/wanxiang")).single().enabled)
        assertFalse(DictRegistry.listUser(listOf("wanxiang"), setOf("USER/wanxiang")).single().enabled)
        assertTrue(DictRegistry.listUser(listOf("wanxiang"), setOf("IMPORTED/wanxiang")).single().enabled)
    }

    @Test fun bareIdAloneDisablesNothing() {
        // D2 残留收敛：裸 id 不再命中（旧裸 id 由 disabledIds 在读时迁移为
        // 三来源限定 key 并写回）；直接传集合时只有 SOURCE/id 限定 key 才停用。
        File(dictsDir, "wanxiang_lite.dict.yaml").writeText("---\n...\n你\tni\n", Charsets.UTF_8)
        val entries = DictRegistry.listBuiltins(dictsDir, disabled = setOf("wanxiang_lite"))
        assertEquals(1, entries.size)
        assertTrue(entries[0].enabled)
        assertFalse(DictRegistry.listBuiltins(dictsDir, setOf("BUILTIN/wanxiang_lite")).single().enabled)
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
