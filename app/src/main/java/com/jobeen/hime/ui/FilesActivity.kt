package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ExternalRimeDirScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.rememberSectionNav
import com.jobeen.hime.ui.settings.RimeFileBrowserContent

/** 文件页（分类迁移）：父页＋子页（方案文件／外部目录）。 */
class FilesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            // 方案文件应用内直达文件浏览（根为用户数据目录）。
            // 旧实现以外部 Intent 打开文档根 URI，系统无处理方、
            // 点了打不开，不再外跳。
            "scheme_files" -> RimeFileBrowserContent(onBack = { nav.back { finish() } })
            "external_dir" -> ExternalRimeDirScreen(onBack = { nav.back { finish() } })
            else -> ParentSectionList(
                title = stringResource(R.string.schema_files),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.files_scheme_title),
                        subtitle = stringResource(R.string.row_sub_files),
                        onClick = { nav.open("scheme_files") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.external_rime_dir_title),
                        subtitle = stringResource(R.string.row_sub_external_rime_dir),
                        onClick = { nav.open("external_dir") },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
