// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.LanguageLearningScreen

/** 外语学习设置页宿主（E04，与部件反查页同主题口径）。 */
class LanguageLearningActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        LanguageLearningScreen(onBack = { finish() })
    }
}
