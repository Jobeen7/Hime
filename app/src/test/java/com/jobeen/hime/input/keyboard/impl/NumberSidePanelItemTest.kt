// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard.Companion.buildSidePanelItemDefs
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard.Companion.sidePanelItemDef
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 M4）：数字板 8 符号与 SymbolKeyboard 侧栏单项共用
 * [SymbolKeyboard.sidePanelItemDef]。单项本身不带“自定义”入口——
 * 数字板仍为恰好 8 项；入口只由 [buildSidePanelItemDefs] 在末尾追加。
 * 集合层 8 项 vs 自创布局 13 项是否统一是产品口径，未定，本测试
 * 只钉死构造层一致与集合层现状。
 */
class NumberSidePanelItemTest {

    private val numberSymbols = listOf("+", "-", "*", "/", "=", "~", "?", "!")

    private fun pressCommit(def: KeyDef): String? =
        (def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().singleOrNull()?.action
            as? KeyboardAction.CommitAction)?.text

    @Test
    fun sidePanelItemDef_matchesOldInlineConstruction() {
        for (ch in numberSymbols) {
            val def = sidePanelItemDef(ch)
            val appearance = def.appearance as KeyDef.Appearance.Text
            assertEquals(ch, appearance.displayText)
            assertEquals(15f, appearance.textSize)
            assertEquals(0.5f, appearance.percentWidth)
            assertEquals(KeyDef.Appearance.Variant.Alternative, appearance.variant)
            assertEquals(ch, pressCommit(def))
        }
    }

    @Test
    fun buildSidePanelItemDefs_symbolsOnly() {
        val defs = buildSidePanelItemDefs(numberSymbols)
        assertEquals(numberSymbols.size, defs.size)
        assertEquals(numberSymbols, defs.map {
            (it.appearance as KeyDef.Appearance.Text).displayText
        })
        assertTrue(defs.map { pressCommit(it) } == numberSymbols)
    }
}
