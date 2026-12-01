package com.jobeen.hime.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.manager.ClipboardEntryLocator
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.RestoreDefaultsRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipboardScreen(onBack: () -> Unit, initialClipboardId: Long = -1L) {
    val context = LocalContext.current

    // clipboard?id= 落点（WO52 4.2 遗留项，镜像 phrase?id=）：
    // 只带 id 进页时才读历史并定位；不带 id 时本页与原来完全一致。
    var deepLinkEntries by remember { mutableStateOf<List<ClipboardManager.Entry>?>(null) }
    val targetIndex = deepLinkEntries
        ?.let { ClipboardEntryLocator.indexOf(it, initialClipboardId) } ?: -1
    LaunchedEffect(initialClipboardId) {
        if (initialClipboardId > 0) {
            deepLinkEntries = ClipboardManager.getEntriesOrNull(context)
        }
    }

    var maxEntries by remember { mutableFloatStateOf(ClipboardManager.getMaxEntries(context).toFloat()) }
    var retentionDays by remember { mutableFloatStateOf(ClipboardManager.getRetentionDays(context).toFloat()) }
    var listeningEnabled by remember {
        mutableStateOf(ClipboardManager.isListeningEnabled(context))
    }
    var promptEnabled by remember {
        mutableStateOf(ClipboardManager.isPromptEnabled(context))
    }
    var autoExtractCode by remember {
        mutableStateOf(ClipboardManager.isAutoExtractCodeEnabled(context))
    }
    var dedupEnabled by remember {
        mutableStateOf(ClipboardManager.isDedupEnabled(context))
    }
    var returnAfterPaste by remember {
        mutableStateOf(ClipboardManager.isReturnAfterPasteEnabled(context))
    }

    // 恢复本页默认：全部开关与数值回出厂默认值（与各 Prefs getter
    // 的缺省值／各行 defaultValue 同口径），并立即落盘；上限回 100
    // 条会按新上限裁剪历史（与滑杆确定落盘同款语义）。
    fun resetToDefaults() {
        listeningEnabled = true
        ClipboardManager.setListeningEnabled(context, true)
        promptEnabled = true
        ClipboardManager.setPromptEnabled(context, true)
        autoExtractCode = false
        ClipboardManager.setAutoExtractCodeEnabled(context, false)
        dedupEnabled = true
        ClipboardManager.setDedupEnabled(context, true)
        returnAfterPaste = false
        ClipboardManager.setReturnAfterPasteEnabled(context, false)
        maxEntries = 100f
        ClipboardManager.setMaxEntries(context, 100)
        retentionDays = 30f
        ClipboardManager.setRetentionDays(context, 30)
    }

    SettingsPageScaffold(
        title = stringResource(R.string.clipboard_manager),
        onBack = onBack,
        // 目标行经 rowAnchor 注册同名锚点，脚手架等锚点出现后滚到该条。
        focusTitle = if (targetIndex >= 0) "clipboard_entry_$initialClipboardId" else null,
    ) {
        // 每页首行：恢复本页默认。
        GroupCard {
            RestoreDefaultsRow(onRestore = { resetToDefaults() })
        }
        Spacer(Modifier.height(SettingsMetrics.Spacing.rowIconSize))
        SettingsGroup(title = stringResource(R.string.clipboard_listening)) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                SwitchRow(
                    title = stringResource(R.string.clipboard_listening),
                    checked = listeningEnabled,
                    onCheckedChange = {
                        listeningEnabled = it
                        ClipboardManager.setListeningEnabled(context, it)
                    },
                )
                SwitchRow(
                    title = stringResource(R.string.clipboard_prompt_bar),
                    checked = promptEnabled,
                    onCheckedChange = {
                        promptEnabled = it
                        ClipboardManager.setPromptEnabled(context, it)
                    },
                    enabled = listeningEnabled,
                    showDivider = true,
                )
                if (!listeningEnabled) {
                    Text(
                        text = stringResource(R.string.clipboard_banner_requires_listener),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }


            SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                SliderRow(
                    title = stringResource(R.string.clipboard_max_entries),
                    value = maxEntries,
                    defaultValue = 100f,
                    valueLabel = stringResource(R.string.clipboard_max_entries_value, maxEntries.toInt()),
                    range = 20f..100f,
                    // 拖动只更新本地显示：setMaxEntries 会立即按新上限裁剪历史，
                    // 逐帧调用会把途经低点的裁剪全打出去（拖回高位也恢复不了）
                    onValueChange = { maxEntries = it },
                    onValueChangeFinished = {
                        ClipboardManager.setMaxEntries(context, maxEntries.toInt())
                    },
                    showDivider = true,
                )
                SliderRow(
                    title = stringResource(R.string.clipboard_retention_days),
                    value = retentionDays,
                    defaultValue = 30f,
                    valueLabel = stringResource(R.string.clipboard_retention_days_value, retentionDays.toInt()),
                    range = 1f..365f,
                    onValueChange = {
                        retentionDays = it
                        ClipboardManager.setRetentionDays(context, it.toInt())
                    },
                )
            }


            SettingsGroup(title = stringResource(R.string.clipboard_rules)) {
                Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                SwitchRow(
                    title = stringResource(R.string.clipboard_dedup),
                    checked = dedupEnabled,
                    onCheckedChange = {
                        dedupEnabled = it
                        ClipboardManager.setDedupEnabled(context, it)
                    },
                    showDivider = true,
                )
                SwitchRow(
                    title = stringResource(R.string.clipboard_return_after_paste),
                    checked = returnAfterPaste,
                    onCheckedChange = {
                        returnAfterPaste = it
                        ClipboardManager.setReturnAfterPasteEnabled(context, it)
                    },
                    showDivider = true,
                )
                SwitchRow(
                    title = stringResource(R.string.clipboard_auto_extract_code),
                    checked = autoExtractCode,
                    onCheckedChange = {
                        autoExtractCode = it
                        ClipboardManager.setAutoExtractCodeEnabled(context, it)
                    },
                    // 前置提示（WO52 5.2 依赖链：监听 → 提示条 → 自动提取）：
                    // 任一前置未开时开关不可用，并显示缺哪一项。
                    enabled = listeningEnabled && promptEnabled,
                )
                if (!listeningEnabled) {
                    Text(
                        text = stringResource(R.string.clipboard_banner_requires_listener),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (!promptEnabled) {
                    Text(
                        text = stringResource(R.string.clipboard_auto_extract_code_requires_banner),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // clipboard?id= 落点：只带 id 进页时出现。列表顺序与键盘
            // 面板同一来源（getEntriesOrNull）；目标行高亮＋滚到该条；
            // 读完仍无该 id 时给明确提示、不崩溃；读库失败（null）
            // 与“真无此条”不区分——两者都不是可定位的条目。
            if (initialClipboardId > 0) {
                val entries = deepLinkEntries
                if (entries != null) {
                    SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                        Spacer(Modifier.height(SettingsMetrics.Spacing.gapSmall))
                        if (targetIndex < 0) {
                            Text(
                                text = stringResource(R.string.clipboard_entry_not_found),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            entries.forEachIndexed { index, entry ->
                                val isTarget = index == targetIndex
                                Text(
                                    text = entry.text,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = if (isTarget) {
                                        Modifier
                                            .fillMaxWidth()
                                            .rowAnchor("clipboard_entry_$initialClipboardId")
                                            .background(
                                                MaterialTheme.colorScheme.primaryContainer,
                                                MaterialTheme.shapes.medium,
                                            )
                                            .padding(SettingsMetrics.Spacing.rowGap)
                                    } else {
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = SettingsMetrics.Spacing.gapSmall, vertical = SettingsMetrics.Spacing.gapMedium)
                                    },
                                )
                            }
                        }
                    }
                }
            }
    }
}
