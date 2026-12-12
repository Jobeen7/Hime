package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ClipExtractRulesScreen
import com.jobeen.hime.ui.screen.ClipboardScreen
import com.jobeen.hime.ui.screen.ClipboardSyncSettingsScreen
import com.jobeen.hime.ui.screen.ParentSectionList
import com.jobeen.hime.ui.screen.ParentSectionRow
import com.jobeen.hime.ui.screen.rememberSectionNav

/**
 * 剪贴板页（分类迁移）：父页＋子页（剪贴板／跨设备同步／自定义提取规则）。
 *
 * deep link 落点：`clipboard?id=<id>` 由 `hime://` 路由携 id 调起本页
 * （[EXTRA_CLIPBOARD_ID]），本页按 id 打开历史列表并定位到该条
 * （高亮＋滚动到该条）；id 查不到时给明确提示、不崩溃；不带 id
 * 时只打开设置页（与原来一致）。
 */
class ClipboardActivity : ImeActivity() {
    @Composable
    override fun Content() {
        val clipboardId = intent.getLongExtra(EXTRA_CLIPBOARD_ID, -1L)
        val nav = rememberSectionNav(intent.getStringExtra(EXTRA_SECTION)) { finish() }
        val section = nav.current
        when (section) {
            "clipboard_sync" -> ClipboardSyncSettingsScreen(onBack = { nav.back { finish() } })
            "clip_rules" -> ClipExtractRulesScreen(onBack = { nav.back { finish() } })
            "clipboard" -> ClipboardScreen(
                onBack = { nav.back { finish() } },
                initialClipboardId = clipboardId,
            )
            else -> ParentSectionList(
                title = stringResource(R.string.clipboard_manager),
                onBack = { finish() },
                rows = listOf(
                    ParentSectionRow(
                        title = stringResource(R.string.clipboard_manager),
                        subtitle = stringResource(R.string.row_sub_clipboard),
                        onClick = { nav.open("clipboard") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.clipboard_sync_title),
                        subtitle = stringResource(R.string.clipboard_sync_sub),
                        onClick = { nav.open("clipboard_sync") },
                    ),
                    ParentSectionRow(
                        title = stringResource(R.string.clip_extract_rules_title),
                        subtitle = null,
                        onClick = { nav.open("clip_rules") },
                    ),
                ),
            )
        }
    }

    companion object {
        const val EXTRA_CLIPBOARD_ID = "clipboard_id"
        const val EXTRA_SECTION = "section"
    }
}
