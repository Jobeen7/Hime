// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.input.stats.InputStats
import com.jobeen.hime.ui.screen.accuracyRating
import com.jobeen.hime.ui.screen.formatAccuracy
import com.jobeen.hime.ui.screen.formatMistouchRate
import com.jobeen.hime.ui.screen.formatSpeed
import com.jobeen.hime.ui.screen.longStatsReport
import com.jobeen.hime.ui.screen.shortStatsReport
import com.jobeen.hime.ui.screen.speedRating
import com.jobeen.hime.ui.screen.stageExpText
import com.jobeen.hime.ui.screen.StatsLabels
import com.jobeen.hime.ui.screen.segmentLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 输入统计屏展示格式化：分段标签、时长、速度、准确率、段位说明、类别分布。 */
class InputStatsFormatTest {

    /** 与 strings.xml 中文串同值的 fixture（改串时两边必须一起改）。 */
    private val zhLabels = StatsLabels(
        periodDay = "今日",
        periodWeek = "本周",
        periodMonth = "本月",
        periodYear = "今年",
        speedUnit = "%1$.0f 字／分钟",
        fullLevel = "已满级",
        rankNames = listOf("炼气期", "筑基期", "金丹期", "元婴期", "化神期"),
        reportTitle = "Hime 输入统计",
        rankLine = "段位：%1${'$'}s Lv.%2${'$'}d · 累计 %3${'$'}d 字",
        totalsLine = "提交 %1${'$'}d 次 · %2${'$'}d 字 · 按键 %3${'$'}d 次",
        avgSpeedLine = "平均速度：%1${'$'}s",
        fastestLine = "最快速度：%1${'$'}s",
        accuracyLine = "准确率（推断值）：%1${'$'}s",
        periodLine = "分段：%1${'$'}s",
        wordLenLine = "词长分布：单字 %1${'$'}s · 双字词 %2${'$'}s · 多字词 %3${'$'}s",
        mistouchLine = "误触率：%1${'$'}s",
        heatLine = "键盘热力：%1${'$'}s",
        heatEmpty = "键盘热力：暂无数据",
        typingSeconds = "%1\$d 秒",
        typingMinutes = "%1\$s 分",
        typingHours = "%1\$s 小时",
        seconds1 = "%1\$s秒",
        sessionToday = "今天 %1\$s",
    )

    @Test
    fun segmentLabels_matchReferenceSegments() {
        assertEquals("今日", segmentLabel(InputStats.Period.DAY, zhLabels))
        assertEquals("本周", segmentLabel(InputStats.Period.WEEK, zhLabels))
        assertEquals("本月", segmentLabel(InputStats.Period.MONTH, zhLabels))
        assertEquals("今年", segmentLabel(InputStats.Period.YEAR, zhLabels))
    }


    @Test
    fun speedAndAccuracy_nullIsEmpty() {
        assertEquals("—", formatSpeed(null, zhLabels))
        assertEquals("123 字／分钟", formatSpeed(123.4, zhLabels))
        assertEquals("—", formatAccuracy(null))
        assertEquals("86%", formatAccuracy(0.856))
    }



    @Test
    fun stageExpText_fiveStagesAndFull() {
        // 炼气期：段内 1000 / 差距 2000（不是图示 0 / 100）。
        assertEquals(
            "1000 / 2000 EXP",
            stageExpText(InputStats.Rank("炼气期", 0, 0.5, 1000L, 2000L), zhLabels),
        )
        // 筑基期：段内＝终身 − 下限（3000 − 2000＝1000），差距 6000。
        assertEquals(
            "1000 / 6000 EXP",
            stageExpText(InputStats.Rank("筑基期", 1, 0.0, 3000L, 8000L), zhLabels),
        )
        assertEquals(
            "已满级",
            stageExpText(InputStats.Rank("化神期", 4, 1.0, 150000L, null), zhLabels),
        )
    }

    @Test
    fun ratings_thresholdsAndZeroStateDefaults() {
        // 2026-10-31 Jobeen 定：评级与段位统一用段位名，无数据为炼气期。
        assertEquals("炼气期", speedRating(null, zhLabels))
        assertEquals("炼气期", accuracyRating(null, zhLabels))
        assertEquals("化神期", speedRating(400.0, zhLabels))
        assertEquals("元婴期", speedRating(300.0, zhLabels))
        assertEquals("金丹期", speedRating(200.0, zhLabels))
        assertEquals("筑基期", speedRating(120.0, zhLabels))
        assertEquals("炼气期", speedRating(60.0, zhLabels))
        assertEquals("炼气期", speedRating(59.9, zhLabels))
        assertEquals("化神期", accuracyRating(0.99, zhLabels))
        assertEquals("元婴期", accuracyRating(0.97, zhLabels))
        assertEquals("金丹期", accuracyRating(0.95, zhLabels))
        assertEquals("筑基期", accuracyRating(0.90, zhLabels))
        assertEquals("炼气期", accuracyRating(0.80, zhLabels))
        assertEquals("炼气期", accuracyRating(0.79, zhLabels))
    }

    @Test
    fun shareReports_shortAndLongContainAggregatesOnly() {
        val rank = InputStats.Rank("炼气期", 0, 0.5, 1000L, 2000L)
        val total = InputStats.Counters(
            commits = 10, chars = 25, keypresses = 40, deletes = 5,
            typingMs = 60000, wordLen1 = 4, wordLen2 = 3, wordLen3 = 2,
            wordLen4plus = 1, corrections = 2,
        )
        val stats = InputStats.PeriodStats(
            total = total, schemes = emptyMap(), hours = List(24) { 0L },
            categories = emptyMap(), avgSpeed = 25.0, accuracy = 25.0 / 30.0,
            heat = mapOf("q" to 6L, "w" to 2L),
        )
        val short = shortStatsReport(rank, stats, 120.0, zhLabels)
        assertTrue(short.contains("炼气期 Lv.1"))
        assertTrue(short.contains("累计 1000 字"))
        assertTrue(short.contains("120 字／分钟"))
        val long = longStatsReport("今日", rank, stats, 120.0, zhLabels)
        assertTrue(long.contains("分段：今日"))
        // 多字词＝三字＋四字以上＝3／10＝30%。
        assertTrue(long.contains("多字词 30%"))
        assertTrue(long.contains("误触率：5.0%"))
        assertTrue(long.contains("键盘热力：q 75%"))
    }

    @Test
    fun mistouchRate_correctionsOverKeypressesAndZeroIsEmpty() {
        assertEquals("—", formatMistouchRate(0L, 0L))
        assertEquals("0.0%", formatMistouchRate(0L, 50L))
        assertEquals("1.0%", formatMistouchRate(1L, 100L))
        assertEquals("33.3%", formatMistouchRate(1L, 3L))
    }
}
