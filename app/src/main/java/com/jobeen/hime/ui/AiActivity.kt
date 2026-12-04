// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.AddonSettingsScreen
import com.jobeen.hime.ui.screen.AiSettingsScreen
import com.jobeen.hime.ui.screen.MergedAssistantSection
import com.jobeen.hime.ui.screen.NeuralRerankSettingsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.SettingsPageScaffold

/** 命令面板页（分类迁移）：父页＋子页（命令面板／扩展／长句重排／智能助手）。 */
class AiActivity : ImeActivity() {

    @Composable
    override fun Content() {
        var section by rememberSaveable {
            mutableStateOf(intent.getStringExtra(EXTRA_SECTION))
        }
        BackHandler(enabled = section != null) { section = null }
        when (section) {
            "ai" -> AiSettingsScreen(onBack = { section = null })
            "addon_api" -> AddonSettingsScreen(onBack = { section = null })
            "neural_rerank" -> NeuralRerankSettingsScreen(onBack = { section = null })
            "assistant" -> SettingsPageScaffold(
                title = stringResource(R.string.merged_assistant_title),
                onBack = { section = null },
            ) {
                MergedAssistantSection()
            }
            else -> ParentSectionList(
                title = stringResource(R.string.ai_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.ai_title),
                        subtitle = stringResource(R.string.row_sub_ai),
                        onClick = { section = "ai" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.addon_title),
                        subtitle = stringResource(R.string.row_sub_addon),
                        onClick = { section = "addon_api" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.neural_rerank_title),
                        subtitle = stringResource(R.string.row_sub_neural_rerank),
                        onClick = { section = "neural_rerank" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.merged_assistant_title),
                        subtitle = null,
                        onClick = { section = "assistant" },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
