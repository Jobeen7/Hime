// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.DictImportScreen

/** F01 词库导入页宿主（与九宫格快捷符号页同主题口径）。 */
class DictImportActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        DictImportScreen(onBack = { finish() })
    }
}
