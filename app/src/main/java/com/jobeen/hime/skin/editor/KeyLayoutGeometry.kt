// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.impl.BaseKeyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.layout.SpanColumnPlacement
import kotlin.math.abs

/**
 * 键盘几何共享核心（纯函数，可 JVM 单测）：
 * 与真机 [BaseKeyboard] 完全同一套行链数学——行内键按
 * percentWidth 占比、跨行键（rowSpan>1）按占位格 + bias 定位、
 * 行等高纵向排布。预览与真机不再各算一套。
 *
 * 口径（逐条照抄 BaseKeyboard.init）：
 * - 行内键宽和 inRowSum、覆盖 span 宽和 spanSum；
 *   spanScale = (1 − spanSum) / inRowSum（行内键宽和为 0 时取 1），
 *   行内键宽 × spanScale、占位格取 span 自身宽，行总和恒为 1.0；
 * - 跨行键 bias = 左缘 / (1 − span 宽)，左缘 = 前置 span 宽和 +
 *   前置行内键宽和 × spanScale；
 * - 行高 = 总高 / 行数（纵向链等分）。
 *
 * 行宽和自查：真机以 spanScale 等比吸收超限（行总和恒 1.0、
 * 永不溢出），但超限意味着键被挤压——本函数把每行
 * Σ行内键宽 + Σ覆盖 span 宽 ≠ 1.0 的行记为 [RowIssue]，
 * 预览必须把问题画出来（红字），不许静默画挤压后的键盘。
 * 行和为 0 或出现非有限宽度时该行记为无效，不崩。
 */
object KeyLayoutGeometry {

    /** 单键定位：布局 id + 行 + 列（列是行内原始下标，含跨行键）。 */
    data class KeyPath(val layoutId: String, val row: Int, val column: Int)

