// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.symbol

import com.jobeen.hime.data.Symbol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 二级分类符号（审计 J）：角标、面板状态机、一级表适配。
 * 无生产调用方的 JSON 解析器已删（C-10），生产走 fromSingleLevel。 */
class SubClassifiedSymbolsTest {

    private val symbols = SubClassifiedSymbols(
        parents = listOf(
            SymbolParentCategory(
                label = "数学",
                subCategories = listOf(
                    SymbolSubCategory(
                        label = "运算",
                        items = listOf("+", "-", "×").map { SymbolItem.Plain(it) },
                    ),
                    SymbolSubCategory(
                        label = "比较",
                        items = listOf("<", ">").map { SymbolItem.Plain(it) },
                        badge = "新",
                    ),
                ),
            ),
            SymbolParentCategory(
                label = "括号",
                subCategories = listOf(
                    SymbolSubCategory(
                        label = "圆",
                        items = listOf(SymbolItem.LabelValue("左", "(")),
                    ),
                ),
                badge = "99",
            ),
        ),
    )

    @Test
    fun badgeExplicitBeatsDerivedCount() {
        val math = symbols.parents[0]
        assertEquals("5", math.badgeText) // 3 + 2，派生总数。
        assertEquals("3", math.subCategories[0].badgeText)
        assertEquals("新", math.subCategories[1].badgeText) // 显式优先。
        assertEquals("99", symbols.parents[1].badgeText)
    }

    @Test
    fun stateSwitchingParentResetsSub() {
        val state = SubClassifiedBoardState(symbols)
        assertEquals(listOf("数学", "括号"), state.parentLabels)
        assertTrue(state.selectSub(1))
        assertEquals("比较", state.currentSub!!.label)
        assertTrue(state.selectParent(1))
        assertEquals(0, state.subIndex)
        assertEquals("圆", state.currentSub!!.label)
        assertEquals(1, state.currentItems.size)
    }

    @Test
    fun outOfRangeSelectionIsNoOp() {
        val state = SubClassifiedBoardState(symbols)
        assertFalse(state.selectParent(9))
        assertEquals(0, state.parentIndex)
        assertFalse(state.selectSub(9))
        assertEquals(0, state.subIndex)
    }

    @Test
    fun singleLevelAdapterKeepsAllItems() {
        val adapted = SubClassifiedSymbols.fromSingleLevel(
            listOf(Symbol.Category("常规") to arrayOf("a", "b")),
            "全部",
        )
        assertEquals(1, adapted.parents.size)
        assertEquals("常规", adapted.parents[0].label)
        assertEquals("全部", adapted.parents[0].subCategories[0].label)
        assertEquals("2", adapted.parents[0].badgeText)
    }
}
