// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.panel

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jobeen.hime.R
import com.jobeen.hime.data.ai.AssistantModes
import com.jobeen.hime.data.ai.AssistantPanelState
import com.jobeen.hime.data.ai.AssistantPanelStateMachine
import com.jobeen.hime.data.ai.AssistantPhase
import com.jobeen.hime.data.ai.AssistantTab
import com.jobeen.hime.data.ai.TranslationLanguages
import com.jobeen.hime.data.ai.TranslationRouter
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * F12 助手面板（Compose，三页签；代码为 Hime 自有实现）：
 * - 帮写：WRITE 类模式（润色／校对／扩写／回复／总结），零读屏——只处理面板输入框里的文字。
 * - 问 AI：ASK 类模式（默认问答／提问／聊天）。
 * - 翻译：在线 5 家／离线／AI 三路，源语言＋目标语言 chips。
 *
 * 结果先预览再上屏：点“上屏”才提交，点“取消”原样不动；运行中可取消
 *（控制器侧取消任务）。本文件只画 UI、不联网、不读剪贴板、不读周围正文。
 */
sealed interface AssistantPanelEvent {
    data class SelectTab(val tab: AssistantTab) : AssistantPanelEvent
    data class SelectWriteMode(val modeId: String) : AssistantPanelEvent
    data class SelectAskMode(val modeId: String) : AssistantPanelEvent
    data class SetInput(val text: String) : AssistantPanelEvent
    data class SelectVendor(val vendorId: String) : AssistantPanelEvent
    data class SelectLanguages(val source: String, val target: String) : AssistantPanelEvent
    data object DismissTranslateNotice : AssistantPanelEvent
    data object Run : AssistantPanelEvent
    data object ConfirmInsert : AssistantPanelEvent
    data object OpenConversation : AssistantPanelEvent
    data object Cancel : AssistantPanelEvent
}

@Composable
fun AssistantPanelContent(
    state: AssistantPanelState,
    onEvent: (AssistantPanelEvent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text(
            text = stringResource(R.string.assistant_panel_title),
            style = prismType.callout,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.assistant_panel_subtitle),
            style = prismType.subheadline,
            color = prismColors.secondaryLabel,
        )
        Spacer(modifier = Modifier.height(12.dp))

        // 页签
        Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            TabChip(
                label = stringResource(R.string.assistant_tab_help_write),
                selected = state.tab == AssistantTab.HELP_WRITE,
                onClick = { onEvent(AssistantPanelEvent.SelectTab(AssistantTab.HELP_WRITE)) },
            )
            TabChip(
                label = stringResource(R.string.assistant_tab_ask_ai),
                selected = state.tab == AssistantTab.ASK_AI,
                onClick = { onEvent(AssistantPanelEvent.SelectTab(AssistantTab.ASK_AI)) },
            )
            TabChip(
                label = stringResource(R.string.assistant_tab_translate),
                selected = state.tab == AssistantTab.TRANSLATE,
                onClick = { onEvent(AssistantPanelEvent.SelectTab(AssistantTab.TRANSLATE)) },
            )
        }
        Spacer(modifier = Modifier.height(12.dp))

        when (state.tab) {
            AssistantTab.HELP_WRITE -> ModeChips(
                modes = AssistantModes.ofKind(AssistantModes.Kind.WRITE),
                selectedId = state.writeModeId,
                onSelect = { onEvent(AssistantPanelEvent.SelectWriteMode(it)) },
            )
            AssistantTab.ASK_AI -> ModeChips(
                modes = AssistantModes.ofKind(AssistantModes.Kind.ASK),
                selectedId = state.askModeId,
                onSelect = { onEvent(AssistantPanelEvent.SelectAskMode(it)) },
            )
            AssistantTab.TRANSLATE -> TranslateOptions(state = state, onEvent = onEvent)
        }
        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = state.input,
            onValueChange = { onEvent(AssistantPanelEvent.SetInput(it)) },
            label = {
                Text(
                    stringResource(
                        if (state.tab == AssistantTab.TRANSLATE) R.string.assistant_input_translate_hint
                        else R.string.assistant_input_hint,
                    ),
                )
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 8,
            enabled = state.phase != AssistantPhase.WORKING,
        )
        Text(
            text = stringResource(R.string.assistant_input_count, state.input.length, AssistantPanelStateMachine.MAX_INPUT),
            style = prismType.caption1,
            color = prismColors.secondaryLabel,
        )
        Spacer(modifier = Modifier.height(8.dp))

        Row(modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { onEvent(AssistantPanelEvent.Run) },
                enabled = state.phase != AssistantPhase.WORKING && state.input.isNotBlank(),
            ) {
                Text(stringResource(R.string.assistant_run))
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = { onEvent(AssistantPanelEvent.OpenConversation) },
                enabled = state.phase != AssistantPhase.WORKING,
            ) {
                Text(stringResource(R.string.assistant_conversation_title))
            }
            Spacer(modifier = Modifier.weight(1f))
            TextButton(onClick = { onEvent(AssistantPanelEvent.Cancel) }) {
                Text(stringResource(R.string.assistant_cancel))
            }
        }

        when (state.phase) {
            AssistantPhase.WORKING -> {
                Spacer(modifier = Modifier.height(12.dp))
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.assistant_working),
                    style = prismType.subheadline,
                    color = prismColors.secondaryLabel,
                )
            }
            AssistantPhase.PREVIEW -> {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.assistant_result_title),
                    style = prismType.subheadline,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = state.result,
                    style = prismType.subheadline,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { onEvent(AssistantPanelEvent.ConfirmInsert) }) {
                        Text(stringResource(R.string.assistant_insert))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { onEvent(AssistantPanelEvent.Cancel) }) {
                        Text(stringResource(R.string.assistant_discard))
                    }
                }
            }
            AssistantPhase.ERROR -> {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = assistantErrorText(state.errorCode, state.errorMessage),
                    style = prismType.subheadline,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            AssistantPhase.IDLE -> Unit
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.padding(end = 8.dp),
    )
}

