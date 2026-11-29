package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Test

class SchemeIdMapTest {

    @Test
    fun preset_wanxiang_mapsToBuiltinDefault() {
        assertEquals("wanxiang_lite", SchemeIdMap.resolve("wanxiang"))
    }

    @Test
    fun directBuiltinId_passthrough() {
        assertEquals("wanxiang_t9", SchemeIdMap.resolve("wanxiang_t9"))
        assertEquals("wanxiang_english", SchemeIdMap.resolve("wanxiang_english"))
    }

    @Test
    fun caseAndWhitespace_normalized() {
        assertEquals("wanxiang_lite", SchemeIdMap.resolve("  WANXIANG  "))
        assertEquals("wanxiang_t9", SchemeIdMap.resolve(" WanXiang_T9 "))
    }

    @Test
    fun emptyOrNull_fallsBackToDefault() {
        assertEquals(SchemeIdMap.DEFAULT_ID, SchemeIdMap.resolve(null))
        assertEquals(SchemeIdMap.DEFAULT_ID, SchemeIdMap.resolve(""))
        assertEquals(SchemeIdMap.DEFAULT_ID, SchemeIdMap.resolve("   "))
    }

    @Test
    fun unknown_fallsBackToDefault() {
        assertEquals("wanxiang_lite", SchemeIdMap.resolve("wusong"))
        assertEquals("wanxiang_lite", SchemeIdMap.resolve("nonexistent"))
    }

    @Test
    fun availableSubset_respectsInstalled() {
        val installed = listOf("wanxiang_mixedcode", "wanxiang_t9")
        assertEquals("wanxiang_t9", SchemeIdMap.resolve("wanxiang_t9", installed))
        // wanxiang 映射到的默认不在已装集合时，落空回退用集合首项
        assertEquals("wanxiang_mixedcode", SchemeIdMap.resolve("wanxiang", installed))
        assertEquals("wanxiang_mixedcode", SchemeIdMap.resolve("unknown", installed))
    }
}
