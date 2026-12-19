// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 九宫格左侧符号栏：无候选时喂用户符号列（默认 16）＋末尾“自定义”
 * 入口（共 17 项，入口随列表一起滑、滑到底才看见，点开左侧符号栏
 * 设置页）；符号按标点模式换算后显示与提交，入口不提交符号。
 * 有候选时喂拼音候选的分支在键盘视图层，本模块单测无视图运行时，
 * 只测喂项的纯构建（与 T14AuxBarWiringTest 同口径）。
 */
class T9SidePanelWiringTest {

    private fun labels(defs: List<KeyDef>): List<String> =
        defs.map { (it.appearance as KeyDef.Appearance.Text).displayText }

    private fun pressAction(def: KeyDef): KeyboardAction =
        def.behaviors.filterIsInstance<KeyDef.Behavior.Press>().single().action

    @Test
    fun defaultSymbols_sixteenPlusCustomEntrySeventeenth() {
        val defs = SidePanelSymbols.items(
            UserSymbolBarOps.DEFAULT_SYMBOLS,
            PunctuationMode.FullWidth,
        )
        assertEquals(17, defs.size)
        // 显示与提交按标点模式换算（全角态 & 出 ＆ 等），与默认列逐项对应。
        val displays = UserSymbolBarOps.sidePanelSymbols(
            UserSymbolBarOps.DEFAULT_SYMBOLS,
            PunctuationMode.FullWidth,
        )
        assertEquals(displays, labels(defs.dropLast(1)))
        defs.dropLast(1).forEachIndexed { i, def ->
            val appearance = def.appearance as KeyDef.Appearance.Text
            assertEquals(15f, appearance.textSize)
            assertEquals(KeyDef.Appearance.Variant.Alternative, appearance.variant)
            assertEquals(
                KeyboardAction.CommitAction(displays[i]),
                pressAction(def),
            )
        }
        val entry = defs.last()
        val entryAppearance = entry.appearance as KeyDef.Appearance.Text
        assertEquals("⊕\n自定义", entryAppearance.displayText)
        assertEquals(12f, entryAppearance.textSize)
        assertEquals(KeyDef.Appearance.Variant.Normal, entryAppearance.variant)
        assertEquals(
            KeyboardAction.OpenSymbolBarSettingsAction(SymbolBarKind.T9),
            pressAction(entry),
        )
    }

    @Test
    fun customSymbols_followUserListAndPunctuationMode() {
        // 用户改列即跟变；半角模式符号换算、入口文案不变。
        val defs = SidePanelSymbols.items(listOf("，", "★"), PunctuationMode.HalfWidth)
        assertEquals(listOf(",", "★", "⊕\n自定义"), labels(defs))
        assertEquals(KeyboardAction.CommitAction(","), pressAction(defs[0]))
    }


    @Test
    fun customEntryLabel_alwaysTwoLines() {
        assertEquals("⊕\n自定义", customEntryLabel())
    }
}
