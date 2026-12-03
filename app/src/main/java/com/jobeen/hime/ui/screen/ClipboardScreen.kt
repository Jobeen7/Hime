package com.jobeen.hime.ui.screen

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jobeen.hime.R
import com.jobeen.hime.data.clipboard.ClearUrlsFilter
import com.jobeen.hime.data.clipboard.ClipboardSuggestionTimeout
import com.jobeen.hime.data.clipboard.sync.ClipExtractPrefs
import com.jobeen.hime.data.clipboard.sync.QuickSyncResult
import com.jobeen.hime.data.clipboard.sync.QuickSyncTileLogic
import com.jobeen.hime.data.clipboard.sync.QuickSyncTriggers
import com.jobeen.hime.data.manager.ClipboardEntryLocator
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipboardScreen(
    onBack: () -> Unit,
    initialClipboardId: Long = -1L,
    /** 点「跨设备同步」进同步设置页（与语音页 onOpenVoiceAi 同构）。 */
    onOpenClipboardSync: () -> Unit = {},
    /** 点「自定义提取规则」进规则管理页（与 onOpenClipboardSync 同构）。 */
    onOpenClipExtractRules: () -> Unit = {},
) {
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
    // F13d：提示条显示时长（秒），默认 3 秒；0 = 关闭（不显示建议）。
    // −1 = 永不超时：存值 −1 时滑杆只记上一次有限值（默认 3 秒），
    // 永不超时态另由 neverTimeout 记，滑杆行只显示“永不超时”。
    var neverTimeout by remember {
        mutableStateOf(
            ClipboardManager.getSuggestionTimeoutSeconds(context) ==
                ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS,
        )
    }
    var suggestionTimeoutSeconds by remember {
        mutableFloatStateOf(
            ClipboardManager.getSuggestionTimeoutSeconds(context)
                .takeIf { it >= ClipboardSuggestionTimeout.MIN_TIMEOUT_SECONDS }
                ?.toFloat()
                ?: ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS.toFloat(),
        )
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
    // G02：自定义提取规则数（副标题用）；从规则管理页回来时刷新
    // （与 ContactsSettingsScreen 的 ON_RESUME 刷新同模式）。
    var extractRulesCount by remember {
        mutableIntStateOf(ClipExtractPrefs.loadRules(context).size)
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                extractRulesCount = ClipExtractPrefs.loadRules(context).size
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val scope = rememberCoroutineScope()

    // F13b 链接清洗：规则摘要与预览都在 IO 线程算（首取要解析 106KB
    // 规则资产，不占主线程）；开关本身只是 prefs 读写，主线程可读。
    var clearUrlsEnabled by remember {
        mutableStateOf(ClearUrlsFilter.isEnabled(context))
    }
    var clearUrlsRuleInfo by remember {
        mutableStateOf<ClearUrlsFilter.RuleInfo?>(null)
    }
    var previewInput by remember { mutableStateOf("") }
    var previewResult by remember {
        mutableStateOf<ClearUrlsFilter.CleanResult?>(null)
    }
    var rulesMessage by remember { mutableStateOf<String?>(null) }
    // 回调里不能调 context.getString（Lint LocalContextGetResourceValueCall）：
    // 组合时先取好文案/格式串，回调里只用 String.format 填数（与
    // BuiltinThemeScreen 的 legacyImportedFormat 同模式）。
    val clearUrlsUpdateOkFormat = stringResource(R.string.clipboard_clear_urls_update_ok)
    val clearUrlsUpdateBadText = stringResource(R.string.clipboard_clear_urls_update_bad)
    val clearUrlsResetDoneText = stringResource(R.string.clipboard_clear_urls_reset_done)
    LaunchedEffect(Unit) {
        clearUrlsRuleInfo = withContext(Dispatchers.IO) {
            ClearUrlsFilter.ruleInfo(context)
        }
    }
    LaunchedEffect(previewInput, clearUrlsEnabled) {
        val input = previewInput.trim()
        previewResult = if (input.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) { ClearUrlsFilter.preview(context, input) }
        }
    }
    val rulesPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)
                    ?.bufferedReader().use { it?.readText() }
            }.getOrNull()
            val ok = text != null && ClearUrlsFilter.updateRules(context, text)
            val info = ClearUrlsFilter.ruleInfo(context)
            withContext(Dispatchers.Main) {
                rulesMessage = if (ok) {
                    String.format(clearUrlsUpdateOkFormat, info.providerCount)
                } else {
                    clearUrlsUpdateBadText
                }
                clearUrlsRuleInfo = info
            }
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.clipboard_manager),
        onBack = onBack,
        // 目标行经 rowAnchor 注册同名锚点，脚手架等锚点出现后滚到该条。
        focusTitle = if (targetIndex >= 0) "clipboard_entry_$initialClipboardId" else null,
    ) {
        SettingsGroup(title = stringResource(R.string.clipboard_listening)) {
                Spacer(Modifier.height(4.dp))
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
                SliderRow(
                    title = stringResource(R.string.clipboard_suggestion_timeout),
                    value = suggestionTimeoutSeconds,
                    defaultValue = ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS.toFloat(),
                    valueLabel = if (neverTimeout) {
                        stringResource(R.string.clipboard_suggestion_timeout_never_value)
                    } else if (suggestionTimeoutSeconds.toInt() == 0) {
                        stringResource(R.string.clipboard_suggestion_timeout_off)
                    } else {
                        stringResource(
                            R.string.clipboard_suggestion_timeout_value,
                            suggestionTimeoutSeconds.toInt(),
                        )
                    },
                    range = ClipboardSuggestionTimeout.MIN_TIMEOUT_SECONDS.toFloat()..
                        ClipboardSuggestionTimeout.MAX_TIMEOUT_SECONDS.toFloat(),
                    // 拖动只更新本地显示，点「确定」才落盘（与记录数量上限同模式）。
                    onValueChange = { suggestionTimeoutSeconds = it },
                    onValueChangeFinished = {
                        ClipboardManager.setSuggestionTimeoutSeconds(
                            context,
                            suggestionTimeoutSeconds.toInt(),
                        )
                    },
                    enabled = listeningEnabled && promptEnabled && !neverTimeout,
                    showDivider = true,
                )
                // G03：永不超时档（−1）。开→写 −1、滑杆置灰；关→恢复 3 秒默认。
                SwitchRow(
                    title = stringResource(R.string.clipboard_suggestion_timeout_never),
                    subtitle = stringResource(R.string.clipboard_suggestion_timeout_never_sub),
                    checked = neverTimeout,
                    onCheckedChange = {
                        neverTimeout = it
                        if (it) {
                            ClipboardManager.setSuggestionTimeoutSeconds(
                                context,
                                ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS,
                            )
                        } else {
                            suggestionTimeoutSeconds =
                                ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS.toFloat()
                            ClipboardManager.setSuggestionTimeoutSeconds(
                                context,
                                ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS,
                            )
                        }
                    },
                    enabled = listeningEnabled && promptEnabled,
                    showDivider = true,
                )
                if (neverTimeout) {
                    Text(
                        text = stringResource(R.string.clipboard_suggestion_timeout_never_locked),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!listeningEnabled) {
                    Text(
                        text = stringResource(R.string.clipboard_banner_requires_listener),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }


            SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                Spacer(Modifier.height(4.dp))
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
                Spacer(Modifier.height(4.dp))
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
                    showDivider = true,
                )
                // G02：自定义提取规则管理页入口（副标题写当前规则数）。
                NavRow(
                    title = stringResource(R.string.clip_extract_rules_title),
                    subtitle = stringResource(
                        R.string.clip_extract_rules_count,
                        extractRulesCount,
                    ),
                    onClick = onOpenClipExtractRules,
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

            // F13：跨设备同步设置页入口（服务端档案＋过滤规则＋不同步的分组）。
            SettingsGroup(title = stringResource(R.string.clipboard_sync_title)) {
                Spacer(Modifier.height(4.dp))
                NavRow(
                    title = stringResource(R.string.clipboard_sync_title),
                    subtitle = stringResource(R.string.clipboard_sync_sub),
                    onClick = onOpenClipboardSync,
                )
            }

            // F13b 链接清洗：开关＋规则来源＋清洗前后预览＋规则更新/恢复。
            // 入库后原文不保留：清洗前后对照看这里的预览（粘贴链接即见
            // 原文与清洗后），不另加表字段（与 F13 的表结构改动错开）。
            SettingsGroup(title = stringResource(R.string.clipboard_clear_urls)) {
                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    title = stringResource(R.string.clipboard_clear_urls),
                    subtitle = stringResource(R.string.clipboard_clear_urls_desc),
                    checked = clearUrlsEnabled,
                    onCheckedChange = {
                        clearUrlsEnabled = it
                        ClearUrlsFilter.setEnabled(context, it)
                    },
                    showDivider = true,
                )
                val info = clearUrlsRuleInfo
                if (info != null) {
                    Text(
                        text = when (info.source) {
                            ClearUrlsFilter.RuleSource.UPDATED_FILE ->
                                stringResource(
                                    R.string.clipboard_clear_urls_rules_updated,
                                    info.providerCount,
                                    formatClearUrlsTime(info.updatedAtMillis),
                                )
                            ClearUrlsFilter.RuleSource.BUNDLED_ASSET ->
                                stringResource(
                                    R.string.clipboard_clear_urls_rules_bundled,
                                    info.providerCount,
                                )
                            ClearUrlsFilter.RuleSource.BUILTIN ->
                                stringResource(
                                    R.string.clipboard_clear_urls_rules_builtin,
                                    info.providerCount,
                                )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!clearUrlsEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.clipboard_clear_urls_disabled_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = previewInput,
                        onValueChange = { previewInput = it },
                        label = {
                            Text(stringResource(R.string.clipboard_clear_urls_preview_hint))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    val result = previewResult
                    if (result != null) {
                        Spacer(Modifier.height(8.dp))
                        if (result.changed) {
                            Text(
                                text = stringResource(R.string.clipboard_clear_urls_original),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = result.original,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.clipboard_clear_urls_cleaned),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = result.cleaned,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        } else {
                            Text(
                                text = stringResource(
                                    R.string.clipboard_clear_urls_no_change,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                ActionRow(
                    title = stringResource(R.string.clipboard_clear_urls_update),
                    subtitle = stringResource(R.string.clipboard_clear_urls_update_subtitle),
                    trailing = {
                        TextButton(onClick = {
                            rulesPicker.launch(arrayOf("application/json"))
                        }) {
                            Text(stringResource(R.string.clipboard_clear_urls_choose_file))
                        }
                    },
                    showDivider = true,
                )
                ActionRow(
                    title = stringResource(R.string.clipboard_clear_urls_reset),
                    subtitle = stringResource(R.string.clipboard_clear_urls_reset_subtitle),
                    trailing = {
                        TextButton(onClick = {
                            if (ClearUrlsFilter.resetRules(context)) {
                                rulesMessage = clearUrlsResetDoneText
                                scope.launch(Dispatchers.IO) {
                                    val refreshed = ClearUrlsFilter.ruleInfo(context)
                                    withContext(Dispatchers.Main) {
                                        clearUrlsRuleInfo = refreshed
                                    }
                                }
                            }
                        }) {
                            Text(stringResource(R.string.clipboard_clear_urls_reset))
                        }
                    },
                )
                if (rulesMessage != null) {
                    Text(
                        text = rulesMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // F13c 快捷同步：与 QSTile 磁贴同一触发口径（一次同步 + Toast
            // 提示结果），经 ClipSyncCoordinator 跑真实同步；未配置不联网。
            SettingsGroup(title = stringResource(R.string.clipboard_quick_sync_title)) {
                Spacer(Modifier.height(4.dp))
                ActionRow(
                    title = stringResource(R.string.clipboard_quick_sync_now),
                    subtitle = stringResource(R.string.clipboard_quick_sync_hint),
                    trailing = {
                        Button(
                            onClick = {
                                scope.launch {
                                    val result = runCatching {
                                        QuickSyncTriggers.default.syncNow(context)
                                    }.getOrElse {
                                        QuickSyncResult.Failed(
                                            it.message ?: it.javaClass.simpleName,
                                        )
                                    }
                                    Toast.makeText(
                                        context,
                                        QuickSyncTileLogic.resolveMessage(context, result),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        ) {
                            Text(text = stringResource(R.string.clipboard_sync_action))
                        }
                    },
                )
            }

            // clipboard?id= 落点：只带 id 进页时出现。列表顺序与键盘
            // 面板同一来源（getEntriesOrNull）；目标行高亮＋滚到该条；
            // 读完仍无该 id 时给明确提示、不崩溃；读库失败（null）
            // 与“真无此条”不区分——两者都不是可定位的条目。
            if (initialClipboardId > 0) {
                val entries = deepLinkEntries
                if (entries != null) {
                    SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                        Spacer(Modifier.height(4.dp))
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
                                            .padding(12.dp)
                                    } else {
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 4.dp, vertical = 6.dp)
                                    },
                                )
                            }
                        }
                    }
                }
            }
    }
}

/** F13b：规则文件更新时刻（设置页展示用），无时刻时为空串。 */
private fun formatClearUrlsTime(millis: Long?): String =
    if (millis == null) {
        ""
    } else {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(millis))
    }
