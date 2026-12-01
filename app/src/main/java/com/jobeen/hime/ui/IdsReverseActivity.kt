// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.IdsReverseScreen

/** 部件反查 IDS 设置页宿主（E08，与九宫格快捷符号页同主题口径）。 */
class IdsReverseActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        IdsReverseScreen(onBack = { finish() })
    }
}
