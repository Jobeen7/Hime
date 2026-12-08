// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数字九宫格符号栏（§3.1-7，收窄）：可滚动符号栏 17 符号、横屏双列、
 * `%` 键及长按出千分号、触摸取消后符号可再点。运算符侧栏 Hime 已有，
 * 不重做——17 符号即侧栏内容本身（源仓 SymbolColumnItems 口径）。
 */
class NumberKeyboardSymbolBarTest {

    private fun pressActionOf(def: KeyDef): KeyboardAction =
        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    private fun labels(): List<String> =
        NumberKeyboard.SYMBOL_BAR_ITEMS.map {
            (it.appearance as KeyDef.Appearance.Text).displayText
        }

    @Test
    fun `symbol bar has seventeen items`() {
        assertEquals(17, NumberKeyboard.SYMBOL_BAR_ITEMS.size)
    }

    @Test
    fun `symbol bar starts with keypad operators`() {
        assertEquals(listOf("+", "-", "*", "/"), labels().take(4))
    }

    @Test
    fun `symbol bar offers comparison factorial power and root`() {
        val committed = NumberKeyboard.SYMBOL_BAR_ITEMS.associate { def ->
            (def.appearance as KeyDef.Appearance.Text).displayText to
                (pressActionOf(def) as? KeyboardAction.CommitAction)?.text
        }
        listOf(">", "<", "≥", "≤", "!", "^", "√").forEach { symbol ->
            assertEquals(symbol, committed[symbol])
        }
    }

    @Test
    fun `symbol bar contains parentheses and misc symbols`() {
        val labels = labels()
        listOf("(", ")", ":", "@", "#", "~").forEach { symbol ->
            assertTrue(symbol, labels.contains(symbol))
        }
    }

    @Test
    fun `every symbol bar item commits its own label`() {
        NumberKeyboard.SYMBOL_BAR_ITEMS.forEach { def ->
            val label = (def.appearance as KeyDef.Appearance.Text).displayText
            assertEquals(label, (pressActionOf(def) as? KeyboardAction.CommitAction)?.text)
        }
    }

    @Test
    fun `percent key commits percent`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        val percent = bottomRow.single { it.id == KeyIds.Number.NUM_PERCENT }
        assertEquals("%", (percent.appearance as KeyDef.Appearance.Text).displayText)
        assertEquals(KeyboardAction.CommitAction("%"), pressActionOf(percent))
    }

    @Test
    fun `percent key sits between zero and dot`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        val texts = bottomRow.map { (it.appearance as? KeyDef.Appearance.Text)?.displayText }
        val zero = texts.indexOf("0")
        val percent = texts.indexOf("%")
        val dot = texts.indexOf(".")
        assertEquals(zero + 1, percent)
        assertEquals(percent + 1, dot)
    }

    @Test
    fun `holding percent key offers per mille`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        val percent = bottomRow.single { it.id == KeyIds.Number.NUM_PERCENT }
        val popup = percent.popups.orEmpty().filterIsInstance<KeyDef.Popup.Keyboard>().single()
        assertEquals(listOf(KeyboardAction.CommitAction("‰")), popup.keys)
        assertEquals(0, popup.initialSelectedIndex)
    }
}
