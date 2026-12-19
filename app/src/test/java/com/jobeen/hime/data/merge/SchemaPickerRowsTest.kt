// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class SchemaPickerRowsTest {
    @Test fun isDoublePinyinKindMatchesSplitterPredicate() {
        assertTrue(SchemaPickerRows.isDoublePinyinKind("DoublePinyin"))
        assertTrue(SchemaPickerRows.isDoublePinyinKind("doublepinyin"))
        assertTrue(SchemaPickerRows.isDoublePinyinKind("DOUBLEPINYIN"))
        assertTrue(SchemaPickerRows.isDoublePinyinKind("DoublePinyinX"))
        assertFalse(SchemaPickerRows.isDoublePinyinKind("PinYin"))
        assertFalse(SchemaPickerRows.isDoublePinyinKind("English"))
        assertFalse(SchemaPickerRows.isDoublePinyinKind(""))
    }
    @Test fun filterSelectableSchemesDropsBlankAndDuplicates() {
        val a = com.jobeen.hime.engine.data.EngineMessage.Schema("a", "全拼", "", "", "PinYin")
        val b = com.jobeen.hime.engine.data.EngineMessage.Schema("b", "五笔", "", "", "")
        val aDup = com.jobeen.hime.engine.data.EngineMessage.Schema("a", "全拼·重复", "", "", "PinYin")
        val blank = com.jobeen.hime.engine.data.EngineMessage.Schema("", "无名", "", "", "")
        assertEquals(listOf(a, b), SchemaPickerRows.filterSelectableSchemes(listOf(a, b, aDup, blank)))
        assertEquals(emptyList<com.jobeen.hime.engine.data.EngineMessage.Schema>(), SchemaPickerRows.filterSelectableSchemes(emptyList()))
    }
    @Test fun groupPickerRowsNoShuangpinHasNoHeader() {
        val pinyin = com.jobeen.hime.engine.data.EngineMessage.Schema("pinyin", "全拼", "", "", "PinYin")
        val wubi = com.jobeen.hime.engine.data.EngineMessage.Schema("wubi", "五笔", "", "", "")
        val rows = SchemaPickerRows.buildSchemaPickerRows(listOf(pinyin, wubi))
        assertEquals(listOf(pinyin, wubi), rows.map { it.schema })
        assertTrue(rows.none { it.isGroupHeader || it.isGroupChild })
    }
    @Test fun groupPickerRowsGroupsShuangpinAtFirstPosition() {
        val pinyin = com.jobeen.hime.engine.data.EngineMessage.Schema("pinyin", "全拼", "", "", "PinYin")
        val sp1 = com.jobeen.hime.engine.data.EngineMessage.Schema("ziran", "自然码", "", "", "DoublePinyin")
        val wubi = com.jobeen.hime.engine.data.EngineMessage.Schema("wubi", "五笔", "", "", "")
        val sp2 = com.jobeen.hime.engine.data.EngineMessage.Schema("xiaohe", "小鹤", "", "", "doublepinyin")
        val rows = SchemaPickerRows.buildSchemaPickerRows(listOf(pinyin, sp1, wubi, sp2))
        assertEquals(listOf(pinyin, null, sp1, sp2, wubi), rows.map { it.schema })
        val header = rows[1]
        assertTrue(header.isGroupHeader)
        assertEquals(SchemaPickerRows.Row.GROUP_SHUANGPIN, header.groupKey)
        assertNull(header.schema)
        assertFalse(header.isGroupChild)
        assertTrue(rows[2].isGroupChild)
        assertTrue(rows[3].isGroupChild)
        assertFalse(rows[0].isGroupChild)
        assertFalse(rows[4].isGroupChild)
    }
    @Test fun groupPickerRowsAllShuangpinStartsWithHeader() {
        val sp1 = com.jobeen.hime.engine.data.EngineMessage.Schema("ziran", "自然码", "", "", "DoublePinyin")
        val sp2 = com.jobeen.hime.engine.data.EngineMessage.Schema("xiaohe", "小鹤", "", "", "DoublePinyin")
        val rows = SchemaPickerRows.buildSchemaPickerRows(listOf(sp1, sp2))
        assertEquals(listOf(null, sp1, sp2), rows.map { it.schema })
        assertTrue(rows[0].isGroupHeader)
    }
    @Test fun groupPickerRowsEmptyStaysEmpty() {
        assertEquals(emptyList<SchemaPickerRows.Row>(), SchemaPickerRows.buildSchemaPickerRows(emptyList()))
    }
}
