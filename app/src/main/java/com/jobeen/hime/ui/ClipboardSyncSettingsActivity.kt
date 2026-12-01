// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.ClipboardSyncSettingsScreen

/** F13 剪贴板跨设备同步设置页宿主（与语音发 AI 设置页同构）。 */
class ClipboardSyncSettingsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        ClipboardSyncSettingsScreen(
            onBack = { finish() },
        )
    }
}
