// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.NeuralRerankSettingsScreen

/** 长句重排设置页宿主（E07）。 */
class NeuralRerankSettingsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        NeuralRerankSettingsScreen(onBack = { finish() })
    }
}
