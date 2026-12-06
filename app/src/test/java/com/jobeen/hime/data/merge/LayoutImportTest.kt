// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutImportTest {

    @Test
    fun parseYaml_simple() {
        val keys = LayoutImport.parseYaml("A: a\nB: b\n")
        assertEquals(2, keys.size)
        assertEquals("A", keys[0].label)
        assertEquals("a", keys[0].value)
    }

    @Test
    fun parseYaml_skipsCommentsAndBadLines() {
        val keys = LayoutImport.parseYaml("# comment\nbadline\nC: c\n")
        assertEquals(1, keys.size)
        assertEquals("c", keys[0].value)
    }

    @Test
    fun parseYaml_invalidLine_noException() {
        val keys = LayoutImport.parseYaml(":::\n: v\nk:\n")
        assertTrue(keys.isEmpty())
    }

    @Test
    fun parseIni_groupsBySection() {
        val keys = LayoutImport.parseIni("[row1]\nA=a\nB=b\n")
        assertEquals(2, keys.size)
        assertEquals("row1:A", keys[0].label)
    }

    @Test
    fun parseIni_noSection_plainLabel() {
        val keys = LayoutImport.parseIni("A=a\n")
        assertEquals("A", keys[0].label)
    }

    @Test
    fun parseYaml_respectsMaxKeys() {
        val text = (1..100).joinToString("\n") { "K$it: v$it" }
        assertEquals(LayoutImport.MAX_KEYS, LayoutImport.parseYaml(text).size)
    }

    @Test
    fun parseYaml_overMaxBytes_returnsEmpty() {
        // P3-9：与 parseTree 同口径，超 MAX_YAML_BYTES 即拒，不解析。
        val text = "A: " + "x".repeat(LayoutImport.MAX_YAML_BYTES)
        assertTrue(LayoutImport.parseYaml(text).isEmpty())
    }

    @Test
    fun parseYaml_blockScalar_joinsIndentedLines() {
        // w5-bangbang G4-P3-3：块标量分支（parseMap 内 peek()!! 处）的行为锁定。
        val keys = LayoutImport.parseYaml("key: |\n  hello world\n  second line\n")
        assertEquals(1, keys.size)
        assertEquals("key", keys[0].label)
        assertEquals("hello world second line", keys[0].value)
    }

    @Test
    fun parseYaml_dashMapContinuationLines_parseAsOneMap() {
        // w5-bangbang G4-P3-3：dash 项后缩进续行（parseList 内层 peek()!! 处）的行为锁定。
        val keys = LayoutImport.parseYaml("- A: a\n  B: b\n")
        assertEquals(2, keys.size)
        assertEquals("A", keys[0].label)
        assertEquals("a", keys[0].value)
        assertEquals("B", keys[1].label)
        assertEquals("b", keys[1].value)
    }

    @Test
    fun parseIni_overMaxBytes_returnsEmpty() {
        val text = "A=" + "x".repeat(LayoutImport.MAX_YAML_BYTES)
        assertTrue(LayoutImport.parseIni(text).isEmpty())
    }
}
