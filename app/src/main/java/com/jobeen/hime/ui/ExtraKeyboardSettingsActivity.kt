// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.ExtraKeyboardSettingsScreen

/** 「更多键盘设置」独立页（Hime 独有功能入口）。 */
class ExtraKeyboardSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        ExtraKeyboardSettingsScreen(onBack = { finish() })
    }
}
