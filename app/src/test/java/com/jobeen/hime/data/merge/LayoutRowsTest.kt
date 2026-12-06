// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 布局装行：行号/宽、兜底分行、空。 */
class LayoutRowsTest {

    @Test fun fallbackChunkedTen() {
        val keys = (1..25).map { LayoutImport.KeyDef("k$it", "a") }
        val rows = LayoutRows.build(keys)
        assertEquals(3, rows.size)
        assertEquals(10, rows[0].size)
        assertEquals(10, rows[1].size)
        assertEquals(5, rows[2].size)
    }

    @Test fun explicitRowAndWidth() {
        val rows = LayoutRows.build(
            listOf(
                LayoutImport.KeyDef("K", "q;w=2.0;r=1"),
                LayoutImport.KeyDef("A", "a;r=0"),
                LayoutImport.KeyDef("B", "b;r=0"),
            ),
        )
        assertEquals(2, rows.size)
        assertEquals(listOf("A", "B"), rows[0].map { it.label })
        assertEquals(1, rows[1].size)
        assertEquals(2.0, rows[1][0].width, 0.001)
    }

    @Test fun explicitRowsOutOfOrderSortedByRowNumber() {
        // w5-bangbang G4-P3-3：显式行乱序输入仍按行号升序成行（groupBy 行的空安全改动处）。
        val rows = LayoutRows.build(
            listOf(
                LayoutImport.KeyDef("C", "c;r=2"),
                LayoutImport.KeyDef("A", "a;r=0"),
                LayoutImport.KeyDef("B", "b;r=1"),
            ),
        )
        assertEquals(3, rows.size)
        assertEquals(listOf("A"), rows[0].map { it.label })
        assertEquals(listOf("B"), rows[1].map { it.label })
        assertEquals(listOf("C"), rows[2].map { it.label })
    }

    @Test fun emptyAndBlankDropped() {
        assertTrue(LayoutRows.build(emptyList()).isEmpty())
        assertTrue(
            LayoutRows.build(listOf(LayoutImport.KeyDef("", "a"), LayoutImport.KeyDef("X", ""))).isEmpty(),
        )
    }

    @Test fun yamlRoundTripThroughRows() {
        val keys = LayoutImport.parseYaml("- {label: Q, click: q, width: 10, row: 1}")
        val rows = LayoutRows.build(keys)
        assertEquals(1, rows.size)
        assertEquals("q", rows[0][0].text)
    }

    @Test fun registryLayoutReady() {
        for (id in listOf("layout_yaml_import", "layout_ini_import", "layout_converter", "fuzzy_sound")) {
            val e = FeatureRegistry.entries.first { it.id == id }
            assertEquals(FeatureRegistry.Status.READY, e.status)
        }
        assertFalse(FeatureRegistry.entries.any { it.id == "nope" })
    }
}
