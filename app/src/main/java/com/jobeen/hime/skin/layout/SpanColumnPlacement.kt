// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import kotlin.math.abs

/** Maps absolute column positions to spacers in a row containing only ordinary keys. */
object SpanColumnPlacement {
    data class Span(val width: Float, val fallbackColumn: Int, val normalizedStart: Float?)

    /** [spans] must be ordered from left to right; results retain that order. */
    fun columns(partWidths: List<Float>, spans: List<Span>): List<Int> {
        val widths = partWidths.map { it.takeIf { width -> width.isFinite() && width > 0f } ?: 0f }
        val sum = widths.sum()
        val occupied = spans.sumOf { it.width.toDouble() }.toFloat()
        val scale = if (sum > 0f) ((1f - occupied) / sum).coerceAtLeast(0f) else 0f
        val prefix = mutableListOf(0f)
        widths.forEach { prefix += prefix.last() + it * scale }
        var previousSpansWidth = 0f
        var previousColumn = 0
        return spans.map { span ->
            val start = span.normalizedStart?.takeIf { it.isFinite() && it in 0f..1f }
            val column = if (start != null) {
                val contentBefore = (start - previousSpansWidth).coerceAtLeast(0f)
                prefix.indices.minByOrNull { abs(prefix[it] - contentBefore) } ?: 0
            } else span.fallbackColumn.coerceIn(0, widths.size)
            previousSpansWidth += span.width
            column.coerceIn(previousColumn, widths.size).also { previousColumn = it }
        }
    }
}
