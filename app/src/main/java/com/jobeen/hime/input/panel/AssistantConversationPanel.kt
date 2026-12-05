// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.assistant.AssistantConversationState
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownParser
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownStyle
import com.jobeen.hime.data.ai.assistant.ConversationStatus

/**
 * 助手多轮对话面板（S1）。
 *
 * 与 F12 单次面板同属一个助手弹窗（同一控制器、同一弹窗机制），
 * 只补多轮这一段：常驻历史（ask／write／translate 分开存）、
 * 流式预览、提案审阅后应用、崩溃后恢复。模式表、引擎选择、
 * 回填口径都沿用 F12 的，不另起第二套面板。
 */
@Composable
fun AssistantConversationPanel(
    holder: AssistantConversationState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by holder.state.collectAsState()
    var confirmClearHistory by remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val style = remember(scheme) {
        AssistantMarkdownStyle(
            bodyText = scheme.onSurface.toArgb(),
            codeSurface = scheme.surfaceContainerHigh.toArgb(),
            link = scheme.primary.toArgb(),
        )
    }
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.assistant_conversation_title),
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onBack) { Text(stringResource(R.string.assistant_conversation_back)) }
        }
        Row(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { holder.setConfigExpanded(!state.configExpanded) },
                enabled = !state.busy,
            ) { Text(stringResource(R.string.assistant_connection)) }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = { confirmClearHistory = true },
                enabled = !state.busy,
            ) { Text(stringResource(R.string.assistant_clear_history)) }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.assistant_privacy),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = if (state.connectionConfigured) {
                stringResource(R.string.assistant_connected_model, state.connectionModel, state.connectionOrigin)
            } else {
                stringResource(R.string.assistant_setup_needed)
            },
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.configExpanded) {
            Spacer(modifier = Modifier.height(8.dp))
            ConversationConfig(holder, state)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            if (state.messages.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.assistant_history_empty),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (message in state.messages) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        if (message.role == "user") R.string.assistant_history_user
                        else R.string.assistant_history_reply,
                    ),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (message.role == "assistant") {
                    val blocks = remember(message.text, style) {
                        AssistantMarkdownParser.parseMarkdown(message.text, style)
                    }
                    AssistantMarkdownContent(blocks)
                } else {
                    SelectionContainer {
                        Text(
                            text = message.text,
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            if (state.liveText.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                val liveBlocks = remember(state.liveText, style) {
                    AssistantMarkdownParser.parseMarkdown(state.liveText, style)
                }
                AssistantMarkdownContent(liveBlocks)
            }
            if (state.proposalSummary != null || state.proposalDiff != null) {
                Spacer(modifier = Modifier.height(8.dp))
                state.proposalSummary?.let { summary ->
                    val blocks = remember(summary, style) {
                        AssistantMarkdownParser.parseMarkdown(summary, style)
                    }
                    AssistantMarkdownContent(blocks)
                }
                state.proposalDiff?.let { diff ->
                    val blocks = remember(diff, state.proposalDiffLanguage, style) {
                        AssistantMarkdownParser.parseDiff(diff, state.proposalDiffLanguage, style)
                    }
                    AssistantMarkdownContent(blocks)
                }
                holder.proposalPreview?.invoke()
                if (state.proposalCanReapply) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { holder.applyPending() },
                        enabled = !state.busy,
                    ) { Text(stringResource(R.string.assistant_reapply)) }
                }
            }
        }
        // 状态行：进度＋状态文案＋撤销。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.busy) {
                CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
            }
            val statusText = conversationStatusText(state.status)
            if (statusText.isNotBlank()) {
                Text(
                    text = statusText,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(modifier = Modifier.weight(1f))
            }
            if (state.canUndo) {
                OutlinedButton(
                    onClick = { holder.undo() },
                    enabled = !state.busy,
                ) { Text(stringResource(R.string.assistant_conversation_undo)) }
            }
        }
        if (state.proposalCanApply) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { holder.applyPending() },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.assistant_apply)) }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            OutlinedTextField(
                value = state.input,
                onValueChange = { holder.setInput(it) },
                label = { Text(stringResource(R.string.assistant_request)) },
                modifier = Modifier.weight(1f),
                minLines = 1,
                maxLines = 4,
                enabled = !state.busy,
            )
            Spacer(modifier = Modifier.width(8.dp))
            if (state.busy) {
                OutlinedButton(onClick = { holder.cancel() }) {
                    Text(stringResource(R.string.assistant_cancel))
                }
            } else {
                Button(
                    onClick = { holder.send() },
                    enabled = state.input.isNotBlank(),
                ) { Text(stringResource(R.string.assistant_send)) }
            }
        }
    }
    if (confirmClearHistory) {
        AlertDialog(
            onDismissRequest = { confirmClearHistory = false },
            title = { Text(stringResource(R.string.assistant_clear_history)) },
            text = { Text(stringResource(R.string.assistant_clear_history_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearHistory = false
                    holder.clearHistory()
                }) { Text(stringResource(R.string.assistant_clear_history)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearHistory = false }) {
                    Text(stringResource(R.string.assistant_cancel))
                }
            },
        )
    }
    state.hostApproval?.let { approval ->
        AlertDialog(
            onDismissRequest = { holder.declineHost() },
            title = { Text(stringResource(R.string.assistant_host_title)) },
            text = {
                Text(stringResource(R.string.assistant_host_message, approval.origin, approval.target.take(240)))
            },
            confirmButton = {
                TextButton(onClick = { holder.approveHost() }) {
                    Text(stringResource(R.string.assistant_host_allow))
                }
            },
            dismissButton = {
                TextButton(onClick = { holder.declineHost() }) {
                    Text(stringResource(R.string.assistant_cancel))
                }
            },
        )
    }
}

