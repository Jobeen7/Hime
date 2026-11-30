// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.font

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 字体图标按序补缺单测（F09b）：纯函数核心用假探针测顺序，
 * Android 侧（Typeface/ Paint）只在真机验证，不进 JVM 单测。
 */
class FontFallbackChainTest {

    @Test fun coveredCodePointsAreTwentyFive() {
        assertEquals(25, BundledIconFont.COVERED_CODE_POINTS.size)
        // 22 个汉字（实测 cmap 字形，非推测）。
        for (ch in "全切剪卿厯厵叇复容尾撤清目符编複贴趘返重颜首") {
            assertTrue(ch.toString(), ch.code in BundledIconFont.COVERED_CODE_POINTS)
        }
        assertTrue(0x20 in BundledIconFont.COVERED_CODE_POINTS)
        assertTrue(0xA0 in BundledIconFont.COVERED_CODE_POINTS)
        assertTrue(0xA3 in BundledIconFont.COVERED_CODE_POINTS)
    }

    @Test fun needsIconFontOnlyForCoveredChars() {
        assertTrue(BundledIconFont.needsIconFont("全切"))
        assertTrue(BundledIconFont.needsIconFont("a编b"))
        assertTrue(BundledIconFont.needsIconFont("£100"))
        assertFalse(BundledIconFont.needsIconFont("abc"))
        assertFalse(BundledIconFont.needsIconFont("你好世界"))
        // “键盘”二字不在覆盖集内（键 U+952E、盘 U+76D8 均不在 cmap 中）。
        assertFalse(BundledIconFont.needsIconFont("键盘"))
        assertFalse(BundledIconFont.needsIconFont(""))
        // 代理对字符不误判（覆盖集外的高位字符不触发）。
        assertFalse(BundledIconFont.needsIconFont("\uD83D\uDE00"))
    }

    @Test fun pickFirstWithGlyphFollowsOrder() {
        // 假字体：A 缺字、B 有字、C 有字 -> 取 B（第一个能画全的）。
        val hasGlyph: (String, String) -> Boolean = { font, _ -> font != "A" }
        assertEquals(
            "B",
            BundledIconFont.pickFirstWithGlyph("全切", listOf("A", "B", "C"), hasGlyph),
        )
        // 首个就能画全 -> 取首个。
        assertEquals(
            "A",
            BundledIconFont.pickFirstWithGlyph("全切", listOf("A", "B")) { _, _ -> true },
        )
        // 都缺字 -> null（调用方回主键字体，不以空白示人）。
        assertNull(
            BundledIconFont.pickFirstWithGlyph("全切", listOf("A", "B")) { _, _ -> false },
        )
        // 空文本 -> null；空候选 -> null；探针抛异常按缺字计。
        assertNull(BundledIconFont.pickFirstWithGlyph("", listOf("A")) { _, _ -> true })
        assertNull(BundledIconFont.pickFirstWithGlyph("全切", emptyList()) { _, _ -> true })
        assertNull(
            BundledIconFont.pickFirstWithGlyph("全切", listOf("A")) { _, _ ->
                throw RuntimeException("probe failed")
            },
        )
    }
}
