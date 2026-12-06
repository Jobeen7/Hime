// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.aiedit

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.edit.AiEditPhase
import com.jobeen.hime.data.ai.edit.AiEditPromptPreset
import com.jobeen.hime.data.ai.edit.AiEditSession
import com.jobeen.hime.data.ai.edit.SKIP_POLISH_ID

/**
 * AI 编辑面板的独立 Compose 组件（D06）。
 *
 * 无状态：只按 [session] 渲染，动作全经回调交宿主（F12 的助手 UI
 * 实现 [AiAssistantPanelHost] 后把本组件嵌进去；宿主负责：
 * 用 [com.jobeen.hime.data.ai.edit.AiEditPanelFlow] 跑润色、
 * 按 [AiEditSession.textToCommit] 回填进编辑器、回填后记回退账本）。
 * 本组件不碰网络、不碰数据库、不碰输入连接。
 */
@Composable
fun AiEditPanel(
    session: AiEditSession,
    presets: List<AiEditPromptPreset>,
    modifier: Modifier = Modifier,
    onPresetSelected: (String) -> Unit = {},
    onPolish: () -> Unit = {},
    onApply: (String) -> Unit = {},
    onDismiss: () -> Unit = {},
) {
    val polishing = session.phase == AiEditPhase.Polishing
    val listening = session.phase == AiEditPhase.Listening
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        Text(
            text = stringResource(R.string.ai_edit_panel_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.ai_edit_original),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = session.originalText, style = MaterialTheme.typography.bodyLarge)
        session.instructionText?.takeIf { it.isNotBlank() }?.let { instruction ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ai_edit_instruction, instruction),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.ai_edit_prompt),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in presets) {
                FilterChip(
                    selected = session.selectedPresetId == preset.id,
                    onClick = { onPresetSelected(preset.id) },
                    label = { Text(preset.title) },
                    enabled = !polishing && !listening,
                )
            }
            FilterChip(
                selected = session.selectedPresetId == SKIP_POLISH_ID,
                onClick = { onPresetSelected(SKIP_POLISH_ID) },
                label = { Text(stringResource(R.string.ai_edit_skip_polish)) },
                enabled = !polishing && !listening,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onPolish,
                enabled = session.phase == AiEditPhase.Editing && !polishing,
            ) {
                if (polishing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.ai_edit_polishing))
                } else {
                    Text(stringResource(R.string.ai_edit_polish))
                }
            }
            if (listening) {
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.ai_edit_listening),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        session.polishedText?.takeIf { it.isNotBlank() }?.let { polished ->
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.ai_edit_polished),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(text = polished, style = MaterialTheme.typography.bodyLarge)
        }
        session.errorCode?.let { code ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.ai_edit_failed, code),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ai_edit_dismiss))
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = { onApply(session.textToCommit()) },
                enabled = session.phase == AiEditPhase.Polishing &&
                    (session.polishedText != null ||
                        session.selectedPresetId == SKIP_POLISH_ID),
            ) {
                Text(stringResource(R.string.ai_edit_apply))
            }
        }
    }
}
