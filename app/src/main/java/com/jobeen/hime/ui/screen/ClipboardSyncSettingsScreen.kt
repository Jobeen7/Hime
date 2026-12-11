// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.clipboard.sync.ClipSyncBackend
import com.jobeen.hime.data.clipboard.sync.ClipSyncCoordinator
import com.jobeen.hime.data.clipboard.sync.ClipSyncFilterRules
import com.jobeen.hime.data.clipboard.sync.ClipSyncPrefs
import com.jobeen.hime.data.clipboard.sync.ClipSyncServerConfig
import com.jobeen.hime.data.database.ClipboardDatabase
import com.jobeen.hime.data.database.ClipboardGroup
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F13 剪贴板跨设备同步设置页（本文件自有，不动其他设置页）：
 * 服务端档案（后端三选一＋地址＋账号口令）、连通性测试、立即同步、
 * 快捷同步开关、过滤规则（禁用后缀/最大体积/文本长度）。
 * 默认不配置、不联网；密码只存本机偏好。
 * 链接清洗（F13b）与建议超时（F13d）不在本页，由各自兄弟项接线。
 */
@Composable
fun ClipboardSyncSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var config by remember { mutableStateOf(ClipSyncPrefs.loadConfig(context)) }
    var rules by remember { mutableStateOf(ClipSyncPrefs.loadFilterRules(context)) }
    var quickSync by remember { mutableStateOf(ClipSyncPrefs.isQuickSyncEnabled(context)) }
    var imagesSync by remember { mutableStateOf(ClipSyncPrefs.isAttachmentSyncEnabled(context)) }
    // 结果只存原始值，文案在组合期取（回调里调 context.getString 会被 lint 拦，
    // 见 BuiltinThemeScreen :183-187 的做法）。
    var testPassed by remember { mutableStateOf<Boolean?>(null) }
    var lastSync by remember { mutableStateOf<ClipSyncCoordinator.SyncResult?>(null) }
    // 明文开关开启须先弹风险确认（与 WebDAV 的允许明文 HTTP 同款）；关闭直接生效。
    var showPlaintextConfirm by remember { mutableStateOf(false) }
    val testResultText = testPassed?.let {
        stringResource(
            if (it) R.string.clipboard_sync_test_ok else R.string.clipboard_sync_test_fail,
        )
    }
    val syncResultText = when (val r = lastSync) {
        null -> null
        ClipSyncCoordinator.SyncResult.NotConfigured ->
            stringResource(R.string.clipboard_sync_not_configured)
        is ClipSyncCoordinator.SyncResult.Succeeded ->
            if (r.unverifiedAttachments > 0) {
                stringResource(
                    R.string.clipboard_sync_done_unverified,
                    r.pulled, r.pushed, r.rejected, r.unverifiedAttachments,
                )
            } else {
                stringResource(R.string.clipboard_sync_done, r.pulled, r.pushed, r.rejected)
            }
        is ClipSyncCoordinator.SyncResult.Failed ->
            stringResource(R.string.clipboard_sync_failed, r.reason)
    }
    // 分组表只读一次（IO 线程）：不同步的分组按开关写回过滤规则。
    var groups by remember { mutableStateOf<List<ClipboardGroup>>(emptyList()) }
    LaunchedEffect(Unit) {
        groups = runCatching {
            withContext(Dispatchers.IO) {
                ClipboardDatabase.getInstance(context).clipboardDao().getAllGroups()
            }
        }.getOrDefault(emptyList())
    }

    fun saveConfig(next: ClipSyncServerConfig) {
        config = next
        ClipSyncPrefs.saveConfig(context, next)
    }

    // S22：后端切走 OneClip 时停常驻 SSE 监听（下次 OneClip 同步成功再挂）。
    fun selectBackend(backend: ClipSyncBackend) {
        if (backend != ClipSyncBackend.ONE_CLIP) ClipSyncCoordinator.stopOneClipLiveSync()
        saveConfig(config.copy(backend = backend))
    }

    fun saveRules(next: ClipSyncFilterRules) {
        rules = next
        ClipSyncPrefs.saveFilterRules(context, next)
    }

    SettingsPageScaffold(
        title = stringResource(R.string.clipboard_sync_title),
        onBack = onBack,
    ) {
        SettingsGroup(title = stringResource(R.string.clipboard_sync_server)) {
            // 剪贴板同步门控（原合并页分流）。
            MergedGateRow(MergeFeatureGate.Feature.CLIPBOARD_SYNC)
            Spacer(Modifier.height(4.dp))
            for (backend in ClipSyncBackend.entries) {
                PrismRow(
                    title = stringResource(
                        when (backend) {
                            ClipSyncBackend.SYNC_CLIPBOARD -> R.string.clipboard_sync_backend_syncclipboard
                            ClipSyncBackend.ONE_CLIP -> R.string.clipboard_sync_backend_oneclip
                            ClipSyncBackend.CLIP_CASCADE -> R.string.clipboard_sync_backend_clipcascade
                        },
                    ),
                    onClick = { selectBackend(backend) },
                    showChevron = false,
                    leading = {
                        RadioButton(
                            selected = config.backend == backend,
                            onClick = { selectBackend(backend) },
                        )
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            // B4(b)：按后端明示拉取范围（SyncClipboard 全量历史分页、
            // OneClip 仅最新一条、ClipCascade 只推不拉；三后端删除均不同步）。
            Text(
                text = stringResource(
                    when (config.backend) {
                        ClipSyncBackend.SYNC_CLIPBOARD -> R.string.clipboard_sync_scope_syncclipboard
                        ClipSyncBackend.ONE_CLIP -> R.string.clipboard_sync_scope_oneclip
                        ClipSyncBackend.CLIP_CASCADE -> R.string.clipboard_sync_scope_clipcascade
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = config.serverAddress,
                onValueChange = { saveConfig(config.copy(serverAddress = it)) },
                label = { Text(stringResource(R.string.clipboard_sync_address)) },
                placeholder = { Text(stringResource(R.string.clipboard_sync_address_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            // S22：HTTP 明文警示——地址写明 http:// 时明说凭据与剪贴板内容走明文，
            // 只在可信网络用；默认裸 host 走 https；显式 http:// 须开下方明文开关。
            if (config.serverAddress.trim().startsWith("http://", ignoreCase = true)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.clipboard_sync_http_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 明文同步开关（与 WebDAV 的允许明文 HTTP 同款）：默认关闭，
            // 关时 http:// / ws:// 地址直接拒绝同步；开启须先弹风险确认。
            val plaintextTitle = stringResource(R.string.clipboard_sync_allow_plaintext)
            val onPlaintextChange: (Boolean) -> Unit = { wantOn ->
                if (wantOn) showPlaintextConfirm = true
                else saveConfig(config.copy(allowPlaintext = false))
            }
            PrismRow(
                title = plaintextTitle,
                onClick = { onPlaintextChange(!config.allowPlaintext) },
                showChevron = false,
                modifier = Modifier.rowAnchor(plaintextTitle),
                trailing = {
                    PrismSwitch(
                        checked = config.allowPlaintext,
                        onCheckedChange = onPlaintextChange,
                    )
                },
            )
            Text(
                text = stringResource(R.string.clipboard_sync_allow_plaintext_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (config.allowPlaintext) {
                Text(
                    text = stringResource(R.string.clipboard_sync_allow_plaintext_enabled_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(8.dp))
            // S22：OneClip 无鉴权——账号口令框在该后端下是摆设，隐藏并注明，
            // 不让用户误以为填了口令就安全；其余后端照常显示。
            if (config.backend == ClipSyncBackend.ONE_CLIP) {
                Text(
                    text = stringResource(R.string.clipboard_sync_oneclip_no_auth),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                OutlinedTextField(
                    value = config.username,
                    onValueChange = { saveConfig(config.copy(username = it)) },
                    label = { Text(stringResource(R.string.clipboard_sync_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = config.password,
                    onValueChange = { saveConfig(config.copy(password = it)) },
                    label = { Text(stringResource(R.string.clipboard_sync_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!config.isConfigured) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.clipboard_sync_not_configured),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(8.dp))
            val testTitle = stringResource(R.string.clipboard_sync_test)
            PrismRow(
                title = testTitle,
                subtitle = testResultText,
                showChevron = false,
                modifier = Modifier.rowAnchor(testTitle),
                trailing = {
                    Button(
                        enabled = config.isConfigured,
                        onClick = {
                            testPassed = null
                            scope.launch {
                                testPassed = ClipSyncCoordinator.testConnection(context)
                            }
                        },
                    ) { Text(stringResource(R.string.clipboard_sync_test_button)) }
                },
            )
            val syncNowTitle = stringResource(R.string.clipboard_sync_now)
            PrismRow(
                title = syncNowTitle,
                subtitle = syncResultText,
                showChevron = false,
                modifier = Modifier.rowAnchor(syncNowTitle),
                trailing = {
                    Button(
                        enabled = config.isConfigured,
                        onClick = {
                            lastSync = null
                            scope.launch {
                                lastSync = ClipSyncCoordinator.syncNow(context)
                            }
                        },
                    ) { Text(stringResource(R.string.clipboard_sync_now_button)) }
                },
            )
            val quickSyncTitle = stringResource(R.string.clipboard_sync_quick)
            val onQuickSyncChange: (Boolean) -> Unit = {
                quickSync = it
                ClipSyncPrefs.setQuickSyncEnabled(context, it)
            }
            PrismRow(
                title = quickSyncTitle,
                onClick = { onQuickSyncChange(!quickSync) },
                showChevron = false,
                modifier = Modifier.rowAnchor(quickSyncTitle),
                trailing = {
                    PrismSwitch(
                        checked = quickSync,
                        onCheckedChange = onQuickSyncChange,
                    )
                },
            )
            Text(
                text = stringResource(R.string.clipboard_sync_quick_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // B5(a)：图片/文件同步独立开关，默认关闭。
            val imagesSyncTitle = stringResource(R.string.clipboard_sync_images)
            val onImagesSyncChange: (Boolean) -> Unit = {
                imagesSync = it
                ClipSyncPrefs.setAttachmentSyncEnabled(context, it)
            }
            PrismRow(
                title = imagesSyncTitle,
                onClick = { onImagesSyncChange(!imagesSync) },
                showChevron = false,
                modifier = Modifier.rowAnchor(imagesSyncTitle),
                trailing = {
                    PrismSwitch(
                        checked = imagesSync,
                        onCheckedChange = onImagesSyncChange,
                    )
                },
            )
            Text(
                text = stringResource(R.string.clipboard_sync_images_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SettingsGroup(title = stringResource(R.string.clipboard_sync_filter)) {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = rules.blockedExtensions.joinToString(", "),
                onValueChange = { text ->
                    val exts = text.split(',', ' ', ';')
                        .map { it.trim().removePrefix(".").lowercase() }
                        .filter { it.isNotEmpty() }.toSet()
                    saveRules(rules.copy(blockedExtensions = exts))
                },
                label = { Text(stringResource(R.string.clipboard_sync_blocked_ext)) },
                placeholder = { Text(stringResource(R.string.clipboard_sync_blocked_ext_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = (rules.maxFileSizeBytes?.let { it / (1024 * 1024) } ?: 0L).toString(),
                onValueChange = { text ->
                    val mb = text.toLongOrNull()?.coerceIn(0, 1024) ?: return@OutlinedTextField
                    saveRules(
                        rules.copy(
                            maxFileSizeBytes = if (mb <= 0) null else mb * 1024 * 1024,
                        ),
                    )
                },
                label = { Text(stringResource(R.string.clipboard_sync_max_file_mb)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = (rules.minTextChars ?: 0).toString(),
                    onValueChange = { text ->
                        val v = text.toIntOrNull()?.coerceIn(0, 100_000) ?: return@OutlinedTextField
                        saveRules(rules.copy(minTextChars = if (v <= 0) null else v))
                    },
                    label = { Text(stringResource(R.string.clipboard_sync_min_text)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                OutlinedTextField(
                    value = (rules.maxTextChars ?: 0).toString(),
                    onValueChange = { text ->
                        val v = text.toIntOrNull()?.coerceIn(0, 100_000) ?: return@OutlinedTextField
                        saveRules(rules.copy(maxTextChars = if (v <= 0) null else v))
                    },
                    label = { Text(stringResource(R.string.clipboard_sync_max_text)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        SettingsGroup(title = stringResource(R.string.clipboard_sync_excluded_groups)) {
            Spacer(Modifier.height(4.dp))
            if (groups.isEmpty()) {
                Text(
                    text = stringResource(R.string.clipboard_sync_excluded_groups_none),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                for (group in groups) {
                    val excluded = group.id in rules.excludedGroupIds
                    val onGroupSyncChange: (Boolean) -> Unit = { sync ->
                        val next = if (sync) {
                            rules.excludedGroupIds - group.id
                        } else {
                            rules.excludedGroupIds + group.id
                        }
                        saveRules(rules.copy(excludedGroupIds = next))
                    }
                    PrismRow(
                        title = group.name,
                        onClick = { onGroupSyncChange(excluded) },
                        showChevron = false,
                        modifier = Modifier.rowAnchor(group.name),
                        trailing = {
                            PrismSwitch(
                                checked = !excluded,
                                onCheckedChange = onGroupSyncChange,
                            )
                        },
                    )
                }
                Text(
                    text = stringResource(R.string.clipboard_sync_excluded_groups_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showPlaintextConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showPlaintextConfirm = false },
            title = stringResource(R.string.clipboard_sync_allow_plaintext_confirm_title),
            text = stringResource(R.string.clipboard_sync_allow_plaintext_confirm_msg),
            confirmText = stringResource(R.string.clipboard_sync_allow_plaintext_confirm_ok),
            onConfirm = {
                showPlaintextConfirm = false
                saveConfig(config.copy(allowPlaintext = true))
            },
            dismissText = stringResource(R.string.user_dict_cancel),
        )
    }
}
