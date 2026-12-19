// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 数字键盘左侧符号栏：独立自定义列表（与中文九键两份数据、各改
 * 各的，共用编辑器），默认 + - × ÷ = % √ ~ ? !，末尾“自定义”
 * 入口进数字列表编辑器；* 显示 ×、/ 显示 ÷ 且上屏同字形，数字
 * 栏不走全角标点换算、运算符恒半角。底行无 % 键（% 只在左侧栏）。
 */
class NumberKeyboardSideSymbolsTest {

    private fun pressActionOf(def: KeyDef): KeyboardAction =
        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    @Test
    fun `default number symbols plus custom entry at end`() {
        val defs = SidePanelSymbols.numberItems(UserSymbolBarOps.NUMBER_DEFAULT_SYMBOLS)
        assertEquals(
            listOf("+", "-", "×", "÷", "=", "%", "√", "~", "?", "!", "⊕\n自定义"),
            labels(defs),
        )
        // 每项显示与上屏同字形；入口不提交符号、进数字列表编辑器。
        defs.dropLast(1).forEach { def ->
            val label = (def.appearance as KeyDef.Appearance.Text).displayText
            assertEquals(KeyboardAction.CommitAction(label), pressActionOf(def))
        }
        assertEquals(
            KeyboardAction.OpenSymbolBarSettingsAction(SymbolBarKind.NUMBER),
            pressActionOf(defs.last()),
        )
    }

    @Test
    fun `star and slash display and commit as times and divide`() {
        val defs = SidePanelSymbols.numberItems(listOf("*", "/", "+", "="))
        assertEquals(listOf("×", "÷", "+", "=", "⊕\n自定义"), labels(defs))
        assertEquals(
            listOf("×", "÷", "+", "="),
            defs.dropLast(1).map { (pressActionOf(it) as KeyboardAction.CommitAction).text },
        )
    }

    @Test
    fun `custom number list follows user order`() {
        val defs = SidePanelSymbols.numberItems(listOf("√", "+"))
        assertEquals(listOf("√", "+", "⊕\n自定义"), labels(defs))
    }

    @Test
    fun `bottom row follows number layout order and widths`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        assertEquals(
            listOf(
                KeyIds.Number.NUM_RESUME,
                KeyIds.Number.NUM_SYMBOL,
                KeyIds.Number.NUM_COMMA,
                KeyIds.Number.NUM_KEY_0,
                KeyIds.Number.NUM_DOT,
                KeyIds.Number.NUM_AT,
                KeyIds.Number.NUM_ENTER,
            ),
            bottomRow.map { it.id },
        )
        assertEquals(
            listOf(0.15f, 0.13f, 0.10333f, 0.20333f, 0.13f, 0.10333f, 0.18f),
            bottomRow.map { it.appearance.percentWidth },
        )
        val texts = bottomRow.map { (it.appearance as? KeyDef.Appearance.Text)?.displayText }
        assertEquals(listOf("返回", null, ",", "0", ".", "@", null), texts)
    }

    @Test
    fun `split half bottom row drops resume and widens zero`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent, splitHalf = true).last()
        assertEquals(6, bottomRow.size)
        assertEquals(KeyIds.Number.NUM_SYMBOL, bottomRow.first().id)
        val zero = bottomRow.single { it.id == KeyIds.Number.NUM_KEY_0 }
        assertEquals(0.35333f, zero.appearance.percentWidth)
    }
}
