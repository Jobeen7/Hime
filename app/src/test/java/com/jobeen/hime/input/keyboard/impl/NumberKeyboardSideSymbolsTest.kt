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
 * 栏不走全角标点换算、运算符恒半角。% 键长按出 ‰ 保持不变。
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
