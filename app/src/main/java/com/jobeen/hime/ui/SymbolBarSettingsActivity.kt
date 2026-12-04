// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.SymbolBarSettingsScreen
import com.jobeen.hime.ui.screen.T9QuickSymbolsScreen

/** 符号栏页（分类迁移）：父页＋子页（符号栏／九宫格快捷符号）。 */
class SymbolBarSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        var section by rememberSaveable {
            mutableStateOf(intent.getStringExtra(EXTRA_SECTION))
        }
        BackHandler(enabled = section != null) { section = null }
        when (section) {
            "symbol_bar" -> SymbolBarSettingsScreen(onBack = { section = null })
            "t9_quick_symbols" -> T9QuickSymbolsScreen(onBack = { section = null })
            else -> ParentSectionList(
                title = stringResource(R.string.symbol_bar_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.symbol_bar_title),
                        subtitle = stringResource(R.string.row_sub_symbol_bar),
                        onClick = { section = "symbol_bar" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.t9_quick_symbols_title),
                        subtitle = stringResource(R.string.row_sub_t9_quick_symbols),
                        onClick = { section = "t9_quick_symbols" },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
