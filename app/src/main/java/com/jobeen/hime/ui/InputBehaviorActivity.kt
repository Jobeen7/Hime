// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.InputBehaviorScreen

/** 「输入行为」独立页（对齐外部皮肤设置首页第二项）。 */
class InputBehaviorActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        InputBehaviorScreen(onBack = { finish() })
    }
}
