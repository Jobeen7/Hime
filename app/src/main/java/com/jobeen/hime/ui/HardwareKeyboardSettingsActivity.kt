// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.HardwareKeyboardSettingsScreen

/** 硬件键盘设置页宿主（与九宫格快捷符号页同主题口径）。 */
class HardwareKeyboardSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        HardwareKeyboardSettingsScreen(onBack = { finish() })
    }
}
