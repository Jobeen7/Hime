// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.CommandPanelScreen

/** 工具页的外部皮肤对齐页面宿主：命令面板。 */
class UtilityToolsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        when (intent.getStringExtra(EXTRA_SECTION)) {
            "command_panel" -> CommandPanelScreen(onBack = { finish() })
            else -> finish()
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
