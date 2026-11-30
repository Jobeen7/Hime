// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 取色解析器单测（施工方案 §2.3 第 1/5 条）：
 * 回退链顺序、引用链、环防呆、失败值不入缓存。
 */
class SkinColorResolverTest {

    @Test
    fun parseHex_acceptsAllForms() {
        assertEquals(0xFF112233.toInt(), SkinColorRoles.parseHex("#112233"))
        assertEquals(0x80112233.toInt(), SkinColorRoles.parseHex("#80112233"))
        assertEquals(0xFF112233.toInt(), SkinColorRoles.parseHex("112233"))
        assertEquals(0x80112233.toInt(), SkinColorRoles.parseHex("0x80112233"))
        assertEquals("#FF112233", SkinColorRoles.hexOf(0xFF112233.toInt()))
    }

    @Test
    fun parseHex_rejectsGarbageWithoutThrowing() {
        assertNull(SkinColorRoles.parseHex(null))
        assertNull(SkinColorRoles.parseHex(""))
        assertNull(SkinColorRoles.parseHex("#12345"))
        assertNull(SkinColorRoles.parseHex("#GGGGGG"))
        assertNull(SkinColorRoles.parseHex("not-a-color"))
    }

    @Test
    fun resolve_currentSlotWins() {
        val r = SkinColorResolver(
            mapOf(SkinColorRoles.KEY_BACK to "#FF0000FF"),
            mapOf(SkinColorRoles.KEY_BACK to "#FF00FF00"),
        )
        assertEquals(0xFF0000FF.toInt(), r.resolve(SkinColorRoles.KEY_BACK))
    }

    @Test
    fun resolve_fallsBackToSnapshotTable() {
        val r = SkinColorResolver(
            emptyMap(),
            mapOf(SkinColorRoles.KEY_BACK to "#FF00FF00"),
        )
        assertEquals(0xFF00FF00.toInt(), r.resolve(SkinColorRoles.KEY_BACK))
    }

    @Test
    fun resolve_builtinFallbackChain() {
        // KEY_BACK 未给 → 内置回退 KEY_BACK → BACK；BACK 给 hex。
        val r = SkinColorResolver(mapOf(SkinColorRoles.BACK to "#FF101010"))
        assertEquals(0xFF101010.toInt(), r.resolve(SkinColorRoles.KEY_BACK))
    }

    @Test
    fun resolve_referenceChain() {
        // 值本身是另一个角色键：KEY_BORDER → BORDER → BACK。
        val r = SkinColorResolver(
            mapOf(
                SkinColorRoles.KEY_BORDER to SkinColorRoles.BORDER,
                SkinColorRoles.BORDER to SkinColorRoles.BACK,
                SkinColorRoles.BACK to "#FF202020",
            ),
        )
        assertEquals(0xFF202020.toInt(), r.resolve(SkinColorRoles.KEY_BORDER))
    }

    @Test
    fun resolve_keyItselfIsHex() {
        val r = SkinColorResolver(emptyMap())
        assertEquals(0xFFABCDEF.toInt(), r.resolve("#ABCDEF"))
    }

    @Test
    fun resolve_builtinCycleReturnsNullInsteadOfLooping() {
        // 内置回退含环 KEY_TEXT → CANDIDATE_TEXT → TEXT → KEY_TEXT：
        // 空表时必须返回 null，不能栈溢出。
        val r = SkinColorResolver(emptyMap())
        assertNull(r.resolve(SkinColorRoles.KEY_TEXT))
        assertEquals(0, r.cacheSize())
    }

    @Test
    fun resolve_failedValuesAreNotCached() {
        val r = SkinColorResolver(emptyMap())
        assertNull(r.resolve("no_such_key"))
        assertEquals(0, r.cacheSize())
        // 成功值入缓存；第二次解析仍命中同一值。
        val r2 = SkinColorResolver(mapOf(SkinColorRoles.BACK to "#FF000000"))
        assertEquals(0xFF000000.toInt(), r2.resolve(SkinColorRoles.BACK))
        assertEquals(1, r2.cacheSize())
        assertEquals(0xFF000000.toInt(), r2.resolve(SkinColorRoles.BACK))
    }

    @Test
    fun resolveOr_usesFallbackWhenUnresolved() {
        val r = SkinColorResolver(emptyMap())
        assertEquals(0xFF123456.toInt(), r.resolveOr("no_such_key", 0xFF123456.toInt()))
    }
}
