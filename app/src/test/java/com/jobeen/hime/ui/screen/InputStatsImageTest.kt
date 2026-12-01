package com.jobeen.hime.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 分享图画布高度与热力折行（设计图第 4 步 24b 修复的回归单测）：
 * 只测纯函数，不碰 Android Context/Bitmap。
 */
class InputStatsImageTest {

    @Test
    fun shareImageHeight_coversShot24Content() {
        // shot24 示例数据：7 类别行、4 热力行、1 方案行。
        // 旧固定高 2100 下方案行在 y=2010、隐私注记在 2020 必重叠；
        // 新高度须盖住内容底 2080 + 隐私行 + 底部留白。
        assertEquals(2220, InputStatsImage.shareImageHeight(7, 4, 1))
    }

    @Test
    fun shareImageHeight_neverBelowLegacyHeight() {
        assertEquals(2100, InputStatsImage.shareImageHeight(0, 4, 0))
        assertEquals(2100, InputStatsImage.shareImageHeight(0, 0, 0))
    }

    @Test
    fun wrapHeatRow_keepsEachLineWithinWidth() {
        // 假量尺：每字符 10px；" · " 分隔占 3 字符。
        val measure: (String) -> Float = { it.length * 10f }
        val segments = listOf("q 12%", "w 8%", "e 20%", "r 5%")
        val lines = InputStatsImage.wrapHeatRow(segments, 100f, measure)
        assertTrue(lines.isNotEmpty())
        for (line in lines) {
            assertTrue("行超宽: $line", measure(line) <= 100f)
        }
        // 全部段都在，不丢键。
        assertEquals(segments, lines.flatMap { it.split(" · ") })
    }

    @Test
    fun wrapHeatRow_fittingRowStaysOneLine() {
        val measure: (String) -> Float = { it.length * 10f }
        val lines = InputStatsImage.wrapHeatRow(listOf("q 1%", "w 2%"), 1000f, measure)
        assertEquals(listOf("q 1% · w 2%"), lines)
    }
}
