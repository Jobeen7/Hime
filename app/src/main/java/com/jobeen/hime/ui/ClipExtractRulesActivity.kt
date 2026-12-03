// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.ClipExtractRulesScreen

/** G02 F13 自定义提取规则管理页宿主（与剪贴板跨设备同步设置页同构）。 */
class ClipExtractRulesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        ClipExtractRulesScreen(
            onBack = { finish() },
        )
    }
}
