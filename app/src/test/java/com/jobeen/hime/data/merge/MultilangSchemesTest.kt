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
}
