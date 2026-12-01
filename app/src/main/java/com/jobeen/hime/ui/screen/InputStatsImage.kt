package com.jobeen.hime.ui.screen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.jobeen.hime.R
import com.jobeen.hime.input.stats.InputStats
import java.io.File
import java.io.FileOutputStream

/**
 * 输入统计分享图（2026-10-29 item-1 C）：Canvas 手绘摘要位图，
 * 经 FileProvider 分享；图上只有聚合数字（段位、提交、字数、
 * 速度、准确率、类别热力、键盘热力），绝无输入内容。
 *
 * 2026-12-02 修复（设计图第 4 步）：旧版画布固定 2100px、
 * 隐私注记固定画在 HEIGHT-80=2020，而内容流会超过 2100
 *（shot24 示例数据下方案行在 y=2010），两行 10px 间距必重叠；
 * 键盘热力行 joinToString 不测宽，超 1000px 必在右缘截断。
 * 现改为：画布高度按内容动态算（[shareImageHeight]，不低于
 * 2100），隐私注记跟在内容流后画；热力行按实测宽折行
 *（[wrapHeatRow]），右缘不超过 WIDTH-80。
 */
object InputStatsImage {

    private const val WIDTH = 1080
    private const val HEIGHT = 2100

    /** 内容左右边距：文字左起 80，右缘不超过 WIDTH-80。 */
    private const val MARGIN = 80f

    /**
     * 按内容行数算分享图画布高度（纯函数，可单测）：
     * 与 [renderToFile] 的绘制步进逐行对应——标题/周期/段位/
     * 条形/三行数字/类别标题/每类 100px/热力标题/每热力行 70px/
     * 方案标题/每方案行 70px，隐私注记在内容底 +60，底部再留 80。
     * 内容少时不低于旧固定高 [HEIGHT]，不改小图尺寸。
     */
    internal fun shareImageHeight(categoryLines: Int, heatLines: Int, schemeLines: Int): Int {
        var y = 120f
        y += 80f // 周期
        y += 110f // 段位
        y += 70f // 条形顶
        y += 100f // 合计
        y += 70f // 平均速度
        y += 70f // 准确率
        y += 110f // 类别标题
        y += 80f // 首类行
        y += 100f * categoryLines
        y += 30f
        y += 80f // 热力标题
        y += 70f * heatLines
        y += 30f
        y += 80f // 方案标题
        y += 70f * schemeLines
        val privacyBaseline = y + 60f
        return maxOf(HEIGHT, (privacyBaseline + 80f).toInt())
    }

    /**
     * 热力行折行（纯函数，可单测）：[segments] 为每键一段
     *（如 "q 12%"），用 " · " 连接贪心装行，每行实测宽
     *（[measure]）不超过 [maxWidth]；单段本身超宽时独占一行
     *（段内不再切分，键名 + 百分比无处可断）。
     */
    internal fun wrapHeatRow(
        segments: List<String>,
        maxWidth: Float,
        measure: (String) -> Float,
    ): List<String> {
        val lines = ArrayList<String>()
        var current = ""
        for (segment in segments) {
            val candidate = if (current.isEmpty()) segment else "$current · $segment"
            if (current.isNotEmpty() && measure(candidate) > maxWidth) {
                lines.add(current)
                current = segment
            } else {
                current = candidate
            }
        }
        if (current.isNotEmpty()) lines.add(current)
        return lines
    }

