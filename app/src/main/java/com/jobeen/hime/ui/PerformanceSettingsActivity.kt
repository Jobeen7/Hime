// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.PerformanceSettingsScreen

class PerformanceSettingsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        PerformanceSettingsScreen(
            onBack = { finish() },
        )
    }
}
