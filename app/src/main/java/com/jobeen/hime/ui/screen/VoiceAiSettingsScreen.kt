// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.VoiceToAiPrefs
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch

/**
 * 「语音发 AI」设置页（E10）：按住空格说话 → 识别完 → 如果已经
 * 进了某个 AI 模式，就把这段文字连同当前模式一起发给 AI，结果
 * 追加在原文后面；没进模式就和以前一样只上屏。
 *
 * 8 项可调：发送时机、同时上屏识别到的文字、叠加语音纠错提示、
 * 语音纠错提示词（内容）、AI 失败时上屏原文、超时、太短不发、
 * 太长截断、显示处理状态——其中纠错提示词开关与内容是两项，
 * 加上恢复本页默认。配置存独立的 SharedPreferences
 * （[VoiceToAiPrefs]），改完立即生效。
 */
@Composable
fun VoiceAiSettingsScreen(
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var settings by remember { mutableStateOf(VoiceToAiPrefs.load(context)) }
    fun refresh() {
        settings = VoiceToAiPrefs.load(context)
    }
    var sendModeDialog by remember { mutableStateOf(false) }
    var promptDialog by remember { mutableStateOf(false) }
    var restoreDialog by remember { mutableStateOf(false) }
    var promptDraft by remember { mutableStateOf(settings.fixPrompt) }

    val sendLabels = listOf(
        stringResource(R.string.voice_ai_send_armed),
        stringResource(R.string.voice_ai_send_always),
        stringResource(R.string.voice_ai_send_never),
    )
    val fixPromptEmptyMessage = stringResource(R.string.voice_ai_fix_prompt_empty)

    SettingsPageScaffold(
        title = stringResource(R.string.voice_ai_title),
        onBack = onBack,
    ) {
        Spacer(Modifier.height(8.dp))
        GroupCard {
            PrismRow(
                horizontalPadding = 0.dp,
                title = stringResource(R.string.voice_ai_restore_all),
                subtitle = stringResource(R.string.voice_ai_restore_all_desc),
                modifier = Modifier.rowAnchor(stringResource(R.string.voice_ai_restore_all)),
                onClick = { restoreDialog = true },
            )
        }
        SettingsGroup(title = stringResource(R.string.voice_ai_group_send)) {
            GroupCard {
                Spacer(Modifier.height(4.dp))
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.voice_ai_send_mode),
                    subtitle = stringResource(R.string.voice_ai_send_mode_desc) +
                        stringResource(R.string.voice_ai_send_current, sendLabels[settings.sendMode.coerceIn(0, 2)]),
                    modifier = Modifier.rowAnchor(stringResource(R.string.voice_ai_send_mode)),
                    onClick = { sendModeDialog = true },
                )
                val commitSourceTitle = stringResource(R.string.voice_ai_commit_source)
                val onCommitSourceChange: (Boolean) -> Unit = {
                    VoiceToAiPrefs.setCommitSource(context, it)
                    refresh()
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = commitSourceTitle,
                    subtitle = stringResource(R.string.voice_ai_commit_source_desc),
                    modifier = Modifier.rowAnchor(commitSourceTitle),
                    onClick = { onCommitSourceChange(!settings.commitSource) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = settings.commitSource,
                            onCheckedChange = onCommitSourceChange,
                        )
                    },
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        SettingsGroup(title = stringResource(R.string.voice_ai_group_prompt)) {
            GroupCard {
                Spacer(Modifier.height(4.dp))
                val stackFixTitle = stringResource(R.string.voice_ai_stack_fix)
                val onStackFixChange: (Boolean) -> Unit = {
                    VoiceToAiPrefs.setStackFixPrompt(context, it)
                    refresh()
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stackFixTitle,
                    subtitle = stringResource(R.string.voice_ai_stack_fix_desc),
                    modifier = Modifier.rowAnchor(stackFixTitle),
                    onClick = { onStackFixChange(!settings.stackFixPrompt) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = settings.stackFixPrompt,
                            onCheckedChange = onStackFixChange,
                        )
                    },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.voice_ai_fix_prompt),
                    subtitle = stringResource(
                        R.string.voice_ai_fix_prompt_edit,
                        settings.fixPrompt.length,
                    ),
                    modifier = Modifier.rowAnchor(stringResource(R.string.voice_ai_fix_prompt)),
                    onClick = {
                        promptDraft = settings.fixPrompt
                        promptDialog = true
                    },
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        SettingsGroup(title = stringResource(R.string.voice_ai_group_limits)) {
            GroupCard {
                Spacer(Modifier.height(4.dp))
                val commitOnFailTitle = stringResource(R.string.voice_ai_commit_on_fail)
                val onCommitOnFailChange: (Boolean) -> Unit = {
                    VoiceToAiPrefs.setCommitOnFail(context, it)
                    refresh()
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = commitOnFailTitle,
                    subtitle = stringResource(R.string.voice_ai_commit_on_fail_desc),
                    modifier = Modifier.rowAnchor(commitOnFailTitle),
                    onClick = { onCommitOnFailChange(!settings.commitOnFail) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = settings.commitOnFail,
                            onCheckedChange = onCommitOnFailChange,
                        )
                    },
                )
                SliderRow(
                    title = stringResource(R.string.voice_ai_timeout),
                    value = settings.timeoutSec.toFloat(),
                    valueLabel = stringResource(R.string.voice_ai_timeout_value, settings.timeoutSec),
                    range = 5f..60f,
                    steps = 54,
                    defaultValue = 20f,
                    onValueChange = { settings = settings.copy(timeoutSec = it.toInt()) },
                    onValueChangeFinished = {
                        VoiceToAiPrefs.setTimeoutSec(context, settings.timeoutSec)
                        refresh()
                    },
                )
                SliderRow(
                    title = stringResource(R.string.voice_ai_min_chars),
                    value = settings.minChars.toFloat(),
                    valueLabel = stringResource(R.string.voice_ai_min_chars_value, settings.minChars),
                    range = 0f..20f,
                    steps = 19,
                    defaultValue = 2f,
                    onValueChange = { settings = settings.copy(minChars = it.toInt()) },
                    onValueChangeFinished = {
                        VoiceToAiPrefs.setMinChars(context, settings.minChars)
                        refresh()
                    },
                )
                SliderRow(
                    title = stringResource(R.string.voice_ai_max_chars),
                    value = settings.maxChars.toFloat(),
                    valueLabel = stringResource(R.string.voice_ai_max_chars_value, settings.maxChars),
                    range = 50f..2000f,
                    steps = 38,
                    defaultValue = 500f,
                    onValueChange = { settings = settings.copy(maxChars = it.toInt()) },
                    onValueChangeFinished = {
                        VoiceToAiPrefs.setMaxChars(context, settings.maxChars)
                        refresh()
                    },
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        SettingsGroup(title = stringResource(R.string.voice_ai_group_notes)) {
            GroupCard {
                Spacer(Modifier.height(4.dp))
                val showStatusTitle = stringResource(R.string.voice_ai_show_status)
                val onShowStatusChange: (Boolean) -> Unit = {
                    VoiceToAiPrefs.setShowStatus(context, it)
                    refresh()
                }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = showStatusTitle,
                    subtitle = stringResource(R.string.voice_ai_show_status_desc),
                    modifier = Modifier.rowAnchor(showStatusTitle),
                    onClick = { onShowStatusChange(!settings.showStatus) },
                    showChevron = false,
                    trailing = {
                        PrismSwitch(
                            checked = settings.showStatus,
                            onCheckedChange = onShowStatusChange,
                        )
                    },
                )
                NoteRow(
                    title = stringResource(R.string.voice_ai_note_hold),
                    subtitle = stringResource(R.string.voice_ai_note_hold_desc),
                )
                NoteRow(
                    title = stringResource(R.string.voice_ai_note_no_mode),
                    subtitle = stringResource(R.string.voice_ai_note_no_mode_desc),
                )
                NoteRow(
                    title = stringResource(R.string.voice_ai_note_cloud),
                    subtitle = stringResource(R.string.voice_ai_note_cloud_desc),
                )
                NoteRow(
                    title = stringResource(R.string.voice_ai_note_no_endpoint),
                    subtitle = stringResource(R.string.voice_ai_note_no_endpoint_desc),
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (sendModeDialog) {
        SettingsDialog(
            onDismissRequest = { sendModeDialog = false },
            title = stringResource(R.string.voice_ai_send_mode),
            body = {
                Column {
                    sendLabels.forEachIndexed { index, label ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    VoiceToAiPrefs.setSendMode(context, index)
                                    refresh()
                                    sendModeDialog = false
                                }
                                .padding(vertical = 12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = label,
                                    fontSize = 16.sp,
                                    lineHeight = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (settings.sendMode == index) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { sendModeDialog = false },
                ),
            ),
        )
    }

    if (promptDialog) {
        SettingsDialog(
            onDismissRequest = { promptDialog = false },
            title = stringResource(R.string.voice_ai_fix_prompt),
            description = stringResource(R.string.voice_ai_fix_prompt_desc),
            body = {
                OutlinedTextField(
                    value = promptDraft,
                    onValueChange = { promptDraft = it },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.voice_ai_fix_prompt_restore),
                    onClick = {
                        VoiceToAiPrefs.setFixPrompt(context, VoiceToAiPrefs.DEFAULT_FIX_PROMPT)
                        refresh()
                        promptDialog = false
                    },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { promptDialog = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.save),
                    onClick = {
                        val text = promptDraft.trim()
                        if (text.isEmpty()) {
                            ToastUtil.showToast(context, fixPromptEmptyMessage)
                        } else {
                            VoiceToAiPrefs.setFixPrompt(context, text)
                            refresh()
                            promptDialog = false
                        }
                    },
                ),
            ),
        )
    }

    if (restoreDialog) {
        SettingsConfirmDialog(
            onDismissRequest = { restoreDialog = false },
            title = stringResource(R.string.voice_ai_restore_all),
            text = stringResource(R.string.voice_ai_restore_confirm),
            confirmText = stringResource(R.string.voice_ai_fix_prompt_restore),
            onConfirm = {
                VoiceToAiPrefs.resetAll(context)
                refresh()
                restoreDialog = false
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
}

/** 纯文字说明行：标题＋副标题，不可点（与设置行同款纵向留白）。 */
@Composable
private fun NoteRow(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .rowAnchor(title)
            .padding(vertical = 12.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
