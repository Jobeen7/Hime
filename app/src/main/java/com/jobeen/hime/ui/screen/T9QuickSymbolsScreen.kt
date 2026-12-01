// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.input.t9.T9QuickSymbolPrefs
import com.jobeen.hime.input.t9.T9QuickSymbolStore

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
    var invalid by remember { mutableStateOf(false) }

    fun saveDraft() {
        runCatching {
            val (updated, changed) = T9QuickSymbolStore.replaceSymbolsResult(snapshot, draft)
            if (changed) T9QuickSymbolPrefs.save(context, updated)
            snapshot = updated
            invalid = false
        }.onFailure {
            invalid = true
        }
    }

    fun resetToDefault() {
        val updated = T9QuickSymbolStore.replaceSymbolsResult(
            snapshot, T9QuickSymbolStore.DEFAULT_SYMBOLS,
        ).first
        T9QuickSymbolPrefs.save(context, updated)
        snapshot = updated
        draft = updated.symbols
        invalid = false
    }

    SettingsPageScaffold(
        title = stringResource(R.string.t9_quick_symbols_title),
        onBack = onBack,
    ) {
        Text(
            text = stringResource(R.string.t9_quick_symbols_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
        Text(
            text = stringResource(R.string.t9_quick_symbols_current),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall),
        )
        Row(modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.gapSmall)) {
            snapshot.characters.forEach { ch ->
                Text(
                    text = ch.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(end = SettingsMetrics.Spacing.rowGap),
                )
            }
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
        OutlinedTextField(
            shape = MaterialTheme.shapes.medium,
            value = draft,
            onValueChange = { draft = it },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.t9_quick_symbols_hint)) },
            trailingIcon = {
                TextButton(
                    onClick = { saveDraft() },
                    enabled = draft.isNotBlank(),
                ) {
                    Text(stringResource(R.string.t9_quick_symbols_save))
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { saveDraft() }),
            isError = invalid,
            supportingText = if (invalid) {
                { Text(stringResource(R.string.t9_quick_symbols_invalid)) }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { resetToDefault() }) {
            Text(stringResource(R.string.t9_quick_symbols_reset))
        }
        Text(
            text = stringResource(R.string.t9_quick_symbols_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = SettingsMetrics.Spacing.gapSmall, top = SettingsMetrics.Spacing.touchSpacing),
        )
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
    }
}
