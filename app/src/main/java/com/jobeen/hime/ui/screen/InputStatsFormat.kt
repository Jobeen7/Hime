// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import com.jobeen.hime.input.stats.InputStats

/**
 * 输入统计屏的纯展示格式化（无 Android 依赖，可单测）。
 *
 * 空态一律显示“—”：typingMs 为 0 不等于“0 分钟”（慢速输入的间隙
 * 若都超过 5 秒则不计入打字时长），速度／准确率无数据时为 null，
 * 误触率＝误触修正数 ÷ 按键总数，0 按键时为“—”。
 *
 * 文案口径（第七遍 G3-P2-4）：本文件不直存中文——全部展示文案经
 * [StatsLabels] 注入（运行时由 [statsLabels] 从 strings.xml 解析，
 * 单测用与 strings.xml 同值的中文 fixture）；五阶段位名是 Lee 已定
 * 段位名（炼气／筑基／金丹／元婴／化神），英文版保持中文不动。
 */

/**
 * 统计页展示文案束（注入式标签，与 PerfPanelLabels 同款）：
 * 运行时由组合期的 [statsLabels] 从 strings.xml 解析；
 * 纯函数缺省值不存在——调用方必须传入（单测用中文 fixture）。
 */
data class StatsLabels(
    val periodDay: String,
    val periodWeek: String,
    val periodMonth: String,
    val periodYear: String,
    /** 速度单位模板：%1$.0f 取整（字/分钟）。 */
    val speedUnit: String,
    /** 已满级文案。 */
    val fullLevel: String,
    /** 五阶段位名（按 [InputStats.Rank.level] 下标取；Lee 已定中文名，各语言同值）。 */
    val rankNames: List<String>,
    val reportTitle: String,
    /** 段位行模板：%1$s 段位名，%2$d 段位等级，%3$d 累计字数。 */
    val rankLine: String,
    /** 合计行模板：%1$d 提交次数，%2$d 字数，%3$d 按键次数。 */
    val totalsLine: String,
    /** 平均速度行模板：%1$s 速度文案。 */
    val avgSpeedLine: String,
    /** 最快速度行模板：%1$s 速度文案。 */
    val fastestLine: String,
    /** 准确率行模板：%1$s 准确率推断值文案。 */
    val accuracyLine: String,
    /** 分段行模板：%1$s 分段标签。 */
    val periodLine: String,
    /** 词长分布行模板：%1$s 单字占比，%2$s 双字词占比，%3$s 多字词占比。 */
    val wordLenLine: String,
    /** 误触率行模板：%1$s 误触率文案。 */
    val mistouchLine: String,
    /** 键盘热力行模板：%1$s 前 5 键热力串。 */
    val heatLine: String,
    /** 键盘热力空态。 */
    val heatEmpty: String,
)

/** 分段标签：WEEK 沿用滚动 7 天聚合，仅标签按参考写作“本周”。 */
fun segmentLabel(period: InputStats.Period, labels: StatsLabels): String = when (period) {
    InputStats.Period.DAY -> labels.periodDay
    InputStats.Period.WEEK -> labels.periodWeek
    InputStats.Period.MONTH -> labels.periodMonth
    InputStats.Period.YEAR -> labels.periodYear
}

/** 速度：null → “—”，否则取整（字/分钟）。 */
fun formatSpeed(speed: Double?, labels: StatsLabels): String =
    speed?.let { String.format(labels.speedUnit, it) } ?: "—"

/** 准确率：null → “—”，否则取整百分比。 */
fun formatAccuracy(accuracy: Double?): String =
    accuracy?.let { "%.0f%%".format(it * 100) } ?: "—"

/**
 * 误触率：误触修正数 ÷ 按键总数，保留 1 位小数；0 按键 → “—”。
 * 不用 1−准确率或删字数／按键数冒充（删除不一定都是误触修正）。
 */
fun formatMistouchRate(corrections: Long, keypresses: Long): String {
    if (keypresses <= 0L) return "—"
    return "%.1f%%".format(corrections * 100.0 / keypresses)
}

/**
 * 段位内 EXP 条文案：当前段位已获字数 ／ 到下一段位差距；
 * 已满级（化神期顶）显“已满级”。分母取五阶阈值差距（新鲜用户
 * 炼气期为 0 / 2000），不是图示的 0 / 100——图示分母无 Hime
 * 对应物，交回等否决。
 */
