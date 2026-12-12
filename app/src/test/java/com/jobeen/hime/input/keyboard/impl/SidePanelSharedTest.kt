// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 左竖栏固定符号列守门：16 符号、按标点模式换算、两模式各缓存一份。
 * 喂项决策由 T9AuxBarWiringTest / T14AuxBarWiringTest 覆盖。
 */
class SidePanelSharedTest {

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    @Test
    fun items_fixedSymbols_bothModes() {
        assertEquals(16, SidePanelSymbols.SYMBOLS.size)
        for (mode in listOf(PunctuationMode.FullWidth, PunctuationMode.HalfWidth)) {
            val expected = SymbolKeyboard.buildSidePanelItemDefs(
                SidePanelSymbols.SYMBOLS.map { SidePanelSymbols.displaySymbol(it, mode) },
            )
            assertEquals(labels(expected), labels(SidePanelSymbols.items(mode)))
        }
        assertEquals("...", labels(SidePanelSymbols.items(PunctuationMode.HalfWidth))[4])
    }

    @Test
    fun items_cachedPerMode() {
        assertSame(
            SidePanelSymbols.items(PunctuationMode.FullWidth),
            SidePanelSymbols.items(PunctuationMode.FullWidth),
        )
    }
}
