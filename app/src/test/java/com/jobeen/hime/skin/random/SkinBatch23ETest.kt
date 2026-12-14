// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.random

import com.jobeen.hime.data.keyboard.theme.MonetMapping
import com.jobeen.hime.data.keyboard.theme.MonetRole
import com.jobeen.hime.data.keyboard.theme.MonetSystemColors
import com.jobeen.hime.skin.library.ThemeRotation
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤第二三批 E 组：随机生成主题／亮暗轮换／Monet 映射。
 * 只测公开行为（生成结果、轮换池语义、映射编解码），不测内部公式细节。
 */
class SkinBatch23ETest {

    @Test
    fun randomTheme_seededIsDeterministicAndScored() {
        val a = RandomThemeGenerator.generateBest(Random(42), preferDark = false)
        val b = RandomThemeGenerator.generateBest(Random(42), preferDark = false)
        assertEquals(a.scheme, b.scheme)
        assertEquals(a.scoreTotal, b.scoreTotal)
        assertFalse(a.isDark)
        assertTrue(a.attempts in 1..RandomThemeGenerator.MAX_ATTEMPTS)
        assertTrue(a.scoreTotal in 0..100)
        // 生成色全部不透明（描边除外，恒透明与内置主题同口径）。
        assertEquals(0xFF, a.scheme.background ushr 24)
        assertEquals(0xFF, a.scheme.keyBackground ushr 24)
        assertEquals(0, a.scheme.keyBorderStroke)
    }

    @Test
    fun randomTheme_preferDarkForcesDarkCandidate() {
        val r = RandomThemeGenerator.generateBest(Random(7), preferDark = true)
        assertTrue(r.isDark)
        // 深色候选底色应为深色（相对亮度低），浅色候选反之。
        assertTrue(RandomThemeGenerator.relativeLuminance(r.scheme.background) < 0.2)
        val light = RandomThemeGenerator.generateBest(Random(7), preferDark = false)
        assertTrue(RandomThemeGenerator.relativeLuminance(light.scheme.background) > 0.5)
    }

    @Test
    fun randomPick_excludesActiveAndHandlesSingle() {
        val ids = listOf("a", "b", "c")
        repeat(20) {
            val picked = RandomThemeGenerator.pickFromLibrary(ids, "a", Random(it))
            assertNotEquals("a", picked)
            assertTrue(picked in ids)
        }
        assertNull(RandomThemeGenerator.pickFromLibrary(listOf("a"), "a", Random(1)))
        assertNull(RandomThemeGenerator.pickFromLibrary(emptyList(), null, Random(1)))
    }

    @Test
    fun rotation_cycleWrapsAndSkipsStaleIds() {
        val ordered = listOf("a", "b", "c")
        var pool = ThemeRotation.Pool(listOf("a", "b", "gone"), index = 0)
        val (p1, first) = ThemeRotation.cycle(pool, ordered)
        assertEquals("b", first)
        pool = p1
        val (_, second) = ThemeRotation.cycle(pool, ordered)
        assertEquals("a", second)
        // 空池轮换无结果，不编造主题。
        assertNull(ThemeRotation.cycle(ThemeRotation.Pool(emptyList(), 0), ordered).second)
    }

    @Test
    fun rotation_toggleRemovalKeepsNeighbourIndex() {
        val ordered = listOf("a", "b", "c")
        var pool = ThemeRotation.Pool(listOf("a", "b", "c"), index = 1)
        // 移除当前项 b：下标落到下一邻居 c（不越界、不回跳到 a）。
        pool = ThemeRotation.toggle(pool, "b", ordered)
        assertEquals(listOf("a", "c"), pool.ids)
        assertEquals("c", ThemeRotation.current(pool, ordered))
        // 再加入 b：当前选中 c 不变。
        pool = ThemeRotation.toggle(pool, "b", ordered)
        assertEquals("c", ThemeRotation.current(pool, ordered))
        // 移除全部：当前为空。
        pool = ThemeRotation.toggle(pool, "a", ordered)
        pool = ThemeRotation.toggle(pool, "b", ordered)
        pool = ThemeRotation.toggle(pool, "c", ordered)
        assertNull(ThemeRotation.current(pool, ordered))
    }

    @Test
    fun monetMapping_encodeDecodeRoundTripAndRejectsUnknown() {
        val mapping = mapOf(
            MonetRole.BACKGROUND to "system_neutral1_100",
            MonetRole.ACCENT_KEY_BACKGROUND to "system_accent1_600",
        )
        val encoded = MonetMapping.encode(mapping)
        assertEquals(mapping, MonetMapping.decode(encoded))
        // 未知角色／非法资源名丢弃，不整表失败。
        val dirty = """{"background":"system_neutral1_100","nope":"system_accent1_600","keyText":"bad name!"}"""
        assertEquals(
            mapOf(MonetRole.BACKGROUND to "system_neutral1_100"),
            MonetMapping.decode(dirty),
        )
        assertTrue(MonetMapping.decode("not json").isEmpty())
        assertTrue(MonetMapping.decode(null).isEmpty())
    }

    @Test
    fun monetSystemColors_sdkGating() {
        val s31 = MonetSystemColors.resourceNames(31)
        assertTrue("system_accent1_600" in s31)
        assertTrue("system_neutral1_900" in s31)
        assertFalse(s31.any { it.startsWith("system_primary_") })
        val s34 = MonetSystemColors.resourceNames(34)
        assertTrue("system_primary_light" in s34)
        assertTrue(s34.size > s31.size)
        assertTrue(MonetSystemColors.resourceNames(30).isEmpty())
    }
}