@Composable
private fun ConversationConfig(
    holder: AssistantConversationState,
    state: com.jobeen.hime.data.ai.assistant.ConversationUiState,
) {
    var confirmClearKey by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.assistant_connection_shared),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(R.string.assistant_protocol),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            val names = stringArrayResource(R.array.assistant_protocol_names)
            for ((index, name) in names.withIndex()) {
                FilterChip(
                    selected = state.configProtocolIndex == index,
                    onClick = { holder.setConfigProtocolIndex(index) },
                    label = { Text(name) },
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
        OutlinedTextField(
            value = state.configEndpoint,
            onValueChange = { holder.setConfigEndpoint(it) },
            label = { Text(stringResource(R.string.assistant_endpoint)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
        )
        OutlinedTextField(
            value = state.configModel,
            onValueChange = { holder.setConfigModel(it) },
            label = { Text(stringResource(R.string.assistant_model)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
        )
        OutlinedTextField(
            value = state.configKey,
            onValueChange = { holder.setConfigKey(it) },
            label = { Text(stringResource(R.string.assistant_key)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            visualTransformation = PasswordVisualTransformation(),
        )
        Text(
            text = stringResource(R.string.assistant_key_keep),
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { holder.saveConfiguration() },
                enabled = !state.busy,
            ) { Text(stringResource(R.string.assistant_save_connection)) }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = { confirmClearKey = true },
                enabled = !state.busy,
            ) { Text(stringResource(R.string.assistant_clear_key)) }
        }
    }
    if (confirmClearKey) {
        AlertDialog(
            onDismissRequest = { confirmClearKey = false },
            title = { Text(stringResource(R.string.assistant_clear_key)) },
            text = { Text(stringResource(R.string.assistant_clear_key_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearKey = false
                    holder.clearKey()
                }) { Text(stringResource(R.string.assistant_clear_key)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearKey = false }) {
                    Text(stringResource(R.string.assistant_cancel))
                }
            },
        )
    }
}

@Composable
private fun conversationStatusText(status: ConversationStatus): String = when (status) {
    ConversationStatus.Idle -> ""
    ConversationStatus.Working -> stringResource(R.string.assistant_working)
    is ConversationStatus.Reading -> stringResource(R.string.assistant_reading, status.names)
    ConversationStatus.Review -> stringResource(R.string.assistant_review)
    ConversationStatus.Finished -> stringResource(R.string.assistant_finished)
    ConversationStatus.Applying -> stringResource(R.string.assistant_applying)
    ConversationStatus.Undoing -> stringResource(R.string.assistant_undoing)
    ConversationStatus.Cancelled -> stringResource(R.string.assistant_cancelled)
    ConversationStatus.Restoring -> stringResource(R.string.assistant_restoring)
    ConversationStatus.Restored -> stringResource(R.string.assistant_restored)
    ConversationStatus.ProposalOutdated -> stringResource(R.string.assistant_proposal_outdated)
    ConversationStatus.KeyCleared -> stringResource(R.string.assistant_key_cleared)
    ConversationStatus.ConnectionSaved -> stringResource(R.string.assistant_connection_saved)
    ConversationStatus.HistoryCleared -> stringResource(R.string.assistant_history_cleared)
    ConversationStatus.RequestEmpty -> stringResource(R.string.assistant_request_empty)
    is ConversationStatus.Message -> status.text
    is ConversationStatus.Error -> when (status.reason) {
        "configuration" -> stringResource(R.string.assistant_error_configuration)
        "key" -> stringResource(R.string.assistant_error_key)
        "key_save" -> stringResource(R.string.assistant_error_key_save)
        "stale", "connection_changed" -> stringResource(R.string.assistant_error_stale)
        "http" -> stringResource(R.string.assistant_error_http, status.status ?: 0)
        "network" -> stringResource(R.string.assistant_error_network)
        "timeout" -> stringResource(R.string.assistant_error_timeout)
        "read_limit" -> stringResource(R.string.assistant_error_reads)
        "response_incomplete" -> stringResource(R.string.assistant_error_response_incomplete)
        "response_limit" -> stringResource(R.string.assistant_error_response_limit)
        "response_format" -> stringResource(R.string.assistant_error_response_format)
        "response_provider" -> stringResource(R.string.assistant_error_response_provider)
        "workspace" -> stringResource(R.string.assistant_error_workspace, status.detail)
        else -> stringResource(R.string.assistant_error_response)
    }
}
