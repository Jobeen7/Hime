// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.PoetryScreen

/** 诗词提示设置页宿主（E03，与部件反查页同主题口径）。 */
class PoetryActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        PoetryScreen(onBack = { finish() })
    }
}
