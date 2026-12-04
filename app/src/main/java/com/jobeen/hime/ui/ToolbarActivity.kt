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
import com.jobeen.hime.ui.screen.JsToolbarPluginsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.ToolbarScreen

/** 工具栏页（分类迁移）：父页＋子页（工具栏／JS 插件）。 */
class ToolbarActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        var section by rememberSaveable {
            mutableStateOf(intent.getStringExtra(EXTRA_SECTION))
        }
        BackHandler(enabled = section != null) { section = null }
        when (section) {
            "toolbar" -> ToolbarScreen(onBack = { section = null })
            "js_toolbar_plugins" -> JsToolbarPluginsScreen(onBack = { section = null })
            else -> ParentSectionList(
                title = stringResource(R.string.toolbar_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.toolbar_title),
                        subtitle = stringResource(R.string.toolbar_settings_desc),
                        onClick = { section = "toolbar" },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.js_plugins_title),
                        subtitle = stringResource(R.string.row_sub_js_toolbar_plugins),
                        onClick = { section = "js_toolbar_plugins" },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
