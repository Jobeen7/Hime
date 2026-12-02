// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.SmartPredictionSettingsScreen

class SmartPredictionSettingsActivity : ImeActivity() {
    private val viewModel: SmartPredictionSettingsViewModel by viewModels()

    @Composable
    override fun Content() {
        SmartPredictionSettingsScreen(viewModel = viewModel, onBack = { finish() })
    }
}
