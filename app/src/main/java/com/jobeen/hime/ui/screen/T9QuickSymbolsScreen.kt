// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.input.t9.T9QuickSymbolPrefs
import com.jobeen.hime.input.t9.T9QuickSymbolStore
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismColors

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
    var showResetConfirm by remember { mutableStateOf(false) }

    fun saveDraft() {
        runCatching {
            val (updated, changed) = T9QuickSymbolStore.replaceSymbolsResult(snapshot, draft)
            if (changed) {
                T9QuickSymbolPrefs.save(context, updated)
                Toast.makeText(context, R.string.t9_quick_symbols_saved, Toast.LENGTH_SHORT).show()
            }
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
        Toast.makeText(context, R.string.t9_quick_symbols_reset_done, Toast.LENGTH_SHORT).show()
    }

    SettingsPageScaffold(
        title = stringResource(R.string.t9_quick_symbols_title),
        onBack = onBack,
    ) {
        Text(
            text = stringResource(R.string.t9_quick_symbols_desc),
            style = MaterialTheme.typography.bodySmall,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp),
        )
        Spacer(Modifier.height(12.dp))
        // 当前符号列＋编辑框收进一张 GroupCard，恢复默认改 NavRow：
        // 原来这几块裸在极光背景上（只有输入框自带玻璃），
        // 「恢复默认」还是一枚无卡片、无箭头、无点按反馈的裸文字按钮。
        GroupCard {
            Text(
                text = stringResource(R.string.t9_quick_symbols_current),
                style = MaterialTheme.typography.bodyMedium,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(top = 12.dp),
            )
            Row(modifier = Modifier.padding(top = 4.dp, bottom = 12.dp)) {
                snapshot.characters.forEach { ch ->
                    Text(
                        text = ch.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            PrismTextField(
                shape = MaterialTheme.shapes.medium,
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.t9_quick_symbols_hint)) },
                trailingIcon = {
                    PrismTextButton(
                        text = stringResource(R.string.t9_quick_symbols_save),
                        onClick = { saveDraft() },
                        enabled = draft.isNotBlank(),
                    )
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
        }
        Spacer(Modifier.height(12.dp))
        GroupCard {
            NavRow(
                title = stringResource(R.string.t9_quick_symbols_reset),
                onClick = { showResetConfirm = true },
            )
        }
        Text(
            text = stringResource(R.string.t9_quick_symbols_note),
            style = MaterialTheme.typography.bodySmall,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
        Spacer(Modifier.height(20.dp))
    }
    // 恢复默认一步确认：文案写明将清空自定义符号、恢复默认 6 个符号。
    if (showResetConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showResetConfirm = false },
            title = stringResource(R.string.t9_quick_symbols_reset_title),
            text = stringResource(R.string.t9_quick_symbols_reset_message),
            confirmText = stringResource(R.string.t9_quick_symbols_reset),
            onConfirm = {
                showResetConfirm = false
                resetToDefault()
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
}
