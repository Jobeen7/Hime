// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 左竖栏用户符号列守门（2026-12-12 恢复可自定义）：默认 16 符号、
 * 按标点模式换算、缓存按（符号列，模式）记，用户改列即换新列。
 * 喂项决策由 T9AuxBarWiringTest / T14AuxBarWiringTest 覆盖。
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
    }

    @Test
    fun items_customSymbols_andCachePerColumn() {
        val custom = listOf("★", "♥")
        assertEquals(
            custom,
            labels(SidePanelSymbols.items(custom, PunctuationMode.FullWidth)),
        )
        assertSame(
            SidePanelSymbols.items(custom, PunctuationMode.FullWidth),
            SidePanelSymbols.items(custom, PunctuationMode.FullWidth),
        )
    }
}
