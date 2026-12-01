// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.TranslationPacksScreen

/** 离线翻译语言包管理页宿主（F12b，设置一级入口 `ai` 下的“离线翻译语言包”行）。 */
class TranslationPacksActivity : ImeActivity() {

    @Composable
    override fun Content() {
        TranslationPacksScreen(
            onBack = { finish() },
        )
    }
}
