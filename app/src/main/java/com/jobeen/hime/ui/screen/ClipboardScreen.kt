package com.jobeen.hime.ui.screen

import android.content.ClipData
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.clipboard.ClearUrlsFilter
import com.jobeen.hime.data.clipboard.ClipboardSuggestionTimeout
import com.jobeen.hime.data.clipboard.sync.QuickSyncResult
import com.jobeen.hime.data.clipboard.sync.QuickSyncTileLogic
import com.jobeen.hime.data.clipboard.sync.quickSyncNow
import com.jobeen.hime.data.manager.ClipboardEntryLocator
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.ui.screen.ScreenComponent.ActionRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SliderRow
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import com.jobeen.hime.ui.theme.prism.PrismGlassMenu
import com.jobeen.hime.ui.theme.prism.PrismGlassMenuItem
import com.jobeen.hime.ui.theme.prism.PrismMoreButton
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 剪贴板页（对齐外部皮肤：顶部两页签「剪贴板 | 设置」）。
 * - 剪贴板：搜索、收藏筛选 chip、记录卡片（点按拷贝 / 长按多选 / ⋮ 置顶·删除）、底部说明。
 * - 设置：外部皮肤式三开关卡（监听 → 提示条 → 自动提取验证码，前置未开时置灰）＋
 *   最大存储数量卡；其后保留 Hime 既有设置（提示条时长、保留天数、去重、粘贴后返回、
 *   链接清洗、快捷同步）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ClipboardScreen(
    onBack: () -> Unit,
    initialClipboardId: Long = -1L,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var clipTab by rememberSaveable { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<ClipboardManager.Entry>>(emptyList()) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var favOnly by remember { mutableStateOf(false) }
    var selectedTexts by remember { mutableStateOf<Set<String>>(emptySet()) }
    var menuEntry by remember { mutableStateOf<ClipboardManager.Entry?>(null) }
    var menuAnchor by remember { mutableStateOf<Pair<DpOffset, Dp>?>(null) }
    var clearConfirm by remember { mutableStateOf(false) }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
    val dateFormat = remember { SimpleDateFormat("yyyy年M月d日", Locale.CHINA) }

    LaunchedEffect(refreshTick) {
        entries = ClipboardManager.getEntriesOrNull(context) ?: emptyList()
    }

    val targetIndex = entries.let { ClipboardEntryLocator.indexOf(it, initialClipboardId) }
    val focusTitle = if (clipTab == 0 && initialClipboardId > 0 && targetIndex >= 0) {
        "clipboard_entry_$initialClipboardId"
    } else {
        null
    }
    val copiedText = stringResource(R.string.clipboard_copied)
    val pinLimitText = stringResource(R.string.clipboard_pin_limit, ClipboardManager.MAX_PINNED)
    val opFailedText = stringResource(R.string.clipboard_op_failed)
    val entryNotFoundText = stringResource(R.string.clipboard_entry_not_found)
    var deepLinkNotified by remember { mutableStateOf(false) }
    LaunchedEffect(entries, initialClipboardId) {
        if (!deepLinkNotified && initialClipboardId > 0 && entries.isNotEmpty() &&
            targetIndex < 0
        ) {
            deepLinkNotified = true
            Toast.makeText(context, entryNotFoundText, Toast.LENGTH_LONG).show()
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
    // F13d：提示条显示时长（秒），默认 3 秒；单字段哨兵：0 = 关闭
    // （不显示建议），−1 = 永不超时，>0 = 秒数。
    var suggestionTimeoutSeconds by remember {
        mutableFloatStateOf(
            ClipboardManager.getSuggestionTimeoutSeconds(context).toFloat(),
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

    // F13b 链接清洗：规则摘要与预览都在 IO 线程算。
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
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = stream.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > 8 * 1024 * 1024) return@use null
                        out.write(buf, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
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
        focusTitle = focusTitle,
        actions = {
            if (clipTab == 0) {
                PrismMoreButton(
                    contentDescription = stringResource(R.string.more),
                    onClick = { clearConfirm = true },
                )
            }
        },
        overlay = {
            val menuTarget = menuEntry
            PrismGlassMenu(
                expanded = menuTarget != null,
                onDismiss = { menuEntry = null },
                anchor = menuAnchor?.first,
                anchorTopY = menuAnchor?.second,
                items = listOf(
                    PrismGlassMenuItem(
                        stringResource(
                            if (menuTarget?.pinned == true) R.string.clipboard_unpin else R.string.clipboard_pin,
                        ),
                    ) {
                        menuEntry = null
                        if (menuTarget != null) {
                            scope.launch {
                                when (ClipboardManager.setPinned(
                                    context, menuTarget.text, !menuTarget.pinned,
                                )) {
                                    ClipboardManager.PinResult.Limit ->
                                        Toast.makeText(context, pinLimitText, Toast.LENGTH_SHORT).show()
                                    ClipboardManager.PinResult.Error ->
                                        Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                                    ClipboardManager.PinResult.Ok -> Unit
                                }
                                refreshTick++
                            }
                        }
                    },
                    PrismGlassMenuItem(stringResource(R.string.clipboard_copy_action)) {
                        menuEntry = null
                        if (menuTarget != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("hime", menuTarget.text))
                            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                        }
                    },
                    PrismGlassMenuItem(stringResource(R.string.common_delete)) {
                        menuEntry = null
                        if (menuTarget != null) {
                            scope.launch {
                                if (!ClipboardManager.removeEntry(context, menuTarget.text)) {
                                    Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                                }
                                refreshTick++
                            }
                        }
                    },
                ),
            )
        },
    ) {
        Spacer(Modifier.height(8.dp))
        // 外部皮肤顶部两页签：剪贴板 / 设置（与键盘字体页同一套轨道样式）。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(prismColors.fill)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            listOf(
                stringResource(R.string.clipboard_tab_list),
                stringResource(R.string.clipboard_tab_settings),
            ).forEachIndexed { index, title ->
                val selected = index == clipTab
                val accent = MaterialTheme.colorScheme.primary
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (selected) accent.copy(alpha = 0.18f)
                            else androidx.compose.ui.graphics.Color.Transparent,
                        )
                        .clickable { clipTab = index; selectedTexts = emptySet() }
                        .padding(horizontal = 2.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = title,
                        style = prismType.subheadline,
                        color = if (selected) accent else prismColors.secondaryLabel,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        if (clipTab == 0) {
            // ---- 剪贴板列表页签 ----
            PrismTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.clipboard_search_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HcFilterChip(
                    label = stringResource(R.string.clipboard_fav_chip),
                    selected = favOnly,
                    star = true,
                    onClick = { favOnly = !favOnly },
                )
            }
            Spacer(Modifier.height(12.dp))
            val filtered = entries.filter { e ->
                (!favOnly || e.pinned || e.isFavorite) &&
                    (query.isBlank() || e.text.contains(query.trim(), ignoreCase = true))
            }
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (entries.isEmpty()) R.string.clipboard_empty else R.string.clipboard_no_match,
                        ),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                    )
                }
            } else {
                filtered.forEachIndexed { index, entry ->
                    val isTarget = clipTab == 0 && initialClipboardId > 0 && entry.id == initialClipboardId
                    val anchorKey = if (isTarget) "clipboard_entry_$initialClipboardId" else null
                    val selected = entry.text in selectedTexts
                    ClipboardEntryCard(
                        entry = entry,
                        dateText = dateFormat.format(Date(entry.timestamp)),
                        highlighted = isTarget,
                        selected = selected,
                        anchorKey = anchorKey,
                        onCopy = {
                            clipboard.setPrimaryClip(ClipData.newPlainText("hime", entry.text))
                            Toast.makeText(context, copiedText, Toast.LENGTH_SHORT).show()
                        },
                        onLongPress = {
                            selectedTexts = if (selected) selectedTexts - entry.text else selectedTexts + entry.text
                        },
                        onMore = { anchor, top ->
                            menuAnchor = anchor to top
                            menuEntry = entry
                        },
                    )
                    if (index < filtered.lastIndex) Spacer(Modifier.height(10.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.clipboard_tap_to_copy_note),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (selectedTexts.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.clipboard_selected_count, selectedTexts.size),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.weight(1f),
                    )
                    PrismSmallButton(
                        text = stringResource(R.string.common_delete),
                        onClick = {
                            val toRemove = selectedTexts
                            selectedTexts = emptySet()
                            scope.launch {
                                if (!ClipboardManager.removeEntries(context, toRemove)) {
                                    Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                                }
                                refreshTick++
                            }
                        },
                        selected = false,
                    )
                }
            }
        } else {
            // ---- 设置页签 ----
            HcCard {
                HcSwitchRow(
                    title = stringResource(R.string.clipboard_watch_title),
                    subtitle = stringResource(R.string.clipboard_watch_desc),
                    checked = listeningEnabled,
                    onCheckedChange = {
                        listeningEnabled = it
                        ClipboardManager.setListeningEnabled(context, it)
                    },
                )
                Spacer(Modifier.height(6.dp))
                HcSwitchRow(
                    title = stringResource(R.string.clipboard_prompt_bar),
                    subtitle = if (!listeningEnabled) {
                        stringResource(R.string.clipboard_banner_requires_listener)
                    } else {
                        null
                    },
                    checked = promptEnabled,
                    enabled = listeningEnabled,
                    onCheckedChange = {
                        promptEnabled = it
                        ClipboardManager.setPromptEnabled(context, it)
                    },
                )
                Spacer(Modifier.height(6.dp))
                HcSwitchRow(
                    title = stringResource(R.string.clipboard_auto_extract_code),
                    subtitle = if (!listeningEnabled) {
                        stringResource(R.string.clipboard_banner_requires_listener)
                    } else if (!promptEnabled) {
                        stringResource(R.string.clipboard_auto_extract_code_requires_banner)
                    } else {
                        null
                    },
                    checked = autoExtractCode,
                    enabled = listeningEnabled && promptEnabled,
                    onCheckedChange = {
                        autoExtractCode = it
                        ClipboardManager.setAutoExtractCodeEnabled(context, it)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            // 剪贴板最大存储数量：标题＋右侧数值＋滑块（外部皮肤式卡片）。
            HcCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.clipboard_max_entries_title),
                        style = prismType.callout,
                        color = prismColors.label,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = maxEntries.toInt().toString(),
                        style = prismType.callout,
                        color = prismColors.secondaryLabel,
                    )
                }
                androidx.compose.material3.Slider(
                    value = maxEntries,
                    onValueChange = { maxEntries = it },
                    onValueChangeFinished = {
                        ClipboardManager.setMaxEntries(context, maxEntries.toInt())
                    },
                    valueRange = 20f..500f,
                    steps = 47,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(12.dp))

            SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                SliderRow(
                    title = stringResource(R.string.clipboard_suggestion_timeout),
                    value = suggestionTimeoutSeconds,
                    defaultValue = ClipboardSuggestionTimeout.DEFAULT_TIMEOUT_SECONDS.toFloat(),
                    valueLabel = if (suggestionTimeoutSeconds.toInt() ==
                        ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS
                    ) {
                        stringResource(R.string.clipboard_suggestion_timeout_never_value)
                    } else if (suggestionTimeoutSeconds.toInt() == 0) {
                        stringResource(R.string.clipboard_suggestion_timeout_off)
                    } else {
                        stringResource(
                            R.string.clipboard_suggestion_timeout_value,
                            suggestionTimeoutSeconds.toInt(),
                        )
                    },
                    range = ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS.toFloat()..
                        ClipboardSuggestionTimeout.MAX_TIMEOUT_SECONDS.toFloat(),
                    steps = ClipboardSuggestionTimeout.MAX_TIMEOUT_SECONDS -
                        ClipboardSuggestionTimeout.NEVER_TIMEOUT_SECONDS - 1,
                    onValueChange = { suggestionTimeoutSeconds = it },
                    onValueChangeFinished = {
                        ClipboardManager.setSuggestionTimeoutSeconds(
                            context,
                            ClipboardSuggestionTimeout.sliderValueToSeconds(
                                suggestionTimeoutSeconds,
                            ),
                        )
                    },
                    enabled = listeningEnabled && promptEnabled,
                )
                Text(
                    text = stringResource(R.string.clipboard_suggestion_timeout_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
                if (!listeningEnabled) {
                    Text(
                        text = stringResource(R.string.clipboard_banner_requires_listener),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SettingsGroup(title = stringResource(R.string.clipboard_history)) {
                SliderRow(
                    title = stringResource(R.string.clipboard_retention_days),
                    value = retentionDays,
                    defaultValue = 30f,
                    valueLabel = stringResource(R.string.clipboard_retention_days_value, retentionDays.toInt()),
                    range = 1f..365f,
                    onValueChange = { retentionDays = it },
                    onValueChangeFinished = {
                        ClipboardManager.setRetentionDays(context, retentionDays.toInt())
                    },
                )
            }
            Spacer(Modifier.height(12.dp))

            SettingsGroup(title = stringResource(R.string.clipboard_rules)) {
                SwitchRow(
                    title = stringResource(R.string.clipboard_dedup),
                    checked = dedupEnabled,
                    onCheckedChange = {
                        dedupEnabled = it
                        ClipboardManager.setDedupEnabled(context, it)
                    },
                )
                SwitchRow(
                    title = stringResource(R.string.clipboard_return_after_paste),
                    checked = returnAfterPaste,
                    onCheckedChange = {
                        returnAfterPaste = it
                        ClipboardManager.setReturnAfterPasteEnabled(context, it)
                    },
                )
            }
            Spacer(Modifier.height(12.dp))

            SettingsGroup(title = stringResource(R.string.clipboard_clear_urls)) {
                SwitchRow(
                    title = stringResource(R.string.clipboard_clear_urls),
                    checked = clearUrlsEnabled,
                    onCheckedChange = {
                        clearUrlsEnabled = it
                        ClearUrlsFilter.setEnabled(context, it)
                    },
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
                        color = prismColors.secondaryLabel,
                    )
                }
                if (!clearUrlsEnabled) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.clipboard_clear_urls_disabled_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                } else {
                    Spacer(Modifier.height(8.dp))
                    PrismTextField(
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
                                color = prismColors.secondaryLabel,
                            )
                            Text(
                                text = result.original,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.clipboard_clear_urls_cleaned),
                                style = MaterialTheme.typography.bodyMedium,
                                color = prismColors.secondaryLabel,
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
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                }
                ActionRow(
                    title = stringResource(R.string.clipboard_clear_urls_update),
                    trailing = {
                        PrismTextButton(
                            text = stringResource(R.string.clipboard_clear_urls_choose_file),
                            onClick = {
                                rulesPicker.launch(arrayOf("application/json"))
                            },
                        )
                    },
                )
                ActionRow(
                    title = stringResource(R.string.clipboard_clear_urls_reset),
                    trailing = {
                        PrismTextButton(
                            text = stringResource(R.string.clipboard_clear_urls_reset),
                            onClick = {
                                if (ClearUrlsFilter.resetRules(context)) {
                                    rulesMessage = clearUrlsResetDoneText
                                    scope.launch(Dispatchers.IO) {
                                        val refreshed = ClearUrlsFilter.ruleInfo(context)
                                        withContext(Dispatchers.Main) {
                                            clearUrlsRuleInfo = refreshed
                                        }
                                    }
                                }
                            },
                        )
                    },
                )
                if (rulesMessage != null) {
                    Text(
                        text = rulesMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SettingsGroup(title = stringResource(R.string.clipboard_quick_sync_title)) {
                ActionRow(
                    title = stringResource(R.string.clipboard_quick_sync_now),
                    trailing = {
                        PrismSmallButton(
                            text = stringResource(R.string.clipboard_sync_action),
                            onClick = {
                                scope.launch {
                                    val result = runCatching {
                                        quickSyncNow(context)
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
                        )
                    },
                )
            }
        }
    }

    if (clearConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { clearConfirm = false },
            title = stringResource(R.string.clipboard_clear_title),
            text = stringResource(R.string.clipboard_clear_confirm),
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                clearConfirm = false
                scope.launch {
                    if (!ClipboardManager.clearAll(context)) {
                        Toast.makeText(context, opFailedText, Toast.LENGTH_SHORT).show()
                    }
                    selectedTexts = emptySet()
                    refreshTick++
                }
            },
            dismissText = stringResource(R.string.cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}

/** 外部皮肤式收藏筛选 chip：描边药丸，选中时强调色底。 */
/** 剪贴板记录卡：文本＋日期＋⋮；点按拷贝、长按多选。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ClipboardEntryCard(
    entry: ClipboardManager.Entry,
    dateText: String,
    highlighted: Boolean,
    selected: Boolean,
    anchorKey: String?,
    onCopy: () -> Unit,
    onLongPress: () -> Unit,
    onMore: (DpOffset, Dp) -> Unit,
) {
    val density = LocalDensity.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val accent = MaterialTheme.colorScheme.primary
    val pinLabel = stringResource(R.string.clipboard_pin)
    val favLabel = stringResource(R.string.clipboard_fav_chip)
    HcCard(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (anchorKey != null) Modifier.rowAnchor(anchorKey) else Modifier)
            .onGloballyPositioned { coords = it }
            .combinedClickable(onClick = onCopy, onLongClick = onLongPress),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = entry.text,
                    style = prismType.callout,
                    color = if (highlighted) accent else prismColors.label,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(dateText)
                        if (entry.pinned) append(" · ").append(pinLabel)
                        if (entry.isFavorite) append(" · ").append(favLabel)
                    },
                    style = prismType.footnote,
                    color = prismColors.secondaryLabel,
                )
            }
            Spacer(Modifier.width(8.dp))
            PrismMoreButton(
                contentDescription = stringResource(R.string.more),
                onClick = {
                    val c = coords
                    if (c != null) {
                        with(density) {
                            val right = c.positionInRoot().x.toDp() + c.size.width.toDp()
                            val bottom = c.positionInRoot().y.toDp() + c.size.height.toDp()
                            val top = c.positionInRoot().y.toDp()
                            onMore(DpOffset(right, bottom), top)
                        }
                    }
                },
            )
        }
    }
}

/** F13b：规则文件更新时刻（设置页展示用），无时刻时为空串。 */
private fun formatClearUrlsTime(millis: Long?): String =
    if (millis == null) {
        ""
    } else {
        FileStamp.formatDisplay(millis)
    }
