// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.jobeen.hime.R
import com.jobeen.hime.input.t9.T9QuickSymbolPrefs
import com.jobeen.hime.input.t9.T9QuickSymbolStore
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.RestoreDefaultsRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.TextInputRow

/**
 * 九宫格快捷符号设置页（C18）：
 *
 * - 整列编辑：一个输入框改整列符号串（1–12 个不重复的单字符号），
 *   保存时经 [T9QuickSymbolStore] 校验，非法不存、红字提示；
 * - 当前符号列逐字预览；恢复默认回 "，。？！、…"；
 * - 改动即改即存，下次点九宫格句号键即用新列表（键盘侧每次
 *   点按现读偏好，不缓存旧列）。
 */
@Composable
fun T9QuickSymbolsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(T9QuickSymbolPrefs.load(context)) }
    var draft by remember { mutableStateOf(snapshot.symbols) }
    // 校验文案在组合顶层预取（validator 在提交回调里调用，不能再调
    // stringResource；与原 supportingText 同文案）。
    val invalidText = stringResource(R.string.t9_quick_symbols_invalid)

    fun saveDraft() {
        runCatching {
            val (updated, changed) = T9QuickSymbolStore.replaceSymbolsResult(snapshot, draft)
            if (changed) T9QuickSymbolPrefs.save(context, updated)
            snapshot = updated
        }
    }

    fun resetToDefault() {
        val updated = T9QuickSymbolStore.replaceSymbolsResult(
            snapshot, T9QuickSymbolStore.DEFAULT_SYMBOLS,
        ).first
        T9QuickSymbolPrefs.save(context, updated)
        snapshot = updated
        draft = updated.symbols
    }

    SettingsPageScaffold(
        title = stringResource(R.string.t9_quick_symbols_title),
        onBack = onBack,
    ) {
        // 每页首行：恢复本页默认（回 "，。？！、…"，接原底部恢复默认入口）。
        GroupCard {
            RestoreDefaultsRow(onRestore = { resetToDefault() })
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
        SettingsGroup(title = stringResource(R.string.t9_quick_symbols_current)) {
            Text(
                text = stringResource(R.string.t9_quick_symbols_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
            Row(modifier = Modifier.padding(top = SettingsMetrics.Spacing.gapSmall)) {
                snapshot.characters.forEach { ch ->
                    Text(
                        text = ch.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(end = SettingsMetrics.Spacing.rowGap),
                    )
                }
            }
        }
        SettingsGroup(title = stringResource(R.string.t9_quick_symbols_edit)) {
            // 整列编辑：文本输入行（§四.7），点完成即校验保存，
            // 非法值不落盘、保留原值并提示合法范围。
            TextInputRow(
                title = stringResource(R.string.t9_quick_symbols_edit),
                value = draft,
                onValueChange = { draft = it },
                placeholder = stringResource(R.string.t9_quick_symbols_hint),
                validator = {
                    runCatching {
                        T9QuickSymbolStore.replaceSymbolsResult(snapshot, it)
                    }.exceptionOrNull()?.let { invalidText }
                },
                onCommit = { saveDraft() },
            )
        }
        Text(
            text = stringResource(R.string.t9_quick_symbols_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
    }
}
