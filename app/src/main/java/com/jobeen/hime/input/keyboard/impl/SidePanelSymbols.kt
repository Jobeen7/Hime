// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.impl

import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyDef

/**
 * 左竖栏固定符号列：16 个常用符号，显示与提交按标点模式换算
 * （半角模式出半角标点，全角模式出全角标点；非标点原样）。
 * 换算口径用 PunctuationMode.CharacterSet；「…」↔「...」配对，
 * 「、」↔「､」（U+FF64 半角顿号）。
 */
internal object SidePanelSymbols {

    val SYMBOLS: List<String> = listOf(
        "，", "。", "？", "！", "…", "～", "、", "=", "+",
        "-", "*", "/", "%", "#", "@", "&",
    )

    private val cache = mutableMapOf<PunctuationMode, List<KeyDef>>()

    fun items(mode: PunctuationMode): List<KeyDef> =
        cache.getOrPut(mode) {
            SymbolKeyboard.buildSidePanelItemDefs(SYMBOLS.map { displaySymbol(it, mode) })
        }

    fun displaySymbol(symbol: String, mode: PunctuationMode): String =
        when (mode) {
            PunctuationMode.HalfWidth -> when (symbol) {
                "…" -> "..."
                else -> PunctuationMode.CharacterSet.halfWidth(symbol)
            }
            PunctuationMode.FullWidth -> when (symbol) {
                "..." -> "…"
                else -> PunctuationMode.CharacterSet.fullWidth(symbol)
            }
        }
}
