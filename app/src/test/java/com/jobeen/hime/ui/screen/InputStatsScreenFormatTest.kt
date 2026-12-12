// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

/** 输入统计第 3 项新增格式化（纯函数，可单测；文案经 StatsLabels 注入）。 */
class InputStatsScreenFormatTest {

    private val zhLabels = StatsLabels(
        periodDay = "今日",
        periodWeek = "本周",
        periodMonth = "本月",
        periodYear = "今年",
        speedUnit = "%1$.0f 字／分钟",
        fullLevel = "已满级",
        rankNames = listOf("炼气期", "筑基期", "金丹期", "元婴期", "化神期"),
        reportTitle = "Hime 输入统计",
        rankLine = "段位：%1\$s Lv.%2\$d · 累计 %3\$d 字",
        totalsLine = "提交 %1\$d 次 · %2\$d 字 · 按键 %3\$d 次",
        avgSpeedLine = "平均速度：%1\$s",
        fastestLine = "最快速度：%1\$s",
        accuracyLine = "准确率（推断值）：%1\$s",
        periodLine = "分段：%1\$s",
        wordLenLine = "词长分布：单字 %1\$s · 双字词 %2\$s · 多字词 %3\$s",
        mistouchLine = "误触率：%1\$s",
        heatLine = "键盘热力：%1\$s",
        heatEmpty = "键盘热力：暂无数据",
        typingSeconds = "%1\$d 秒",
        typingMinutes = "%1\$s 分",
        typingHours = "%1\$s 小时",
        seconds1 = "%1\$s秒",
        sessionToday = "今天 %1\$s",
    )

    private fun wallMs(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, hour, minute, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun formatMonthDay_stripsYear() {
        assertEquals("12/10", formatMonthDay("20261210"))
        assertEquals("01/05", formatMonthDay("20260105"))
    }

    @Test
    fun formatSessionTime_todayShowsTodayOtherwiseMonthDay() {
        assertEquals(
            "今天 15:47",
            formatSessionTime(
                wallMs(2026, 12, 10, 15, 47),
                wallMs(2026, 12, 10, 18, 0),
                zhLabels,
            ),
        )
        assertEquals(
            "12/09 15:47",
            formatSessionTime(
                wallMs(2026, 12, 9, 15, 47),
                wallMs(2026, 12, 10, 18, 0),
                zhLabels,
            ),
        )
    }

    @Test
    fun formatSeconds1_oneDecimalOrDash() {
        assertEquals("6.5秒", formatSeconds1(6500L, zhLabels))
        assertEquals("1.0秒", formatSeconds1(1000L, zhLabels))
        assertEquals("—", formatSeconds1(0L, zhLabels))
    }
    @Test
    fun formatTypingMinutes_scalesByMagnitude() {
        assertEquals("—", formatTypingMinutes(0L, zhLabels))
        assertEquals("30 秒", formatTypingMinutes(30_000L, zhLabels))
        assertEquals("9 分", formatTypingMinutes(540_000L, zhLabels))
        assertEquals("1.5 分", formatTypingMinutes(90_000L, zhLabels))
        assertEquals("1.5 小时", formatTypingMinutes(5_400_000L, zhLabels))
    }

    @Test
    fun formatPercent1AndDecimal2_nullIsDash() {
        assertEquals("—", formatPercent1(null))
        assertEquals("85.6%", formatPercent1(0.856))
        assertEquals("—", formatDecimal2(null))
        assertEquals("2.50", formatDecimal2(2.5))
    }
}
