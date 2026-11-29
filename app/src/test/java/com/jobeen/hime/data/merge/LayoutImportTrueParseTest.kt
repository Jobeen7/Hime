// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A2 真解析锁：锚点/别名/嵌套/样例往返（登记表仍 OFFLINE，
 * 避免与 #101 方案/登记收口冲突，待串行合入后再翻登记）。
 */
class LayoutImportTrueParseTest {

    @Test
    fun scalarAnchorAlias_resolves() {
        val yaml = "base: &b q\nkey: *b\n"
        val keys = LayoutImport.parseYaml(yaml)
        // base 与 key 均解析为 q，重复标签去重保留首个
        assertEquals(2, keys.size)
        assertEquals("base", keys[0].label)
        assertEquals("q", keys[0].value)
        assertEquals("key", keys[1].label)
        assertEquals("q", keys[1].value)
    }

    @Test
    fun mapAnchorAlias_deepCopies() {
        val yaml = "base: &base\n  label: Q\n  click: q\ncopy: *base\n"
        val keys = LayoutImport.parseYaml(yaml)
        // base 为键描述 map（Q->q），copy 为别名拷贝亦 Q->q
        // 展平后标签重复保留首个，故至少含 Q->q
        assertTrue(keys.any { it.label == "Q" && it.value == "q" })
    }

    @Test
    fun nestedMap_flattensWithColon() {
        val yaml = "row:\n  A: a\n  B: b\n"
        val keys = LayoutImport.parseYaml(yaml)
        assertEquals(2, keys.size)
        assertEquals("row:A", keys[0].label)
        assertEquals("a", keys[0].value)
        assertEquals("row:B", keys[1].label)
    }

    @Test
    fun flowMapAndList_parses() {
        val keys = LayoutImport.parseYaml("keys: [A, B]\nmeta: {label: Q, click: q}\n")
        assertTrue(keys.any { it.label == "keys" || it.label.startsWith("keys:") })
        assertTrue(keys.any { it.label == "Q" && it.value == "q" })
    }

    @Test
    fun blockSequence_itemsFlatten() {
        val keys = LayoutImport.parseYaml("- A: a\n- B: b\n")
        assertEquals(2, keys.size)
        assertEquals("A", keys[0].label)
        assertEquals("a", keys[0].value)
    }

    @Test
    fun unknownAlias_skippedNoException() {
        val keys = LayoutImport.parseYaml("key: *missing\nA: a\n")
        assertEquals(1, keys.size)
        assertEquals("A", keys[0].label)
    }

    @Test
    fun sampleRoundTrip_noLoss() {
        val samples = listOf(
            "A: a\nB: b\n",
            "- {label: Q, click: q, width: 10, row: 1}\n",
            "row:\n  A: a\n  B: b\n",
            "base: &b q\nkey: *b\n",
        )
        for (sample in samples) {
            val once = LayoutImport.parseYaml(sample)
            val twice = LayoutImport.roundTripYaml(once)
            assertEquals("roundTrip:$sample", once.map { "${it.label}=${it.value}" }, twice.map { "${it.label}=${it.value}" })
        }
    }

    @Test
    fun honestBounds_preserved() {
        // 非法行与超限行为不回归
        val many = (1..100).joinToString("\n") { "K$it: v$it" }
        assertEquals(LayoutImport.MAX_KEYS, LayoutImport.parseYaml(many).size)
        assertTrue(LayoutImport.parseYaml(":::\n: v\nk:\n").isEmpty())
        assertTrue(LayoutImport.parseIni("A=a\n[sec]\nB=b\n").any { it.label == "sec:B" })
    }
}