fun stageExpText(rank: InputStats.Rank, labels: StatsLabels): String {
    val next = rank.nextThreshold ?: return labels.fullLevel
    val cur = InputStats.stageFloor(rank.level)
    return "${rank.xp - cur} / ${next - cur} EXP"
}

/**
 * 迅速评级（全局最快速度驱动；与段位统一用段位名，2026-10-31 Jobeen 定）。
 * 阈值（字/分钟）：化神≥400、元婴≥300、金丹≥200、筑基≥120、其余炼气；
 * 无数据为炼气期。
 */
fun speedRating(speed: Double?, labels: StatsLabels): String = when {
    speed == null -> labels.rankNames[0]
    speed >= 400.0 -> labels.rankNames[4]
    speed >= 300.0 -> labels.rankNames[3]
    speed >= 200.0 -> labels.rankNames[2]
    speed >= 120.0 -> labels.rankNames[1]
    else -> labels.rankNames[0]
}

/**
 * 精准评级（本年准确率推断值驱动；与段位统一用段位名，2026-10-31 Jobeen 定）。
 * 阈值（推断准确率）：化神≥99%、元婴≥97%、金丹≥95%、筑基≥90%、其余炼气；
 * 无数据为炼气期。
 */
fun accuracyRating(accuracy: Double?, labels: StatsLabels): String = when {
    accuracy == null -> labels.rankNames[0]
    accuracy >= 0.99 -> labels.rankNames[4]
    accuracy >= 0.97 -> labels.rankNames[3]
    accuracy >= 0.95 -> labels.rankNames[2]
    accuracy >= 0.90 -> labels.rankNames[1]
    else -> labels.rankNames[0]
}

/**
 * 短版分享报告：核心数（段位／累计／本期提交／字数／按键／
 * 速度／准确率推断值／最快）。只含聚合数字，不含输入内容。
 */
fun shortStatsReport(
    rank: InputStats.Rank,
    stats: InputStats.PeriodStats,
    fastest: Double?,
    labels: StatsLabels,
): String {
    val t = stats.total
    return buildString {
        appendLine(labels.reportTitle)
        appendLine(String.format(labels.rankLine, rank.name, rank.level + 1, rank.xp))
        appendLine(String.format(labels.totalsLine, t.commits, t.chars, t.keypresses))
        appendLine(String.format(labels.avgSpeedLine, stats.avgSpeed?.let { String.format(labels.speedUnit, it) } ?: "—"))
        appendLine(String.format(labels.fastestLine, fastest?.let { String.format(labels.speedUnit, it) } ?: "—"))
        append(
            String.format(
                labels.accuracyLine,
                stats.accuracy?.let { "%.0f%%".format(it * 100) } ?: "—",
            ),
        )
    }
}

/**
 * 长版分享报告：短版全部内容＋词长三档＋误触率＋键盘热力前 5 键。
 * 只含聚合数字，不含输入内容。
 */
fun longStatsReport(
    periodLabel: String,
    rank: InputStats.Rank,
    stats: InputStats.PeriodStats,
    fastest: Double?,
    labels: StatsLabels,
): String {
    val t = stats.total
    val single = t.wordLen1
    val double = t.wordLen2
    val multi = t.wordLen3 + t.wordLen4plus
    val wlTotal = single + double + multi
    fun pct(n: Long): String =
        if (wlTotal > 0L) "%.0f%%".format(n * 100.0 / wlTotal) else "0%"
    val heatTotal = stats.heat.values.sum()
    val topHeat = stats.heat.entries.sortedByDescending { it.value }.take(5)
    return buildString {
        appendLine(shortStatsReport(rank, stats, fastest, labels))
        appendLine(String.format(labels.periodLine, periodLabel))
        appendLine(String.format(labels.wordLenLine, pct(single), pct(double), pct(multi)))
        appendLine(String.format(labels.mistouchLine, formatMistouchRate(t.corrections, t.keypresses)))
        if (heatTotal > 0L) {
            append(
                String.format(
                    labels.heatLine,
                    topHeat.joinToString(" · ") { (k, n) ->
                        "$k ${"%.0f%%".format(n * 100.0 / heatTotal)}"
                    },
                ),
            )
        } else {
            append(labels.heatEmpty)
        }
    }
}

/** 类别分布：标签＋数量＋占比（总量为 0 时为空表；零项不列出）。 */
data class CategoryShare(
    val label: String,
    val count: Long,
    val percent: Double,
)
