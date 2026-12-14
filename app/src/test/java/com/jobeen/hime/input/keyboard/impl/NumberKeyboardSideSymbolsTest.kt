// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import com.jobeen.hime.data.PunctuationMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 数字键盘左侧符号栏：独立自定义列表（与中文九键两份数据、各改
 * 各的，共用编辑器），默认 + - × ÷ = % √ ~ ? !，末尾“自定义”
 * 入口进数字列表编辑器；* 显示 ×、/ 显示 ÷ 且上屏同字形，数字
 * 栏不走全角标点换算、运算符恒半角。底行照参考实现：返回／
 * 符号（!?#）／,／宽 0／.／@／回车，% 只在左侧符号栏。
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
    fun `bottom row matches reference key order widths and actions`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        assertEquals(
            listOf(
                KeyIds.Number.NUM_RESUME, KeyIds.Number.NUM_SYMBOL,
                KeyIds.Number.NUM_COMMA, KeyIds.Number.NUM_KEY_0,
                KeyIds.Number.NUM_DOT, KeyIds.Number.NUM_AT,
                KeyIds.Number.NUM_ENTER,
            ),
            bottomRow.map { it.id },
        )
        assertEquals(
            listOf(0.15f, 0.13f, 0.10333f, 0.20333f, 0.13f, 0.10333f, 0.18f),
            bottomRow.map { it.appearance.percentWidth },
        )
        // % 不在底行（左侧符号栏默认列已有 %，见首个测试）。
        val texts = bottomRow.map { (it.appearance as? KeyDef.Appearance.Text)?.displayText }
        assertEquals(listOf("返回", null, ",", "0", ".", "@", null), texts)
        assertEquals(KeyboardAction.ResumeAction, pressActionOf(bottomRow[0]))
        assertEquals(
            KeyboardAction.LayoutSwitchAction(SymbolKeyboard.NAME),
            pressActionOf(bottomRow[1]),
        )
        assertEquals(KeyboardAction.CommitAction(","), pressActionOf(bottomRow[2]))
        assertEquals(KeyboardAction.CommitAction("0"), pressActionOf(bottomRow[3]))
        assertEquals(KeyboardAction.CommitAction("."), pressActionOf(bottomRow[4]))
        assertEquals(KeyboardAction.CommitAction("@"), pressActionOf(bottomRow[5]))
        assertTrue(pressActionOf(bottomRow[6]) is KeyboardAction.ReturnAction)
    }

    @Test
    fun `split half bottom row widens zero into resume slot`() {
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent, splitHalf = true).last()
        assertEquals(
            listOf(
                KeyIds.Number.NUM_SYMBOL, KeyIds.Number.NUM_COMMA,
                KeyIds.Number.NUM_KEY_0, KeyIds.Number.NUM_DOT,
                KeyIds.Number.NUM_AT, KeyIds.Number.NUM_ENTER,
            ),
            bottomRow.map { it.id },
        )
        val zero = bottomRow.single { it.id == KeyIds.Number.NUM_KEY_0 }
        assertEquals(0.35333f, zero.appearance.percentWidth)
    }

    @Test
    fun `symbol and return keys keep factory glyphs`() {
        // 符号键恒出厂 !?# 字形、回车恒出厂状态字形（发送／搜索／
        // 换行随编辑框动作），不被图标主题图盖住状态。
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        val symbol = bottomRow.single { it.id == KeyIds.Number.NUM_SYMBOL }
        val enter = bottomRow.single { it.id == KeyIds.Number.NUM_ENTER }
        assertTrue(symbol.factoryGlyphOnly)
        assertTrue(enter.factoryGlyphOnly)
        bottomRow.filter { it !== symbol && it !== enter }
            .forEach { assertFalse(it.factoryGlyphOnly) }
    }

    @Test
    fun `bottom punctuation follows full and half width modes`() {
        // 键面初值半角；全角模式经 updatePunctuationMode 逐键换算
        // 为 ，。＠，半角模式换回 ,.@（与参考实现同口径）。
        val bottomRow = NumberKeyboard.buildLayout(Variant.Accent).last()
        fun textOf(id: String) =
            (bottomRow.single { it.id == id }.appearance as KeyDef.Appearance.Text).displayText
        val half = listOf(
            textOf(KeyIds.Number.NUM_COMMA),
            textOf(KeyIds.Number.NUM_DOT),
            textOf(KeyIds.Number.NUM_AT),
        )
        assertEquals(listOf(",", ".", "@"), half)
        assertEquals(
            listOf("，", "。", "＠"),
            half.map { PunctuationMode.CharacterSet.fullWidth(it) },
        )
        assertEquals(
            half,
            listOf("，", "。", "＠").map { PunctuationMode.CharacterSet.halfWidth(it) },
        )
    }

    @Test
    fun `right column clear and space match reference`() {
        val rows = NumberKeyboard.buildLayout(Variant.Accent)
        val delete = rows[0].last()
        val clear = rows[1].last()
        val space = rows[2].last()
        assertEquals(KeyIds.Number.NUM_DELETE, delete.id)
        assertEquals(KeyboardAction.BackspaceAction, pressActionOf(delete))
        assertEquals(KeyIds.Number.NUM_CLEAR, clear.id)
        assertEquals("清空", (clear.appearance as KeyDef.Appearance.Text).displayText)
        assertEquals(KeyboardAction.ClearAction, pressActionOf(clear))
        assertEquals(KeyIds.Number.NUM_SPACE, space.id)
        assertEquals(KeyboardAction.SpaceAction, pressActionOf(space))
        listOf(delete, clear, space).forEach {
            assertEquals(0.18f, it.appearance.percentWidth)
        }
    }
}
