// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.AddonSettingsScreen

/** 扩展设置页宿主（与剪贴板同步设置页同主题口径）。 */
class AddonSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        AddonSettingsScreen(onBack = { finish() })
    }
}
