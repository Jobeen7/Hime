package com.jobeen.hime.ui

import android.content.Intent
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ExternalRimeDirScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow

/** 文件页（分类迁移）：父页＋子页（方案文件／外部目录）。 */
class FilesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        var section by rememberSaveable {
            mutableStateOf(intent.getStringExtra(EXTRA_SECTION))
        }
        BackHandler(enabled = section != null) { section = null }
        when (section) {
            "external_dir" -> ExternalRimeDirScreen(onBack = { section = null })
            else -> ParentSectionList(
                title = stringResource(R.string.schema_files),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.files_scheme_title),
                        subtitle = stringResource(R.string.row_sub_files),
                        onClick = { openSchemeFiles() },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.external_rime_dir_title),
                        subtitle = stringResource(R.string.row_sub_external_rime_dir),
                        onClick = { section = "external_dir" },
                    ),
                ),
            )
        }
    }

    /** 方案文件入口：浏览目录根（不是选单个文件）；无处理方时 Toast。 */
    private fun openSchemeFiles() {
        val intent = Intent(
            Intent.ACTION_VIEW,
            DocumentsContract.buildRootUri(
                AppFilesDocumentsProvider.AUTHORITY,
                AppFilesDocumentsProvider.ROOT_ID,
            ),
        )
        if (intent.resolveActivity(packageManager) == null) {
            Toast.makeText(
                this,
                R.string.schema_files_no_handler,
                Toast.LENGTH_SHORT,
            ).show()
        } else {
            runCatching { startActivity(intent) }.onFailure {
                Toast.makeText(
                    this,
                    R.string.schema_files_no_handler,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
