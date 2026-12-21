// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.SoundHapticsScreen

/** 「按键音与震动」独立页（对齐外部皮肤设置首页第三项）。 */
class SoundHapticsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        SoundHapticsScreen(onBack = { finish() })
    }
}