@Composable
private fun ModeChips(
    modes: List<AssistantModes.Mode>,
    selectedId: String,
    onSelect: (String) -> Unit,
) {
    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        for (mode in modes) {
            FilterChip(
                selected = mode.id == selectedId,
                onClick = { onSelect(mode.id) },
                label = { Text(mode.displayName) },
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}

@Composable
private fun TranslateOptions(
    state: AssistantPanelState,
    onEvent: (AssistantPanelEvent) -> Unit,
) {
    Text(
        text = stringResource(R.string.assistant_vendor_title),
        style = prismType.subheadline,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        for ((id, label) in TranslationRouter.VENDOR_OPTIONS) {
            FilterChip(
                selected = state.vendorId == id,
                onClick = { onEvent(AssistantPanelEvent.SelectVendor(id)) },
                label = { Text(label) },
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
    // P1-3：首次选在线翻译服务商时一次性提示（只发待翻译文字）；点
    // “知道了”后记偏好不再显示，离线／AI 路不提示。
    if (!state.translateOnlineNoticeShown &&
        TranslationRouter.resolve(state.vendorId) == TranslationRouter.Route.ONLINE
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.assistant_translate_online_notice),
            style = prismType.subheadline,
            color = prismColors.secondaryLabel,
        )
        TextButton(onClick = { onEvent(AssistantPanelEvent.DismissTranslateNotice) }) {
            Text(stringResource(R.string.assistant_translate_online_notice_ok))
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = stringResource(R.string.assistant_source_lang_title),
        style = prismType.subheadline,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        for (code in listOf("auto", "zh-Hans", "zh-Hant", "en", "ja", "ko")) {
            FilterChip(
                selected = state.sourceLang == code,
                onClick = { onEvent(AssistantPanelEvent.SelectLanguages(code, state.targetLang)) },
                label = { Text(TranslationLanguages.nameOrNull(code) ?: code) },
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = stringResource(R.string.assistant_target_lang_title),
        style = prismType.subheadline,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        for (code in listOf("zh-Hans", "zh-Hant", "en", "ja", "ko", "fr", "de", "es", "ru")) {
            FilterChip(
                selected = state.targetLang == code,
                onClick = { onEvent(AssistantPanelEvent.SelectLanguages(state.sourceLang, code)) },
                label = { Text(TranslationLanguages.nameOrNull(code) ?: code) },
                modifier = Modifier.padding(end = 8.dp),
            )
        }
    }
}

@Composable
private fun assistantErrorText(code: String?, message: String): String {
    val base = when (code) {
        "no_provider" -> stringResource(R.string.ai_no_provider)
        "missing_token" -> stringResource(R.string.ai_missing_token)
        "no_model" -> stringResource(R.string.ai_no_model)
        "no_endpoint" -> stringResource(R.string.assistant_error_no_endpoint)
        "local_engine_missing" -> stringResource(R.string.assistant_error_local_missing)
        "offline_pack_missing" -> stringResource(R.string.assistant_error_offline_pack)
        "empty_input" -> stringResource(R.string.ai_no_input)
        "empty_result" -> stringResource(R.string.ai_empty_result)
        "invalid_input" -> stringResource(R.string.assistant_error_invalid_input)
        "unknown_vendor" -> stringResource(R.string.assistant_error_unknown_vendor)
        "network", "http" -> stringResource(R.string.assistant_error_network)
        else -> stringResource(R.string.assistant_error_generic)
    }
    return if (message.isNotBlank() && message != base) "$base：$message" else base
}
