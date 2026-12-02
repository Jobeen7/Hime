// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.KbScreenshotScreen

/** 键盘内截图设置页宿主（E02，与部件反查页同主题口径）。 */
class KbScreenshotActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        KbScreenshotScreen(onBack = { finish() })
    }
}
