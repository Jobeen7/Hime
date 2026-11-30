// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 诚实接线锁：布局简版 YAML/INI 解析后经 LayoutRows 装行落盘并由键盘构建，
 * 登记表三项 READY；复杂三仓格式与 BDS/主题完整格式仍未支持，
 * 存于 LayoutImportHonestTest 其余用例的解析+装行覆盖中。
 */
class LayoutImportHonestTest {

    @Test
    fun yamlSample_readsSimplifiedKeys() {
        val keys = LayoutImport.parseYaml("Q: q\nW: w\n- A: a\n")
        assertEquals(listOf("Q", "W", "A"), keys.map { it.label })
        assertEquals(listOf("q", "w", "a"), keys.map { it.value })
    }

    @Test
    fun iniSample_readsSimplifiedSectionKeys() {
        val keys = LayoutImport.parseIni("[row1]\nQ=q\nW=w\n")
        assertEquals(listOf("row1:Q", "row1:W"), keys.map { it.label })
        assertEquals(listOf("q", "w"), keys.map { it.value })
    }

    @Test
    fun yamlFlowLine_keepsWidthAndRowSuffix() {
        val keys = LayoutImport.parseYaml("- {label: Q, click: q, width: 10, row: 1}\n")
        assertEquals(1, keys.size)
        assertEquals("Q", keys[0].label)
        assertTrue(keys[0].value.contains("w=10"))
        assertTrue(keys[0].value.contains("r=1"))
    }

    @Test
    fun quotesAndInlineComment_stripped() {
        val y = LayoutImport.parseYaml("A: \"a\" # note\n")
        assertEquals("a", y[0].value)
        val i = LayoutImport.parseIni("A=a # note\n")
        assertEquals("a", i[0].value)
    }

    @Test
    fun duplicateLabel_keepsFirst() {
        val keys = LayoutImport.parseYaml("A: a\nA: b\n")
        assertEquals(1, keys.size)
        assertEquals("a", keys[0].value)
    }

    @Test
    fun emptyOrIllegal_returnsEmptyNoException() {
        assertTrue(LayoutImport.parseYaml("").isEmpty())
        assertTrue(LayoutImport.parseIni("").isEmpty())
        assertTrue(LayoutImport.parseYaml("# only comment\nbadline\n").isEmpty())
        assertTrue(LayoutImport.parseIni("badline without equals\n").isEmpty())
    }

    @Test
    fun ini_respectsMaxKeys() {
        val text = (1..100).joinToString("\n") { "K$it=v$it" }
        assertEquals(LayoutImport.MAX_KEYS, LayoutImport.parseIni(text).size)
    }

    @Test
    fun registryLayoutEntries_ready() {
        val ids = listOf("layout_yaml_import", "layout_ini_import", "layout_converter")
        for (id in ids) {
            assertEquals(
                id,
                FeatureRegistry.Status.READY,
                FeatureRegistry.entries.first { it.id == id }.status
            )
        }
    }
}
