// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 左竖栏用户符号列守门：默认 16 符号＋末尾“自定义”入口（共 17 项，
 * 入口随列表一起滑）、按标点模式换算、缓存按（符号列，模式）记，
 * 用户改列即换新列。喂项决策由 T9SidePanelWiringTest /
 * T14AuxBarWiringTest 覆盖。
 */
class SidePanelSharedTest {

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    @Test
    fun items_defaultSymbols_bothModes() {
        val symbols = UserSymbolBarOps.DEFAULT_SYMBOLS
        assertEquals(16, symbols.size)
        for (mode in listOf(PunctuationMode.FullWidth, PunctuationMode.HalfWidth)) {
            val expected = SymbolKeyboard.buildSidePanelItemDefs(
                symbols.map { SidePanelSymbols.displaySymbol(it, mode) },
            )
            assertEquals(labels(expected), labels(SidePanelSymbols.items(symbols, mode)))
        }
        assertEquals(
            "...",
            labels(SidePanelSymbols.items(symbols, PunctuationMode.HalfWidth))[4],
        )
        // 末尾恒跟“自定义”入口（第 17 项，两行文案）。
        val full = SidePanelSymbols.items(symbols, PunctuationMode.FullWidth)
        assertEquals(17, full.size)
        assertEquals("⊕\n自定义", labels(full).last())
    }

    @Test
    fun items_customSymbols_andCachePerColumn() {
        val custom = listOf("★", "♥")
        assertEquals(
            custom + "⊕\n自定义",
            labels(SidePanelSymbols.items(custom, PunctuationMode.FullWidth)),
        )
        assertSame(
            SidePanelSymbols.items(custom, PunctuationMode.FullWidth),
            SidePanelSymbols.items(custom, PunctuationMode.FullWidth),
        )
    }
}
