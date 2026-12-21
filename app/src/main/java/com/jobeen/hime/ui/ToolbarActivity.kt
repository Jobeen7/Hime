// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.JsToolbarPluginsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.rememberSectionNav
import com.jobeen.hime.ui.screen.ToolbarScreen

/** 工具栏页（分类迁移）：父页＋子页（工具栏／JS 插件）。 */
class ToolbarActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            "toolbar" -> ToolbarScreen(onBack = { nav.back { finish() } })
            "js_toolbar_plugins" -> JsToolbarPluginsScreen(onBack = { nav.back { finish() } })
            else -> ParentSectionList(
                title = stringResource(R.string.toolbar_title),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.toolbar_title),
                        subtitle = stringResource(R.string.toolbar_settings_desc),
                        onClick = { nav.open("toolbar") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.js_plugins_title),
                        subtitle = stringResource(R.string.row_sub_js_toolbar_plugins),
                        onClick = { nav.open("js_toolbar_plugins") },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
