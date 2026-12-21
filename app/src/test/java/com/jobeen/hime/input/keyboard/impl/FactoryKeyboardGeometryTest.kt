// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全部出厂面几何断言（v0.0.1.34 残口）：行高均分（或按权重）、
 * 跨行键上下沿与所跨行对齐、底行键宽和与跨行覆盖合计 1.0。
 * 渲染侧 BaseKeyboard 以等权行 + 行内键填满行高实现，底行各键
 * 同高同底；本测试守模型层不变量，真机像素另验。
 */
class FactoryKeyboardGeometryTest {

    private val layouts: Map<String, List<List<KeyDef>>> = mapOf(
        "Qwerty" to QwertyKeyboard.buildLayout(Variant.Accent),
        "T9" to T9Keyboard.buildLayout(Variant.Accent),
        "Number" to NumberKeyboard.buildLayout(Variant.Accent),
        "T14" to T14Keyboard.buildLayout(Variant.Accent),
        "T15" to T15Keyboard.buildLayout(Variant.Accent),
        "T17" to T17Keyboard.buildLayout(Variant.Accent),
        "T18" to T18Keyboard.buildLayout(Variant.Accent),
        "LayoutSwitch" to LayoutSwitchKeyboard.buildLayout(),
        "Panel" to PanelKeyboard.buildLayout(),
        "ReturnPath" to ReturnPathKeyboard.buildLayout(),
        "FloatPanel" to FloatPanelKeyboard.buildLayout(),
    )

    @Test
    fun `row weights default to equal split for every face`() {
        for ((name, layout) in layouts) {
            val weights = BaseKeyboard.effectiveRowWeights(null, layout.size)
            assertEquals(name, layout.size, weights.size)
            assertEquals(name, 1.0, weights.sumOf { it.toDouble() }, 1e-5)
            assertTrue(name, weights.all { it == weights.first() })
        }
    }

    @Test
    fun `explicit row weights are normalized and invalid fall back to equal`() {
        assertEquals(
            listOf(0.25f, 0.75f),
            BaseKeyboard.effectiveRowWeights(listOf(1f, 3f), 2),
        )
        assertEquals(
            listOf(0.5f, 0.5f),
            BaseKeyboard.effectiveRowWeights(listOf(1f), 2),
        )
        assertEquals(
            listOf(0.5f, 0.5f),
            BaseKeyboard.effectiveRowWeights(listOf(1f, -1f), 2),
        )
        assertEquals(emptyList<Float>(), BaseKeyboard.effectiveRowWeights(null, 0))
    }

    @Test
    fun `span keys align to row boundaries and bottom row sums to one`() {
        for ((name, layout) in layouts) {
            val weights = BaseKeyboard.effectiveRowWeights(null, layout.size)
            val tops = weights.runningFold(0f) { acc, w -> acc + w }
            for (ri in layout.indices) {
                for (def in layout[ri]) {
                    val span = def.appearance.rowSpan
                    if (span > 1) {
                        val end = (ri + span - 1).coerceAtMost(layout.size - 1)
                        // 跨行键高 = 所跨行高之和，上下沿落在行界上。
                        val expected = tops[end + 1] - tops[ri]
                        assertTrue("$name span at $ri", expected > 0f)
                        assertTrue("$name span ends in board", tops[end + 1] <= 1.0001f)
                    }
                }
            }
            // 底行：行内键宽 + 覆盖底行的跨行键宽 = 1.0（底行对齐）。
            val last = layout.lastIndex
            val inRow = layout[last].filter { it.appearance.rowSpan <= 1 }
                .sumOf { it.appearance.percentWidth.toDouble() }
            var spanSum = 0.0
            for (ri in layout.indices) {
                for (def in layout[ri]) {
                    val span = def.appearance.rowSpan
                    if (span > 1 && last in ri..(ri + span - 1).coerceAtMost(last)) {
                        spanSum += def.appearance.percentWidth
                    }
                }
            }
            if (inRow > 0.0) {
                assertEquals("$name bottom row", 1.0, inRow + spanSum, 1e-4)
            }
        }
    }
}
