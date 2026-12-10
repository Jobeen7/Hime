// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 守门测试（D 批 M2）：T14/T17/T18 三份 buildLayout 共用
 * [com.jobeen.hime.input.keyboard.key.buildCompactKeyboardLayout]，
 * 差异只在三张数据表——分组数、字母键 id 表、行表（起始下标/键数/行宽）。
 * 本测试钉死三张数据表：每行 id 顺序与行宽，改表即红。
 */
class CompactLayoutSharedBuilderTest {

    private fun rowIds(layout: List<List<KeyDef>>, row: Int): List<String?> =
        layout[row].map { it.id }

    private fun rowWidths(layout: List<List<KeyDef>>, row: Int): List<Float> =
        layout[row].map { it.appearance.percentWidth }

    @Test
    fun t14_rowTables() {
        val layout = T14Keyboard.buildLayout(KeyDef.Appearance.Variant.Accent)
        assertEquals(4, layout.size)
        assertEquals(
            listOf(null, "T14_KEY_1", "T14_KEY_2", "T14_KEY_3", "T14_KEY_4", "T14_DELETE"),
            rowIds(layout, 0),
        )
        assertEquals(
            listOf("T14_KEY_5", "T14_KEY_6", "T14_KEY_7", "T14_KEY_8", "T14_KEY_9", "T14_NEWLINE"),
            rowIds(layout, 1),
        )
        assertEquals(
            listOf("T14_KEY_10", "T14_KEY_11", "T14_KEY_12", "T14_KEY_13", "T14_KEY_14", "T14_ENTER"),
            rowIds(layout, 2),
        )
        assertEquals(
            listOf("T14_LAYOUT_NUMBER", "T14_PERIOD", "T14_SPACE", "T14_SCHEMA"),
            rowIds(layout, 3),
        )
        assertEquals(listOf(0.15f, 0.1675f, 0.1675f, 0.1675f, 0.1675f, 0.18f), rowWidths(layout, 0))
        assertEquals(listOf(0.134f, 0.134f, 0.134f, 0.134f, 0.134f, 0.18f), rowWidths(layout, 1))
    }

    @Test
    fun t17_rowTables() {
        val layout = T17Keyboard.buildLayout(KeyDef.Appearance.Variant.Accent)
        assertEquals(4, layout.size)
        assertEquals(
            listOf(null, "T17_KEY_1", "T17_KEY_2", "T17_KEY_3", "T17_KEY_4", "T17_KEY_5", "T17_KEY_6", "T17_DELETE"),
            rowIds(layout, 0),
        )
        assertEquals(
            listOf("T17_KEY_7", "T17_KEY_8", "T17_KEY_9", "T17_KEY_10", "T17_KEY_11", "T17_KEY_12", "T17_NEWLINE"),
            rowIds(layout, 1),
        )
        assertEquals(
            listOf("T17_KEY_13", "T17_KEY_14", "T17_KEY_15", "T17_KEY_16", "T17_KEY_17", "T17_ENTER"),
            rowIds(layout, 2),
        )
        assertEquals(
            listOf("T17_LAYOUT_NUMBER", "T17_PERIOD", "T17_SPACE", "T17_SCHEMA"),
            rowIds(layout, 3),
        )
        assertEquals(
            listOf(0.15f, 0.11167f, 0.11167f, 0.11167f, 0.11167f, 0.11167f, 0.11167f, 0.18f),
            rowWidths(layout, 0),
        )
    }

    @Test
    fun t18_rowTables() {
        val layout = T18Keyboard.buildLayout(KeyDef.Appearance.Variant.Accent)
        assertEquals(4, layout.size)
        assertEquals(
            listOf(null, "T18_KEY_1", "T18_KEY_2", "T18_KEY_3", "T18_KEY_4", "T18_KEY_5", "T18_DELETE"),
            rowIds(layout, 0),
        )
        assertEquals(
            listOf("T18_KEY_6", "T18_KEY_7", "T18_KEY_8", "T18_KEY_9", "T18_KEY_10", "T18_KEY_11", "T18_NEWLINE"),
            rowIds(layout, 1),
        )
        assertEquals(
            listOf("T18_KEY_12", "T18_KEY_13", "T18_KEY_14", "T18_KEY_15", "T18_KEY_16", "T18_KEY_17", "T18_KEY_18", "T18_ENTER"),
            rowIds(layout, 2),
        )
        assertEquals(
            listOf("T18_LAYOUT_NUMBER", "T18_PERIOD", "T18_SPACE", "T18_SCHEMA"),
            rowIds(layout, 3),
        )
        assertEquals(
            listOf(0.15f, 0.134f, 0.134f, 0.134f, 0.134f, 0.134f, 0.18f),
            rowWidths(layout, 0),
        )
        assertEquals(
            listOf(0.09571f, 0.09571f, 0.09571f, 0.09571f, 0.09571f, 0.09571f, 0.09571f, 0.18f),
            rowWidths(layout, 2),
        )
    }
}
