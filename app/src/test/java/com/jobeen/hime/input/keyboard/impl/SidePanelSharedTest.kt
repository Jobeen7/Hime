// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.InMemoryUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarConfig
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 守门测试（D 批 M1）：[SidePanelUserSymbols] 是 T9/Compact/Generic 三路
 * 用户符号栏的唯一实现——与 [SymbolKeyboard.buildSidePanelItemDefs] 逐项
 * 一致；按标点模式缓存，符号列变化即失效；两模式各一份互不串味。
 * 喂项决策本身由 T9AuxBarWiringTest / T14AuxBarWiringTest 覆盖
 *（现调 [BaseKeyboard.resolveSidePanelItems]）。
 */
class SidePanelSharedTest {

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    @Test
    fun holderItems_matchBuildSidePanelItemDefs_bothModes() {
        val store = InMemoryUserSymbolBarStore()
        val holder = SidePanelUserSymbols(store)
        for (mode in listOf(PunctuationMode.FullWidth, PunctuationMode.HalfWidth)) {
            val displays = UserSymbolBarOps.DEFAULT_SYMBOLS.map {
                UserSymbolBarOps.displaySymbol(it, mode)
            }
            val expected = SymbolKeyboard.buildSidePanelItemDefs(displays)
            val actual = holder.items(mode)
            assertEquals(labels(expected), labels(actual))
            assertEquals(expected.size, actual.size)
        }
    }

    @Test
    fun holder_cachesPerMode_symbolsChangeInvalidates() {
        val store = InMemoryUserSymbolBarStore()
        val holder = SidePanelUserSymbols(store)
        val first = holder.items(PunctuationMode.FullWidth)
        assertSame(first, holder.items(PunctuationMode.FullWidth))
        // 另一模式是另一份，不串味。
        val half = holder.items(PunctuationMode.HalfWidth)
        assertEquals("...", labels(half)[4])
        // 改符号列后失效重建。
        store.save(UserSymbolBarConfig(symbols = listOf("，", "。")))
        val rebuilt = holder.items(PunctuationMode.FullWidth)
        assertEquals(listOf("，", "。", customEntryLabel()), labels(rebuilt))
    }

    @Test
    fun holder_customEntryIsLast() {
        val holder = SidePanelUserSymbols(InMemoryUserSymbolBarStore())
        val defs = holder.items(PunctuationMode.FullWidth)
        assertEquals(UserSymbolBarOps.DEFAULT_SYMBOLS.size + 1, defs.size)
        assertEquals(customEntryLabel(), labels(defs).last())
    }
}
