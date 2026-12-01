// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.input.panel.menu.KeyboardMenuConfigOps
import com.jobeen.hime.input.panel.menu.KeyboardMenuEntries
import com.jobeen.hime.input.panel.menu.SharedPrefsKeyboardMenuStore

/**
 * 键盘菜单管理页（WO52 12-⑨，复用工具栏／符号栏模式，不另写一套管理 UI）：
 *
 * - 列表即菜单顺序：每行标签＋上移／下移／删除（符号栏设置页同款行）；
 * - 下方“可添加”列出未进菜单的入口，点即追加到末尾；
 * - 全部改动即改即存，下次打开键盘菜单时生效；删光后菜单为空
 *   （C-L-40，不再回落默认），底部“恢复默认”回 16 项。
 * 排布（411dp 真机宽）：标签占剩余宽，上移／下移／删除各 48dp，
 * 一行共 144dp＋标签，放得下。
 */
@Composable
fun KeyboardMenuSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { SharedPrefsKeyboardMenuStore(context) }
    var ids by remember { mutableStateOf(store.load()) }

    fun persist(next: List<String>) {
        ids = KeyboardMenuConfigOps.resolve(next)
        store.save(ids)
    }

    SettingsPageScaffold(
        title = stringResource(R.string.keyboard_menu_title),
        onBack = onBack,
    ) {
        Text(
            text = stringResource(R.string.keyboard_menu_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.gapSmall),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
        Column {
            ids.forEachIndexed { index, id ->
                // 本页无拖拽，只有上下移动按钮（ReorderRow 的按钮备选形态，
                // showHandle = false，不画拖动手柄）。
                ScreenComponent.ReorderRow(
                    title = stringResource(KeyboardMenuEntries.labelRes(id)),
                    index = index,
                    count = ids.size,
                    onMoveUp = { persist(KeyboardMenuConfigOps.move(ids, index, index - 1)) },
                    onMoveDown = { persist(KeyboardMenuConfigOps.move(ids, index, index + 1)) },
                    onDelete = { persist(KeyboardMenuConfigOps.remove(ids, id)) },
                    showHandle = false,
                )
                if (index < ids.lastIndex) {
                    HorizontalDivider()
                }
            }
        }
        val addable = KeyboardMenuConfigOps.defaultIds().filter { it !in ids }
        if (addable.isNotEmpty()) {
            Text(
                text = stringResource(R.string.keyboard_menu_addable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.pageMargin),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.gapSmall),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.touchSpacing),
            ) {
                addable.forEach { id ->
                    TextButton(
                        onClick = { persist(KeyboardMenuConfigOps.add(ids, id)) },
                    ) {
                        Text(stringResource(KeyboardMenuEntries.labelRes(id)))
                    }
                }
            }
        }
        Text(
            text = stringResource(R.string.keyboard_menu_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.pageMargin),
        )
        // C-L-40：恢复默认入口（删光后菜单为空，点此回 16 项默认菜单）。
        TextButton(
            onClick = { persist(KeyboardMenuConfigOps.defaultIds()) },
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.touchSpacing),
        ) {
            Text(stringResource(R.string.reset_default))
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
    }
}