    /** 一键的几何矩形（像素）：外框 + 键面内缩后的面框。 */
    data class KeyRect(
        val path: KeyPath,
        val def: KeyDef,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        /** 键面框：外框按键间距内缩（与真机 Drawable 层内缩同口径）。 */
        val faceLeft: Float,
        val faceTop: Float,
        val faceRight: Float,
        val faceBottom: Float,
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /** 行宽和问题：行号（0 起）+ 行内键宽和 + 覆盖 span 宽和。 */
    data class RowIssue(val row: Int, val inRowSum: Float, val spanSum: Float) {
        val sum: Float get() = inRowSum + spanSum
    }

    data class LayoutResult(
        val rects: List<KeyRect>,
        val issues: List<RowIssue>,
        val widthPx: Float,
        val heightPx: Float,
    ) {
        /** 按 (行，列) 取键矩形；无此键返回 null。 */
        fun rectOf(path: KeyPath): KeyRect? = rects.firstOrNull { it.path == path }
    }

    /**
     * @param keyLayout 行/键结构（与 BaseKeyboard 构造入参同一对象形状）
     * @param widthPx 键盘区宽（像素）
     * @param heightPx 键盘区高（像素）
     * @param hMarginDp 键横向间距（dp；真机取 colors.keyHMargin）
     * @param vMarginDp 键纵向间距（dp；真机取 colors.keyVMargin）
     * @param density dp→px 换算
     */
    fun layout(
        layoutId: String,
        keyLayout: List<List<KeyDef>>,
        widthPx: Float,
        heightPx: Float,
        hMarginDp: Float,
        vMarginDp: Float,
        density: Float,
        rowHeightWeights: List<Float>? = null,
    ): LayoutResult {
        val issues = ArrayList<RowIssue>()
        val rects = ArrayList<KeyRect>()
        if (keyLayout.isEmpty() || widthPx <= 0f || heightPx <= 0f) {
            return LayoutResult(rects, issues, widthPx, heightPx)
        }
        val validRowWeights = rowHeightWeights?.takeIf { weights ->
            weights.size == keyLayout.size && weights.all { it.isFinite() && it > 0f } &&
                weights.sumOf { it.toDouble() }.isFinite() && weights.sumOf { it.toDouble() } > 0.0
        }?.let { weights ->
            val total = weights.sumOf { it.toDouble() }
            weights.map { (it.toDouble() / total).toFloat() }
        }
        val rowBounds = ArrayList<Pair<Float, Float>>(keyLayout.size)
        var rowTop = 0f
        for (index in keyLayout.indices) {
            val rowBottom = rowTop + heightPx * (validRowWeights?.get(index) ?: (1f / keyLayout.size))
            rowBounds += rowTop to rowBottom
            rowTop = rowBottom
        }
        val hMarginPx = hMarginDp * density
        val vMarginPx = vMarginDp * density

        // 跨行键登记（与 BaseKeyboard.init 的 SpanDef 同口径）。
        data class SpanDef(
            val def: KeyDef,
            val startRow: Int,
            val endRow: Int,
            val spanCol: Int,
            val column: Int,
        )
        val spanDefs = ArrayList<SpanDef>()
        // 行内键原始列号一次算好，避免逐键 indexOf 二次扫描。
        val partColumns = keyLayout.map { row ->
            row.withIndex().filter { it.value.appearance.rowSpan <= 1 }.map { it.index }
        }
        for (ri in keyLayout.indices) {
            val inRowCount = partColumns[ri].size
            for ((column, def) in keyLayout[ri].withIndex()) {
                if (def.appearance.rowSpan > 1) {
                    val col = BaseKeyboard.spacerCol(
                        def.appearance.spanCol, def.appearance.alignSpanEnd, inRowCount,
                    )
                    spanDefs += SpanDef(
                        def, ri,
                        (ri + def.appearance.rowSpan - 1).coerceAtMost(keyLayout.size - 1),
                        col,
                        column,
                    )
                }
            }
        }
        val spansByRow = Array(keyLayout.size) { ArrayList<SpanDef>() }
        for (sd in spanDefs) {
            for (rowIndex in sd.startRow..sd.endRow) spansByRow[rowIndex] += sd
        }
        val rowSpans = keyLayout.indices.map { rowIndex ->
            val partWidths = keyLayout[rowIndex]
                .filter { it.appearance.rowSpan <= 1 }
                .map { it.appearance.percentWidth }
            val inRowCount = partWidths.size
            val ordered = spansByRow[rowIndex]
                .map { sd ->
                    sd to BaseKeyboard.spacerCol(
                        sd.def.appearance.spanCol,
                        sd.def.appearance.alignSpanEnd,
                        inRowCount,
                    )
                }
                .sortedBy { (span, column) ->
                    span.def.appearance.spanStart?.takeIf { it.isFinite() && it in 0f..1f }
                        ?: (column.toFloat() / inRowCount.coerceAtLeast(1))
                }
            val columns = SpanColumnPlacement.columns(partWidths, ordered.map { (span, column) ->
                SpanColumnPlacement.Span(
                    span.def.appearance.percentWidth,
                    column,
                    span.def.appearance.spanStart,
                )
            })
            ordered.mapIndexed { index, (span, _) -> span to columns[index] }
        }
        val rowSpanScales = keyLayout.indices.map { rowIndex ->
            val parts = keyLayout[rowIndex].filterNot { it.appearance.rowSpan > 1 }
            val inRowSum = parts.sumOf { it.appearance.percentWidth.toDouble() }.toFloat()
            val spanSum = rowSpans[rowIndex]
                .sumOf { it.first.def.appearance.percentWidth.toDouble() }.toFloat()
            if (inRowSum > 0f) ((1f - spanSum) / inRowSum).coerceAtLeast(0f) else 1f
        }

        // 行宽和自查（先于缩放记问题：缩放后总和恒为 1，看不出超限）。
        for (rowIndex in keyLayout.indices) {
            val parts = keyLayout[rowIndex].filterNot { it.appearance.rowSpan > 1 }
            val inRowSum = parts.sumOf { it.appearance.percentWidth.toDouble() }.toFloat()
            val spanSum = rowSpans[rowIndex]
                .sumOf { it.first.def.appearance.percentWidth.toDouble() }.toFloat()
            val finite = inRowSum.isFinite() && spanSum.isFinite()
            if (!finite || abs(inRowSum + spanSum - 1f) > 0.001f) {
                issues += RowIssue(rowIndex, inRowSum, spanSum)
            }
        }

        fun faceRect(def: KeyDef, left: Float, top: Float, right: Float, bottom: Float): FloatArray {
            val a = def.appearance
            val hExtra = (a.skinHInsetDp ?: 0f) * density
            val vExtra = (a.skinVInsetDp ?: 0f) * density
            val ml = hMarginPx + hExtra + ((a.skinLeftInsetDp ?: 0f) * density)
            val mr = hMarginPx + hExtra + ((a.skinRightInsetDp ?: 0f) * density)
            val mt = vMarginPx + vExtra + ((a.skinTopInsetDp ?: 0f) * density)
            val mb = vMarginPx + vExtra + ((a.skinBottomInsetDp ?: 0f) * density)
            return floatArrayOf(left + ml, top + mt, right - mr, bottom - mb)
        }

        // 行内键 + 占位格：与 BaseKeyboard 的行装配同一顺序与宽度。
        for (rowIndex in keyLayout.indices) {
            val row = keyLayout[rowIndex]
            val parts = row.filterNot { it.appearance.rowSpan > 1 }
            val covering = rowSpans[rowIndex]
            val spanScale = rowSpanScales[rowIndex]
            val elements = BaseKeyboard.assembleRowElements(
                parts.map { it.appearance.percentWidth },
                covering.map { it.second },
                covering.map { it.first.def.appearance.percentWidth },
                spanScale,
            )
            var keyCursor = 0
            var x = 0f
            val (top, bottom) = rowBounds[rowIndex]
            for (element in elements) {
                val w = element.width * widthPx
                if (!element.isSpacer) {
                    val col = partColumns[rowIndex][keyCursor]
                    val def = parts[keyCursor++]
                    val f = faceRect(def, x, top, x + w, bottom)
                    if (def.appearance.visibility == android.view.View.VISIBLE) rects += KeyRect(
                        path = KeyPath(layoutId, rowIndex, col),
                        def = def,
                        left = x, top = top, right = x + w, bottom = bottom,
                        faceLeft = f[0], faceTop = f[1], faceRight = f[2], faceBottom = f[3],
                    )
                }
                x += w
            }
        }
        // 跨行键：bias 定位（与 BaseKeyboard 的 span 视图同口径）。
        for (sd in spanDefs) {
            val startParts = keyLayout[sd.startRow].filterNot { it.appearance.rowSpan > 1 }
            val startCovering = rowSpans[sd.startRow]
            val startScale = rowSpanScales[sd.startRow]
            var left = 0f
            for (other in startCovering) {
                if (other.first === sd) break
                left += other.first.def.appearance.percentWidth
            }
            val startColumn = startCovering.firstOrNull { it.first === sd }?.second ?: sd.spanCol
            left += startParts.take(startColumn)
                .sumOf { it.appearance.percentWidth.toDouble() }.toFloat() * startScale
            sd.def.appearance.spanStart?.takeIf { it.isFinite() && it in 0f..1f }?.let { left = it }
            val spanWidth = sd.def.appearance.percentWidth
            val bias = if (1f - spanWidth > 0f) {
                (left / (1f - spanWidth)).coerceIn(0f, 1f)
            } else {
                0f
            }
            val x = bias * (1f - spanWidth) * widthPx
            val w = spanWidth * widthPx
            val top = rowBounds[sd.startRow].first
            val bottom = rowBounds[sd.endRow].second
            val col = sd.column
            val f = faceRect(sd.def, x, top, x + w, bottom)
            rects += KeyRect(
                path = KeyPath(layoutId, sd.startRow, col),
                def = sd.def,
                left = x, top = top, right = x + w, bottom = bottom,
                faceLeft = f[0], faceTop = f[1], faceRight = f[2], faceBottom = f[3],
            )
        }
        return LayoutResult(rects, issues, widthPx, heightPx)
    }
}
