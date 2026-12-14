// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.skin.symbol.UserSymbolBarOps

/**
 * 左竖栏用户符号列：中文九键列（默认 16）按标点模式换算后显示
 * 与提交，末尾跟“自定义”入口（共 17 项），T9/Compact/Generic/
 * 符号键盘共用；数字键盘列独立一份（默认计算器符号，不走全角
 * 换算，* 显示 ×、/ 显示 ÷ 且上屏同字形），末尾入口进数字列表
 * 编辑器。两份数据各改各的，只共用编辑器 UI 与本构建。缓存按
 * 符号列记，用户改列即失效。上方符号条已删、不恢复。
 */
internal object SidePanelSymbols {

    private val cache = mutableMapOf<Pair<List<String>, PunctuationMode>, List<KeyDef>>()

    fun items(context: Context, mode: PunctuationMode): List<KeyDef> =
        items(SharedPrefsUserSymbolBarStore(context).load().symbols, mode)

    fun items(symbols: List<String>, mode: PunctuationMode): List<KeyDef> {
        return cache.getOrPut(symbols to mode) {
            SymbolKeyboard.buildSidePanelItemDefs(
                UserSymbolBarOps.sidePanelSymbols(symbols, mode),
            )
        }
    }

    fun displaySymbol(symbol: String, mode: PunctuationMode): String =
        UserSymbolBarOps.displaySymbol(symbol, mode)

    private val numberCache = mutableMapOf<List<String>, List<KeyDef>>()

    /** 数字键盘左竖栏项：数字独立符号列＋末尾“自定义”入口。 */
    fun numberItems(context: Context): List<KeyDef> =
        numberItems(SharedPrefsUserSymbolBarStore.numberStore(context).load().symbols)

    fun numberItems(symbols: List<String>): List<KeyDef> {
        return numberCache.getOrPut(symbols) {
            SymbolKeyboard.buildSidePanelItemDefs(
                UserSymbolBarOps.numberDisplaySymbols(symbols),
                SymbolBarKind.NUMBER,
            )
        }
    }
}
