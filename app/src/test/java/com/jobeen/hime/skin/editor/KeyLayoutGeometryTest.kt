// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 键盘几何单测（施工方案 §2.3 第 5 条）：
 * 行宽和自查、缩放后总宽恒为 1、几何确定性（同输入同输出）。
 */
class KeyLayoutGeometryTest {

    private fun textKey(width: Float, label: String = "a") =
        KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = label, textSize = 22f, percentWidth = width,
            ),
            behaviors = emptySet(),
        )

    @Test
    fun layout_exactRowFillsWidth() {
        val rows = listOf(
            listOf(textKey(0.3f, "a"), textKey(0.3f, "b"), textKey(0.4f, "c")),
            listOf(textKey(0.5f, "d"), textKey(0.5f, "e")),
        )
        val result = KeyLayoutGeometry.layout("Qwerty", rows, 1080f, 400f, 3f, 4f, 2.625f)
        assertTrue(result.issues.isEmpty())
        assertEquals(5, result.rects.size)
        // 每行外框总宽 = 键盘宽（误差 1px 内）。
        for (row in 0..1) {
            val rowRects = result.rects.filter { it.path.row == row }.sortedBy { it.left }
            val total = rowRects.sumOf { it.width.toDouble() }.toFloat()
            assertTrue(abs(total - 1080f) < 1f)
        }
        // 面框在外框内（键间距内缩）。
        for (rect in result.rects) {
            assertTrue(rect.faceLeft >= rect.left)
            assertTrue(rect.faceRight <= rect.right)
            assertTrue(rect.faceTop >= rect.top)
            assertTrue(rect.faceBottom <= rect.bottom)
        }
        // 行高均分。
        assertEquals(200f, result.rects[0].height, 0.01f)
    }

    @Test
    fun layout_overSumRowReportsIssueButStillFits() {
        val rows = listOf(
            listOf(textKey(0.6f, "a"), textKey(0.6f, "b")),
        )
        val result = KeyLayoutGeometry.layout("Qwerty", rows, 1080f, 400f, 3f, 4f, 2.625f)
        // 行宽和 1.2 > 1.0：记问题（预览红字警告），但几何仍缩放到满宽。
        assertEquals(1, result.issues.size)
        assertEquals(0, result.issues[0].row)
        assertEquals(1.2f, result.issues[0].sum, 0.001f)
        val total = result.rects.sumOf { it.width.toDouble() }.toFloat()
        assertTrue(abs(total - 1080f) < 1f)
    }

    @Test
    fun layout_spanKeyOccupiesTwoRows() {
        val span = KeyDef(
            appearance = KeyDef.Appearance.Text(
                displayText = "⏎", textSize = 22f, percentWidth = 0.18f, rowSpan = 2,
            ),
            behaviors = emptySet(),
        )
        val rows = listOf(
            listOf(textKey(0.41f, "a"), textKey(0.41f, "b"), span),
            listOf(textKey(0.41f, "c"), textKey(0.41f, "d")),
        )
        val result = KeyLayoutGeometry.layout("Qwerty", rows, 1080f, 400f, 3f, 4f, 2.625f)
        assertTrue(result.issues.isEmpty())
        // 跨行键出现一次，高度 = 两行。
        val spanRects = result.rects.filter { it.def === span }
        assertEquals(1, spanRects.size)
        assertEquals(400f, spanRects[0].height, 0.01f)
        // 第 1 行仍有两键（占位格不占 rect）。
        assertEquals(2, result.rects.count { it.path.row == 1 })
    }

    @Test
    fun layout_sourceColumnSpansKeepAbsoluteStartsAndWeightedRowCuts() {
        fun span(id: String, start: Double) = LayoutKeyModel(
            stableId = id,
            label = id,
            widthWeight = 0.25,
            rowSpan = 2,
            alignSpanEnd = false,
            spanStart = start,
            tap = com.jobeen.hime.skin.model.SkinAction.Text(id),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )
        val model = LayoutModel(
            layoutId = "columns",
            name = "columns",
            rows = listOf(
                listOf(span("left", 0.0), span("right", 0.75)),
                listOf(
                    LayoutKeyModel(
                        stableId = "ordinary", label = "x", widthWeight = 0.5,
                        rowSpan = 1, alignSpanEnd = false,
                        tap = com.jobeen.hime.skin.model.SkinAction.Text("x"),
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                ),
                listOf(
                    LayoutKeyModel(
                        stableId = "last", label = "z", widthWeight = 1.0,
                        rowSpan = 1, alignSpanEnd = false,
                        tap = com.jobeen.hime.skin.model.SkinAction.Text("z"),
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                ),
            ),
            rowHeightWeights = listOf(0.25, 0.5, 0.25),
        )
        val defs = LayoutKeyDefBuilder.toKeyDefs(model)
        val result = KeyLayoutGeometry.layout(
            layoutId = model.layoutId,
            keyLayout = defs,
            widthPx = 1000f,
            heightPx = 400f,
            hMarginDp = 0f,
            vMarginDp = 0f,
            density = 1f,
            rowHeightWeights = model.rowHeightWeights?.map { it.toFloat() },
        )
        val spanRects = result.rects.filter { it.def.appearance.rowSpan > 1 }
            .sortedBy { it.left }
        assertEquals(2, spanRects.size)
        assertEquals(listOf(0f, 750f), spanRects.map { it.left })
        assertTrue(spanRects.all { it.top == 0f && it.bottom == 300f })
        val ordinary = result.rects.single { it.path.row == 1 }
        assertEquals(100f, ordinary.top)
        assertEquals(300f, ordinary.bottom)
        assertEquals(300f, result.rects.single { it.path.row == 2 }.top)
    }

    @Test
    fun layout_isDeterministic() {
        val rows = listOf(
            listOf(textKey(0.3f, "a"), textKey(0.3f, "b"), textKey(0.4f, "c")),
        )
        val a = KeyLayoutGeometry.layout("Qwerty", rows, 1080f, 400f, 3f, 4f, 2.625f)
        val b = KeyLayoutGeometry.layout("Qwerty", rows, 1080f, 400f, 3f, 4f, 2.625f)
        assertEquals(a, b)
    }

    @Test
    fun layout_emptyInputReturnsEmpty() {
        val result = KeyLayoutGeometry.layout("Qwerty", emptyList(), 1080f, 400f, 3f, 4f, 2.625f)
        assertTrue(result.rects.isEmpty())
        assertTrue(result.issues.isEmpty())
    }
}
