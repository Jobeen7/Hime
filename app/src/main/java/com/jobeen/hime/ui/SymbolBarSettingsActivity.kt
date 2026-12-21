// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.skin.symbol.SymbolBarKind
import com.jobeen.hime.ui.screen.SymbolBarSettingsScreen

/** 左侧符号栏设置页宿主（左竖栏“自定义”入口直达，EXTRA_KIND 定进哪份列表）。 */
class SymbolBarSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        val kind = if (intent?.getStringExtra(EXTRA_KIND) == SymbolBarKind.NUMBER.name) {
            SymbolBarKind.NUMBER
        } else {
            SymbolBarKind.T9
        }
        SymbolBarSettingsScreen(onBack = { finish() }, kind = kind)
    }

    companion object {
        const val EXTRA_KIND = "symbol_bar_kind"
    }
}
