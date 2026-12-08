// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import org.junit.Assert.*
import org.junit.Test
class MultilangSchemesTest {
    @Test fun catalogCoversRequired() {
        for (id in listOf("ja-jaroomaji", "ko-hangul", "wubi86", "wubi98", "cangjie", "zhuyin", "stroke", "western", "fr", "de", "ru", "vi", "jyutping")) {
            assertNotNull("missing $id", MultilangSchemes.find(id))
        }
        assertEquals(13, MultilangSchemes.CATALOG.size)
        assertEquals("kana", MultilangSchemes.layoutHint("ja-jaroomaji"))
        assertEquals("zhuyin", MultilangSchemes.layoutHint("zhuyin"))
        assertEquals("jyutping", MultilangSchemes.layoutHint("jyutping"))
        assertNull(MultilangSchemes.find("nope"))
    }
    @Test fun onlyJyutpingConnected() {
        assertTrue(MultilangSchemes.isConnected("jyutping"))
        assertEquals(listOf("jyutping"), MultilangSchemes.connectedSchemes().map { it.id })
        for (id in listOf("ja-jaroomaji", "ko-hangul", "wubi86", "wubi98", "cangjie", "zhuyin", "stroke", "western", "fr", "de", "ru", "vi", "nope", "")) {
            assertFalse("should not be connected: $id", MultilangSchemes.isConnected(id))
        }
    }
    @Test fun transactionalRollback() {
        val base = setOf("wubi86")
        assertNull(MultilangSchemes.transactionalInstall(base, "ja-jaroomaji", verifyOk = false))
        assertEquals(setOf("wubi86"), base)
        assertEquals(setOf("wubi86", "ja-jaroomaji"), MultilangSchemes.transactionalInstall(base, "ja-jaroomaji", verifyOk = true))
        assertEquals(setOf("wubi86"), MultilangSchemes.uninstall(setOf("wubi86", "ja-jaroomaji"), "ja-jaroomaji"))
        // F04a：粤语拼音同样走事务化安装/卸载。
        assertNull(MultilangSchemes.transactionalInstall(base, "jyutping", verifyOk = false))
        assertEquals(setOf("wubi86", "jyutping"), MultilangSchemes.transactionalInstall(base, "jyutping", verifyOk = true))
        assertEquals(setOf("wubi86"), MultilangSchemes.uninstall(setOf("wubi86", "jyutping"), "jyutping"))
        assertNull(MultilangSchemes.transactionalInstall(base, "nope", verifyOk = true))
    }
    @Test fun schemeForEngineMapsKnownEngines() {
        assertEquals("ja-jaroomaji", MultilangSchemes.schemeForEngine("kana")?.id)
        assertEquals("ko-hangul", MultilangSchemes.schemeForEngine("hangul")?.id)
        assertEquals("western", MultilangSchemes.schemeForEngine("latin")?.id)
        assertEquals("zhuyin", MultilangSchemes.schemeForEngine("zhuyin")?.id)
        // F04a：粤语拼音已收录，路由到本目录方案。
        assertEquals("jyutping", MultilangSchemes.schemeForEngine("jyutping")?.id)
        assertEquals("jyutping", MultilangSchemes.schemeForEngine("jyutping")?.schemaId)
        assertEquals("jyutping.zip", MultilangSchemes.schemeForEngine("jyutping")?.packageFile)
        assertEquals("jyutping", MultilangSchemes.schemeForEngine("jyutping")?.hint)
        // 默认引擎/未收录/空：查无方案即返回 null（调用方仅透传，不回落伪切换）
        assertNull(MultilangSchemes.schemeForEngine("pinyin"))
        assertNull(MultilangSchemes.schemeForEngine(""))
        assertNull(MultilangSchemes.schemeForEngine("unknown"))
    }
    @Test fun schemeForEngineCarriesLayoutHint() {
        assertEquals("kana", MultilangSchemes.schemeForEngine("kana")?.hint)
        assertEquals("european", MultilangSchemes.schemeForEngine("hangul")?.hint)
    }
    // §3.1-8：双拼分组与方案过滤（红：先写测试再实现）。
    @Test fun isDoublePinyinKindMatchesSplitterPredicate() {
        assertTrue(MultilangSchemes.isDoublePinyinKind("DoublePinyin"))
        assertTrue(MultilangSchemes.isDoublePinyinKind("doublepinyin"))
        assertTrue(MultilangSchemes.isDoublePinyinKind("DOUBLEPINYIN"))
        assertTrue(MultilangSchemes.isDoublePinyinKind("DoublePinyinX"))
        assertFalse(MultilangSchemes.isDoublePinyinKind("PinYin"))
        assertFalse(MultilangSchemes.isDoublePinyinKind("English"))
        assertFalse(MultilangSchemes.isDoublePinyinKind(""))
    }
    @Test fun filterSelectableSchemesDropsBlankAndDuplicates() {
        val a = com.jobeen.hime.engine.data.EngineMessage.Schema("a", "全拼", "", "", "PinYin")
        val b = com.jobeen.hime.engine.data.EngineMessage.Schema("b", "五笔", "", "", "")
        val aDup = com.jobeen.hime.engine.data.EngineMessage.Schema("a", "全拼·重复", "", "", "PinYin")
        val blank = com.jobeen.hime.engine.data.EngineMessage.Schema("", "无名", "", "", "")
        assertEquals(listOf(a, b), MultilangSchemes.filterSelectableSchemes(listOf(a, b, aDup, blank)))
        assertEquals(emptyList<com.jobeen.hime.engine.data.EngineMessage.Schema>(), MultilangSchemes.filterSelectableSchemes(emptyList()))
    }
    @Test fun groupPickerRowsNoShuangpinHasNoHeader() {
        val pinyin = com.jobeen.hime.engine.data.EngineMessage.Schema("pinyin", "全拼", "", "", "PinYin")
        val wubi = com.jobeen.hime.engine.data.EngineMessage.Schema("wubi", "五笔", "", "", "")
        val rows = MultilangSchemes.buildSchemaPickerRows(listOf(pinyin, wubi))
        assertEquals(listOf(pinyin, wubi), rows.map { it.schema })
        assertTrue(rows.none { it.isGroupHeader || it.isGroupChild })
    }
    @Test fun groupPickerRowsGroupsShuangpinAtFirstPosition() {
        val pinyin = com.jobeen.hime.engine.data.EngineMessage.Schema("pinyin", "全拼", "", "", "PinYin")
        val sp1 = com.jobeen.hime.engine.data.EngineMessage.Schema("ziran", "自然码", "", "", "DoublePinyin")
        val wubi = com.jobeen.hime.engine.data.EngineMessage.Schema("wubi", "五笔", "", "", "")
        val sp2 = com.jobeen.hime.engine.data.EngineMessage.Schema("xiaohe", "小鹤", "", "", "doublepinyin")
        val rows = MultilangSchemes.buildSchemaPickerRows(listOf(pinyin, sp1, wubi, sp2))
        // 双拼归组到首个双拼位置，组内顺序不变，其余顺序不变
        assertEquals(listOf(pinyin, null, sp1, sp2, wubi), rows.map { it.schema })
        val header = rows[1]
        assertTrue(header.isGroupHeader)
        assertEquals(MultilangSchemes.SchemaPickerRow.GROUP_SHUANGPIN, header.groupKey)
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
        val rows = MultilangSchemes.buildSchemaPickerRows(listOf(sp1, sp2))
        assertEquals(listOf(null, sp1, sp2), rows.map { it.schema })
        assertTrue(rows[0].isGroupHeader)
    }
    @Test fun groupPickerRowsEmptyStaysEmpty() {
        assertEquals(emptyList<MultilangSchemes.SchemaPickerRow>(), MultilangSchemes.buildSchemaPickerRows(emptyList()))
    }
}
