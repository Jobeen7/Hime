// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismHairline
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.alpha
import com.jobeen.hime.ui.theme.prism.prismColors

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
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
        // 整页原来一行卡都没有：列表裸在极光背景上（只有 PrismHairline 分隔线）。
        // 收进 GroupCard，行内标题不再自带 12dp 左缩（卡已给 24dp）。
        GroupCard {
            ids.forEachIndexed { index, id ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(KeyboardMenuEntries.labelRes(id)),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(if (index > 0) 1f else 0.4f)
                            .clickable(enabled = index > 0) { persist(KeyboardMenuConfigOps.move(ids, index, index - 1)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.toolbar_move_up),
                            tint = prismColors.secondaryLabel,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .alpha(if (index < ids.lastIndex) 1f else 0.4f)
                            .clickable(enabled = index < ids.lastIndex) { persist(KeyboardMenuConfigOps.move(ids, index, index + 1)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.toolbar_move_down),
                            tint = prismColors.secondaryLabel,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clickable { persist(KeyboardMenuConfigOps.remove(ids, id)) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.symbol_bar_delete),
                            // Jime 口径：行内动作图标统一次级层色，不用 error 红
                            // （红色留给破坏性确认框，列表里一片红反而喧宾夺主）。
                            tint = prismColors.secondaryLabel,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                if (index < ids.lastIndex) {
                    PrismHairline()
                }
            }
        }
        val addable = KeyboardMenuConfigOps.defaultIds().filter { it !in ids }
        if (addable.isNotEmpty()) {
            Text(
                text = stringResource(R.string.keyboard_menu_addable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 16.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, top = 8.dp),
            ) {
                addable.forEach { id ->
                    PrismTextButton(
                        text = stringResource(KeyboardMenuEntries.labelRes(id)),
                        onClick = { persist(KeyboardMenuConfigOps.add(ids, id)) },
                    )
                }
            }
        }
        Text(
            text = stringResource(R.string.keyboard_menu_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp),
        )
        // C-L-40：恢复默认入口（删光后菜单为空，点此回 16 项默认菜单）。
        PrismTextButton(
            text = stringResource(R.string.reset_default),
            onClick = { persist(KeyboardMenuConfigOps.defaultIds()) },
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        Spacer(Modifier.height(20.dp))
    }
}
