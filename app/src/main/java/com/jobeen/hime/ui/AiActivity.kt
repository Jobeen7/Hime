// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.AiSettingsScreen
import com.jobeen.hime.ui.screen.AiThemeAssistantPage
import com.jobeen.hime.ui.screen.MergedAssistantSection
import com.jobeen.hime.ui.screen.NeuralRerankSettingsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.rememberSectionNav
import com.jobeen.hime.ui.screen.SettingsPageScaffold

/** 命令面板页（分类迁移）：父页＋子页（命令面板／长句重排／智能助手）。 */
class AiActivity : ImeActivity() {

    @Composable
    override fun Content() {
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            "ai" -> AiSettingsScreen(onBack = { nav.back { finish() } })
            "neural_rerank" -> NeuralRerankSettingsScreen(onBack = { nav.back { finish() } })
            "assistant" -> SettingsPageScaffold(
                title = stringResource(R.string.merged_assistant_title),
                onBack = { nav.back { finish() } },
            ) {
                MergedAssistantSection()
            }
            // E3：AI 主题助手页（§3.2-2）挂接。本页无脚手架，宿主以
            // SettingsPageScaffold 包裹（提供顶栏标题与返回、消费
            // 搜索定位标题）；页内自带“返回”按钮与之并存，待 Lee
            // 新设置页落地后复核。
            "ai_theme_assistant" -> SettingsPageScaffold(
                title = stringResource(R.string.ai_theme_assistant_title),
                onBack = { nav.back { finish() } },
            ) {
                AiThemeAssistantPage(onBack = { nav.back { finish() } })
            }
            else -> ParentSectionList(
                title = stringResource(R.string.ai_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.ai_title),
                        subtitle = stringResource(R.string.row_sub_ai),
                        onClick = { nav.open("ai") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.neural_rerank_title),
                        subtitle = stringResource(R.string.row_sub_neural_rerank),
                        onClick = { nav.open("neural_rerank") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.merged_assistant_title),
                        subtitle = null,
                        onClick = { nav.open("assistant") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.ai_theme_assistant_title),
                        subtitle = null,
                        onClick = { nav.open("ai_theme_assistant") },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
