package com.jobeen.hime.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelProvider
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.IdsReverseScreen
import com.jobeen.hime.ui.screen.LanguageLearningScreen
import com.jobeen.hime.ui.screen.MergedMultilangSection
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.RimeAssistantScreen
import com.jobeen.hime.ui.screen.RimeAssistantViewModel
import com.jobeen.hime.ui.screen.RimeScreen
import com.jobeen.hime.ui.screen.SchemaSettingsScreen
import com.jobeen.hime.ui.screen.SchemeToolScreen
import com.jobeen.hime.ui.screen.SchemeUpdateScreen
import com.jobeen.hime.ui.screen.GlassPageRoot
import com.jobeen.hime.ui.screen.SettingsPageScaffold

/**
 * 输入方案页（分类迁移）：父页＋子页。
 * 子页：输入方案／方案更新／RIME／部件反查／外语学习／多语言引擎
 * （多语言门控＋路由／目录／下载／查词，见 MergedMultilangSection）。
 * RIME 子页：部署／同步只走主页 FAB，重置只留关于页。
 */
class SchemaSettingsActivity : ImeActivity() {

    @Composable
    override fun Content() {
        var section by rememberSaveable {
            mutableStateOf(intent.getStringExtra(EXTRA_SECTION))
        }
        // 第七遍 G3-P3-3：切出 rime_assistant 分段时释放助手 holder
        // （关 holder、失效 workspace、重进重新 capture）；与
        // RimeAssistantScreen 共用同一个 Activity 级 ViewModel。
        val rimeAssistantVm = remember(this@SchemaSettingsActivity) {
            ViewModelProvider(this@SchemaSettingsActivity)[RimeAssistantViewModel::class.java]
        }
        var previousSection by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(section) {
            if (previousSection == "rime_assistant" && section != "rime_assistant") {
                rimeAssistantVm.release()
            }
            previousSection = section
        }
        BackHandler(enabled = section != null) { section = null }
        // 液态玻璃：本页所有分支共用玻璃根（极光背景 + 背板录制）。
        GlassPageRoot {
        when (section) {
            "schema" -> SchemaSettingsScreen(onBack = { section = null })
            "scheme_update" -> SchemeUpdateScreen(onBack = { section = null })
            "rime" -> RimeScreen(
                onBack = { section = null },
                onAssistantClick = { section = "rime_assistant" },
            )
            // S3：Rime AI 助手（Compose 屏，不另起 Activity；入口在 RIME 页
            // 与设置搜索，见 MainSettingsCatalog 的 rime_assistant 行）。
            "rime_assistant" -> RimeAssistantScreen(onBack = { section = "rime" })
            "ids_lookup" -> IdsReverseScreen(onBack = { section = null })
            "language_learning" -> LanguageLearningScreen(onBack = { section = null })
            // E3：方案工具页（§3.2-4）挂接。本页无脚手架，宿主以
            // SettingsPageScaffold 包裹（提供顶栏标题与返回、消费
            // 搜索定位标题）。
            "scheme_tool" -> SettingsPageScaffold(
                title = stringResource(R.string.scheme_tool_title),
                onBack = { section = null },
            ) {
                SchemeToolScreen()
            }
            "multilang" -> SettingsPageScaffold(
                title = stringResource(R.string.merged_multilang_title),
                onBack = { section = null },
            ) {
                MergedMultilangSection()
            }
            else -> ParentSectionList(
                title = stringResource(R.string.schema_settings),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.schema_settings),
                        subtitle = stringResource(R.string.row_sub_schema_settings),
                        onClick = { section = "schema" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.schema_update_title),
                        subtitle = stringResource(R.string.row_sub_scheme_update),
                        onClick = { section = "scheme_update" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.rime_title),
                        subtitle = stringResource(R.string.row_sub_rime),
                        onClick = { section = "rime" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.ids_reverse_title),
                        subtitle = stringResource(R.string.row_sub_ids_reverse),
                        onClick = { section = "ids_lookup" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.language_learning_title),
                        subtitle = stringResource(R.string.row_sub_language_learning),
                        onClick = { section = "language_learning" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.scheme_tool_title),
                        subtitle = null,
                        onClick = { section = "scheme_tool" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.merged_multilang_title),
                        subtitle = null,
                        onClick = { section = "multilang" },
                    ),
                ),
            )
        }
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
