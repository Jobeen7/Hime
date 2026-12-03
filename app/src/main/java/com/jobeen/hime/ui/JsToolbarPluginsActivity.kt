// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.JsToolbarPluginsScreen

class JsToolbarPluginsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        JsToolbarPluginsScreen(
            onBack = { finish() },
        )
    }
}
