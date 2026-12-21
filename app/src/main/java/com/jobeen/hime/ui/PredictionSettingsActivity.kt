package com.jobeen.hime.ui

import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.CandidateSettingsScreen
import com.jobeen.hime.ui.screen.ContactsSettingsScreen
import com.jobeen.hime.ui.screen.LearnedWordsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.rememberSectionNav
import com.jobeen.hime.ui.screen.SmartLearningScreen
import com.jobeen.hime.ui.screen.SmartPredictionSettingsScreen

/** 候选与预测页（分类迁移）：父页＋子页（候选词／智能预测／联系人联想）。 */
class PredictionSettingsActivity : ImeActivity() {
    private val viewModel: SmartPredictionSettingsViewModel by viewModels()

    @Composable
    override fun Content() {
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            "candidates" -> CandidateSettingsScreen(onBack = { nav.back { finish() } })
            "smart_prediction" -> SmartPredictionSettingsScreen(
                viewModel = viewModel,
                onBack = { nav.back { finish() } },
            )
            "contacts" -> ContactsSettingsScreen(onBack = { nav.back { finish() } })
            // E3：词库自学习页（§3.2-1）挂接——总开关开即排定定期任务
            // （LearningScheduler.schedule 唯一调用方，挂接前无法被排程）。
            // onManageLearnedWords 是该页头注写明的接线点：已学词子页
            // 同 Activity 内分段，不另起 Activity。
            "smart_learning" -> SmartLearningScreen(
                onBack = { nav.back { finish() } },
                onManageLearnedWords = { nav.open("smart_learning_words") },
            )
            "smart_learning_words" -> LearnedWordsScreen(
                onBack = { nav.back { finish() } },
            )
            else -> ParentSectionList(
                title = stringResource(R.string.catalog_candidates_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.prediction_candidates),
                        subtitle = stringResource(R.string.row_sub_candidates),
                        onClick = { nav.open("candidates") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.smart_prediction_title),
                        subtitle = stringResource(R.string.row_sub_smart_prediction),
                        onClick = { nav.open("smart_prediction") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.contacts_title),
                        subtitle = stringResource(R.string.row_sub_contacts),
                        onClick = { nav.open("contacts") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.smart_learning_title),
                        subtitle = null,
                        onClick = { nav.open("smart_learning") },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
