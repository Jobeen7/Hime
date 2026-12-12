// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.T9QuickSymbolsScreen

/** 九宫格快捷符号页：设置页签直达。 */
class T9QuickSymbolsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        T9QuickSymbolsScreen(onBack = { finish() })
    }
}
