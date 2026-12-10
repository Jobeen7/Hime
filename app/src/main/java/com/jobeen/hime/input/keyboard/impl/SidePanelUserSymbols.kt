// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.UserSymbolBarOps
import com.jobeen.hime.skin.symbol.UserSymbolBarStore

/**
 * 左竖栏用户符号项（M1：原 T9/Compact/Generic 三处同形 symbolItemDefs /
 * t9PanelItems 的唯一实现，以 Compact 的按标点模式缓存版为准）。
 *
 * 用户 16 符号按标点模式换算后显示与提交（半角模式出半角标点，全角
 * 模式出全角标点）＋末尾“自定义”入口（共 17 项，可滑），构造走
 * [SymbolKeyboard.buildSidePanelItemDefs]（单项见
 * [SymbolKeyboard.sidePanelItemDef]）。
 *
 * 缓存：按标点模式两份（全角／半角）。每份记下构建时的原始符号列；
 * 用户改符号栏后符号列变化即失效重建，只标点模式变化不丢另一份。
 */
internal class SidePanelUserSymbols(private val store: UserSymbolBarStore) {

    private val cache =
        mutableMapOf<PunctuationMode, Pair<List<String>, List<KeyDef>>>()

    fun items(mode: PunctuationMode): List<KeyDef> {
        val symbols = store.load().symbols
        val cached = cache[mode]
        if (cached != null && cached.first == symbols) return cached.second
        val displays = symbols.map { UserSymbolBarOps.displaySymbol(it, mode) }
        val defs = SymbolKeyboard.buildSidePanelItemDefs(displays)
        cache[mode] = symbols to defs
        return defs
    }
}
