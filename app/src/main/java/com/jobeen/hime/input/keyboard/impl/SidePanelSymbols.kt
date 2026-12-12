// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import android.content.Context
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarOps

/**
 * 左竖栏用户符号列：用户自填符号列（默认 16）按标点模式换算后
 * 显示与提交，末尾跟“自定义”入口（共 17 项，点开左侧符号栏
 * 设置页，键盘设置页内亦有同一入口），T9/Compact/Generic/符号
 * 键盘共用。缓存按（符号列，标点模式）记，用户改列即失效。
 * 上方符号条已删、不恢复，本列只管左侧竖栏。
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
}
