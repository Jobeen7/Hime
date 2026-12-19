// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

/** Shared coordinates for candidate drawing and hit tests; no engine index is rewritten. */
object ExternalCandidateGeometry {
    data class Strip(val start: Float, val end: Float, val buttonLeft: Float?, val buttonRight: Float?) {
        fun hitsButton(x: Float): Boolean = buttonLeft != null && buttonRight != null && x in buttonLeft..buttonRight
        fun contains(x: Float): Boolean = x >= start && x <= end
    }

    fun strip(width: Int, density: Float, leftPad: Float, rightPad: Float, button: Boolean, left: Boolean): Strip {
        val edgeWidth = 32f * density
        val edgeGap = 16f * density
        val availableEnd = (width - rightPad).coerceAtLeast(leftPad)
        if (!button) return Strip(leftPad, availableEnd, null, null)
        return if (left) {
            val right = leftPad + edgeWidth
            Strip((right + edgeGap).coerceAtMost(availableEnd), availableEnd, leftPad, right)
        } else {
            val buttonLeft = availableEnd - edgeWidth
            Strip(leftPad, (buttonLeft - edgeGap).coerceAtLeast(leftPad), buttonLeft, availableEnd)
        }
    }

    /** Bundles are validated too, but the window must remain bounded if state is stale or malformed. */
    fun barHeightDp(panel: ExternalPanelStyle?, defaultDp: Float): Float =
        panel?.collapsedHeightDp?.takeIf { it.isFinite() }?.coerceIn(36f, 56f) ?: defaultDp

    /** Expanded-grid rows use only a vertical-area override, never collapsed strip height. */
    fun expandedMinRowHeightDp(panel: ExternalPanelStyle?): Float? = panel?.vertical?.minRowHeightDp

    fun filledCellWidth(available: Float, count: Int, gap: Float, natural: Float, fill: Boolean): Float {
        if (!fill || count <= 0) return natural
        val share = ((available - gap * (count - 1)) / count).coerceAtLeast(0f)
        return maxOf(natural, share)
    }

    data class Cell(val row: Int, val left: Float, val width: Float, val extraWide: Boolean = false)

    /** Fixed/list modes honor columns; adaptive mode wraps by measured width and long-phrase threshold. */
    fun expanded(
        widths: FloatArray,
        textLengths: IntArray,
        commentLengths: IntArray,
        available: Float,
        mode: String,
        columns: Int,
        gap: Float,
        fullRowTextLength: Int,
    ): List<Cell> {
        if (!available.isFinite() || available <= 0f || widths.isEmpty()) return emptyList()
        val safeGap = gap.takeIf { it.isFinite() }?.coerceIn(0f, available / 4f) ?: 0f
        val result = ArrayList<Cell>(widths.size)
        if (mode != "adaptive") {
            val count = if (mode == "list") 1 else columns.coerceIn(1, 4)
            val width = ((available - safeGap * (count - 1)) / count).coerceAtLeast(0f)
            for (index in widths.indices) result += Cell(index / count, (index % count) * (width + safeGap), width)
            return result
        }
        var row = 0
        var x = 0f
        val threshold = fullRowTextLength.coerceIn(1, 40)
        for (index in widths.indices) {
            val natural = widths[index].takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
            val full = textLengths.getOrElse(index) { 0 } > threshold ||
                commentLengths.getOrElse(index) { 0 } > threshold * 3 || natural > available
            if (full) {
                if (x > 0f) row++
                result += Cell(row, 0f, maxOf(available, natural), natural > available)
                row++
                x = 0f
            } else {
                if (x > 0f && x + natural > available) { row++; x = 0f }
                result += Cell(row, x, natural)
                x += natural + safeGap
            }
        }
        return result
    }
}
