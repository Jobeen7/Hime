// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.SymbolBarSettingsScreen

/** 左侧符号栏设置页宿主（左竖栏“自定义”入口直达，与键盘设置页内行同页）。 */
class SymbolBarSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        SymbolBarSettingsScreen(onBack = { finish() })
    }
}
