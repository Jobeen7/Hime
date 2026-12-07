// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.util

import java.text.SimpleDateFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FileStamp 展示/导出格式的回归测试（第六遍 w6-g2b C8）：
 * 各处手写格式串收敛到这里后，格式本身由本类守住。
 * 断言只用格式形状＋同一格式串回解析（不依赖默认时区）。
 */
class FileStampTest {

    @Test
    fun patternsAreTheConvergedLiterals() {
        assertEquals("yyyyMMdd-HHmm", FileStamp.EXPORT_PATTERN)
        assertEquals("yyyy-MM-dd HH:mm", FileStamp.DISPLAY_PATTERN)
        assertEquals("yyyy-MM-dd HH:mm:ss", FileStamp.DISPLAY_SECONDS_PATTERN)
        assertEquals("yyyyMMdd-HHmmss", FileStamp.STAMP_PATTERN)
    }

    @Test
    fun exportStamp_shape() {
        assertTrue(FileStamp.exportStamp(0L).matches(Regex("\\d{8}-\\d{4}")))
    }

    @Test
    fun stamp_shape() {
        assertTrue(FileStamp.stamp(0L).matches(Regex("\\d{8}-\\d{6}")))
    }

    @Test
    fun formatDisplay_roundTripsWithSamePattern() {
        val now = System.currentTimeMillis()
        val text = FileStamp.formatDisplay(now, Locale.US)
        assertTrue(text.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")))
        val parsed = SimpleDateFormat(FileStamp.DISPLAY_PATTERN, Locale.US).parse(text)!!.time
        // 分钟精度：回解析与原值相差不到一分钟。
        assertTrue(now - parsed in 0..<60_000L)
    }

    @Test
    fun formatDisplaySeconds_roundTripsWithSamePattern() {
        val now = System.currentTimeMillis()
        val text = FileStamp.formatDisplaySeconds(now, Locale.US)
        assertTrue(text.matches(Regex("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}")))
        val parsed = SimpleDateFormat(FileStamp.DISPLAY_SECONDS_PATTERN, Locale.US).parse(text)!!.time
        assertTrue(now - parsed in 0..<1_000L)
    }

    @Test
    fun formatDisplay_localeIsHonored() {
        // 数字格式串与区域无关时输出相同；区域参数只透传，不改格式。
        val now = System.currentTimeMillis()
        assertEquals(
            FileStamp.formatDisplay(now, Locale.US),
            FileStamp.formatDisplay(now, Locale.CHINA),
        )
    }
}