    fun renderToFile(
        context: Context,
        period: InputStats.Period,
        stats: InputStats.PeriodStats,
        rank: InputStats.Rank,
    ): File? = runCatching {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 64f
            isFakeBoldText = true
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 44f
        }
        val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 34f
        }
        val barBgPaint = Paint().apply { color = Color.LTGRAY }
        val barPaint = Paint().apply { color = Color.rgb(46, 125, 50) }
        // 先算行数再建画布：类别只画 n>0 的行；热力行按实测宽折行。
        val max = stats.categories.values.maxOrNull() ?: 0L
        val categoryLines = if (max > 0L) {
            InputStats.Category.entries.count { (stats.categories[it.name] ?: 0L) > 0L }
        } else {
            0
        }
        val heatTotal = stats.heat.values.sum()
        val wrappedHeatLines = InputStats.HEAT_GRID.flatMap { rowKeys ->
            val segments = rowKeys.map { key ->
                val n = stats.heat[key] ?: 0L
                val pct = if (heatTotal > 0L) "%.0f%%".format(n * 100.0 / heatTotal) else "0%"
                "$key $pct"
            }
            wrapHeatRow(segments, WIDTH - 2 * MARGIN, textPaint::measureText)
        }
        val height = shareImageHeight(categoryLines, wrappedHeatLines.size, stats.schemes.size)
        val bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        var y = 120f
        canvas.drawText(context.getString(R.string.input_stats_title), 80f, y, titlePaint)
        y += 80f
        val periodLabel = when (period) {
            InputStats.Period.DAY -> context.getString(R.string.stats_img_period_day)
            InputStats.Period.WEEK -> context.getString(R.string.stats_img_period_week)
            InputStats.Period.MONTH -> context.getString(R.string.stats_img_period_month)
            InputStats.Period.YEAR -> context.getString(R.string.stats_img_period_year)
        }
        canvas.drawText(periodLabel, 80f, y, textPaint)
        y += 110f
        canvas.drawText(context.getString(R.string.stats_img_rank, rank.name, rank.xp), 80f, y, textPaint)
        y += 70f
        canvas.drawRect(RectF(80f, y, WIDTH - 80f, y + 24f), barBgPaint)
        canvas.drawRect(
            RectF(80f, y, 80f + (WIDTH - 160f) * rank.progress.toFloat(), y + 24f),
            barPaint,
        )
        y += 100f
        val t = stats.total
        canvas.drawText(context.getString(R.string.stats_img_totals, t.commits, t.chars, t.keypresses), 80f, y, textPaint)
        y += 70f
        canvas.drawText(
            context.getString(R.string.stats_img_avg_speed, stats.avgSpeed?.let { context.getString(R.string.stats_speed_format, it) } ?: "—"),
            80f, y, textPaint,
        )
        y += 70f
        canvas.drawText(
            context.getString(R.string.stats_img_accuracy, stats.accuracy?.let { "%.1f%%".format(it * 100) } ?: "—"),
            80f, y, textPaint,
        )
        y += 110f
        canvas.drawText(context.getString(R.string.stats_img_category_heat), 80f, y, titlePaint)
        y += 80f
        if (max > 0L) {
            for (cat in InputStats.Category.entries) {
                val n = stats.categories[cat.name] ?: 0L
                if (n <= 0L) continue
                canvas.drawText("${cat.label} $n", 80f, y, textPaint)
                y += 20f
                canvas.drawRect(RectF(80f, y, WIDTH - 80f, y + 28f), barBgPaint)
                canvas.drawRect(
                    RectF(80f, y, 80f + (WIDTH - 160f) * n.toFloat() / max.toFloat(), y + 28f),
                    barPaint,
                )
                y += 80f
            }
        }
        y += 30f
        canvas.drawText(context.getString(R.string.stats_keyboard_heat), 80f, y, titlePaint)
        y += 80f
        for (line in wrappedHeatLines) {
            canvas.drawText(line, 80f, y, textPaint)
            y += 70f
        }
        y += 30f
        canvas.drawText(context.getString(R.string.stats_img_by_scheme), 80f, y, titlePaint)
        y += 80f
        for ((id, c) in stats.schemes) {
            canvas.drawText(
                context.getString(R.string.stats_img_scheme_line, id.ifBlank { context.getString(R.string.stats_unknown_scheme) }, c.commits, c.chars),
                80f, y, textPaint,
            )
            y += 70f
        }
        // 隐私注记跟在内容流后（旧版固定 HEIGHT-80 会与方案行重叠）。
        canvas.drawText(
            context.getString(R.string.stats_img_privacy),
            80f, y + 60f, smallPaint,
        )
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "input-stats.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        file
    }.getOrNull()
}
