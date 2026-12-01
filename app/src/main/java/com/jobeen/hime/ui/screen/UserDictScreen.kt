package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.screen.ScreenComponent.SwitchRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/** 用户词典设置界面的 UI 状态，由 UserDictActivity 持有并更新 */
class UserDictUiState {
    var dicts by mutableStateOf<List<String>?>(null)
    var selectedDict by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var busyMessage by mutableStateOf("")
    var webdavServer by mutableStateOf("")
    var webdavUsername by mutableStateOf("")
    var webdavPassword by mutableStateOf("")
    var webdavSyncPath by mutableStateOf("")
    var webdavAllowHttp by mutableStateOf(false)
    var lastUpload by mutableStateOf(0L)
    var lastDownload by mutableStateOf(0L)
    /** 后台定期同步（2026-10-29 批量第 5 项）：开关／间隔／上次结果 */
    var periodicSyncEnabled by mutableStateOf(false)
    var periodicIntervalHours by mutableStateOf(24)
    var lastPeriodicSync by mutableStateOf(0L)
    var lastPeriodicSyncOk by mutableStateOf(false)
    /** 服务器上的备份文件列表；非空时弹出选择对话框 */
    var remoteFiles by mutableStateOf<List<String>?>(null)
    /** 已删除词管理对话框：非空时打开，内容为当前已删词列表 */
    var deletedWords by mutableStateOf<List<String>?>(null)
    /** 合并前备份信息（恢复行副标题）：null 表示暂无备份，恢复行不可点 */
    var backupInfo by mutableStateOf<String?>(null)
    var noticeTitle by mutableStateOf("")
    var noticeMessage by mutableStateOf<String?>(null)
    /** 词典列表加载失败（超时/异常）时为真：区别于“加载中”（null）和“确实为空”（空表）。
     * 失败不锁死为空表，界面出重试入口；切后台再回来时 Activity 也会重载。 */
    var dictsLoadFailed by mutableStateOf(false)
}

private fun formatTime(time: Long, neverText: String): String {
    if (time <= 0L) return neverText
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(time))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserDictScreen(
    state: UserDictUiState,
    onBack: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onSaveWebDav: (server: String, username: String, password: String, syncPath: String) -> Unit,
    onAllowHttpChange: (Boolean) -> Unit,
    onUpload: () -> Unit,
    onDownload: () -> Unit,
    onUploadSchemes: () -> Unit,
    onDownloadSchemes: () -> Unit,
    onTestConnection: () -> Unit,
    onPickRemoteFile: (String) -> Unit,
    onDismissRemoteFiles: () -> Unit,
    onDismissNotice: () -> Unit,
    onShowDeletedWords: () -> Unit,
    onRestoreDeletedWord: (String) -> Unit,
    onDismissDeletedWords: () -> Unit,
    onRestoreBeforeMerge: () -> Unit,
    onOpenWordCreation: () -> Unit,
    onPeriodicSyncEnabledChange: (Boolean) -> Unit,
    onPeriodicIntervalChange: (Int) -> Unit,
    onRetryDictList: () -> Unit = {},
) {
    var showDictDialog by remember { mutableStateOf(false) }
    var showHttpRiskConfirm by remember { mutableStateOf(false) }
    var showRestoreConfirm by remember { mutableStateOf(false) }
    var showIntervalDialog by remember { mutableStateOf(false) }
    var serverText by remember { mutableStateOf(state.webdavServer) }
    var usernameText by remember { mutableStateOf(state.webdavUsername) }
    var passwordText by remember { mutableStateOf(state.webdavPassword) }
    var syncPathText by remember { mutableStateOf(state.webdavSyncPath) }

    val dicts = state.dicts
    val enabled = !state.busy && state.selectedDict != null

    // 分节导航（叶子页规范 §五 SectionNavRow）：本页 5 节＋末尾“其他”兜底节
    // （未入节的切换词典行）；页顶先出分节链接卡；点行用
    // LazyListState.animateScrollToItem 跳到对应节，不走搜索定位
    // （focusTitle / PendingFocus）。分节卡只在词典已加载时出现。
    val sectionListState = rememberLazyListState()
    val sectionScope = rememberCoroutineScope()
    val sectionNavIndex = if (state.busy) 1 else 0
    // 分节标题顺序必须与下方 LazyColumn 里的节顺序一致
    // （第 i 节在 item sectionNavIndex+1+i）。
    val sectionEntries = buildList {
        if (dicts != null && dicts.isNotEmpty()) {
            add(ScreenComponent.SectionNavEntry("word_creation", stringResource(R.string.word_creation_title)))
            add(ScreenComponent.SectionNavEntry("manual_backup", stringResource(R.string.user_dict_manual_backup)))
            add(ScreenComponent.SectionNavEntry("webdav_sync", stringResource(R.string.user_dict_webdav_sync)))
            add(ScreenComponent.SectionNavEntry("periodic_sync", stringResource(R.string.user_dict_periodic_sync)))
            add(ScreenComponent.SectionNavEntry("advanced", stringResource(R.string.user_dict_advanced)))
            if (dicts.size > 1) {
                add(ScreenComponent.SectionNavEntry("other", stringResource(R.string.settings_section_other)))
            }
        }
    }
    SettingsPageLazyScaffold(
        title = stringResource(R.string.user_dict),
        onBack = onBack,
    ) {
        LazyColumn(
            state = sectionListState,
            modifier = Modifier.fillMaxSize(),
        ) {
        if (state.busy) {
            item(key = "busy") {
                Text(
                    text = state.busyMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
            }
        }

            when {
                dicts == null && state.dictsLoadFailed -> {
                    item(key = "load_failed") {
                        // 加载失败态：不冒充“暂无词典”，给重试入口。
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = SettingsMetrics.Spacing.pageMargin),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = stringResource(R.string.user_dict_load_failed),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(SettingsMetrics.Spacing.rowGap))
                            androidx.compose.material3.Button(onClick = onRetryDictList) {
                                Text(stringResource(R.string.user_dict_retry))
                            }
                        }
                    }
                }
                dicts == null -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(SettingsMetrics.Spacing.sectionPadding),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                }
                dicts.isEmpty() -> {
                    item(key = "empty") {
                        Text(
                            text = stringResource(R.string.user_dict_no_dict),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(SettingsMetrics.Spacing.pageMargin),
                        )
                    }
                }
                else -> {
                    item(key = "section_nav") {
                        ScreenComponent.SectionNavCard(
                            entries = sectionEntries,
                            onSelect = { index ->
                                sectionScope.launch {
                                    sectionListState.animateScrollToItem(sectionNavIndex + 1 + index)
                                }
                            },
                        )
                    }
                    item(key = "word_creation") {
                    SettingsGroup(title = stringResource(R.string.word_creation_title)) {
                            NavRow(
                                title = stringResource(R.string.word_creation_title),
                                subtitle = stringResource(R.string.word_creation_desc),
                                onClick = { if (!state.busy) onOpenWordCreation() },
                            )
                        }
                    }

                    item(key = "manual_backup") {
                    SettingsGroup(title = stringResource(R.string.user_dict_manual_backup)) {
                            NavRow(
                                title = stringResource(R.string.user_dict_export),
                                subtitle = stringResource(R.string.user_dict_export_desc),
                                onClick = { if (enabled) onExport() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_import),
                                subtitle = stringResource(R.string.user_dict_import_desc),
                                onClick = { if (enabled) onImport() },
                            )
                        }
                    }

                    item(key = "webdav_sync") {
                    SettingsGroup(title = stringResource(R.string.user_dict_webdav_sync)) {
                            // WebDAV 表单：字段与保存逻辑不动，只收进分组卡片。
                            Column(Modifier.padding(vertical = SettingsMetrics.Spacing.rowVerticalPadding)) {
                                ScreenComponent.TextInputRow(
                                    title = stringResource(R.string.user_dict_server),
                                    value = serverText,
                                    onValueChange = { serverText = it },
                                    keyboardType = KeyboardType.Uri,
                                    placeholder = stringResource(R.string.user_dict_server_hint),
                                    enabled = !state.busy,
                                )
                                ScreenComponent.TextInputRow(
                                    title = stringResource(R.string.user_dict_username),
                                    value = usernameText,
                                    onValueChange = { usernameText = it },
                                    enabled = !state.busy,
                                )
                                ScreenComponent.TextInputRow(
                                    title = stringResource(R.string.user_dict_password),
                                    value = passwordText,
                                    onValueChange = { passwordText = it },
                                    password = true,
                                    enabled = !state.busy,
                                )
                                ScreenComponent.TextInputRow(
                                    title = stringResource(R.string.user_dict_sync_path),
                                    value = syncPathText,
                                    onValueChange = { syncPathText = it },
                                    keyboardType = KeyboardType.Uri,
                                    placeholder = stringResource(R.string.user_dict_sync_path_hint),
                                    enabled = !state.busy,
                                )
                                Spacer(Modifier.height(SettingsMetrics.Spacing.touchSpacing))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(SettingsMetrics.Spacing.touchSpacing, Alignment.End),
                                ) {
                                    OutlinedButton(
                                        onClick = onTestConnection,
                                        enabled = !state.busy,
                                    ) {
                                        Text(stringResource(R.string.user_dict_test_connection))
                                    }
                                    Button(
                                        onClick = { onSaveWebDav(serverText, usernameText, passwordText, syncPathText) },
                                        enabled = !state.busy,
                                    ) {
                                        Text(stringResource(R.string.user_dict_save))
                                    }
                                }
                            }
                        }
                    }


                    item(key = "periodic_sync") {
                    SettingsGroup(title = stringResource(R.string.user_dict_periodic_sync)) {
                            SwitchRow(
                                title = stringResource(R.string.user_dict_periodic_sync),
                                checked = state.periodicSyncEnabled,
                                onCheckedChange = onPeriodicSyncEnabledChange,
                                showDivider = true,
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_periodic_interval),
                                subtitle = stringResource(
                                    R.string.user_dict_periodic_every_hours,
                                    state.periodicIntervalHours,
                                ),
                                onClick = { showIntervalDialog = true },
                            )
                            val lastSyncText = if (state.lastPeriodicSync <= 0L) {
                                formatTime(0L, stringResource(R.string.user_dict_never))
                            } else {
                                formatTime(state.lastPeriodicSync, stringResource(R.string.user_dict_never)) + "（" +
                                    stringResource(
                                        if (state.lastPeriodicSyncOk) {
                                            R.string.user_dict_periodic_last_ok
                                        } else {
                                            R.string.user_dict_periodic_last_failed
                                        }
                                    ) + "）"
                            }
                            Text(
                                text = stringResource(
                                    R.string.user_dict_periodic_last_sync,
                                    lastSyncText,
                                ),
                                modifier = Modifier.padding(vertical = SettingsMetrics.Spacing.gapLarge),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }


                    item(key = "advanced") {
                    SettingsGroup(title = stringResource(R.string.user_dict_advanced)) {
                            Column(Modifier.padding(vertical = SettingsMetrics.Spacing.cardVerticalPadding)) {
                                SwitchRow(
                                    title = stringResource(R.string.user_dict_allow_http),
                                    checked = state.webdavAllowHttp,
                                    onCheckedChange = { wantOn ->
                                        // 开启必须先弹风险确认；关闭直接生效
                                        if (wantOn) showHttpRiskConfirm = true else onAllowHttpChange(false)
                                    },
                                    enabled = !state.busy,
                                )
                                Text(
                                    text = stringResource(R.string.user_dict_allow_http_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            NavRow(
                                title = stringResource(R.string.user_dict_upload),
                                subtitle = stringResource(R.string.user_dict_last_upload, formatTime(state.lastUpload, stringResource(R.string.user_dict_never))),
                                onClick = { if (enabled) onUpload() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_download),
                                subtitle = stringResource(
                                    R.string.user_dict_download_hint,
                                    formatTime(state.lastDownload, stringResource(R.string.user_dict_never)),
                                ),
                                onClick = { if (enabled) onDownload() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_upload_schemes),
                                subtitle = stringResource(R.string.user_dict_upload_schemes_hint),
                                onClick = { if (!state.busy) onUploadSchemes() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_download_schemes),
                                subtitle = stringResource(R.string.user_dict_download_schemes_hint),
                                onClick = { if (!state.busy) onDownloadSchemes() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_deleted_words),
                                subtitle = stringResource(R.string.user_dict_deleted_words_hint),
                                onClick = { if (!state.busy) onShowDeletedWords() },
                            )
                            NavRow(
                                title = stringResource(R.string.user_dict_backup_title),
                                subtitle = state.backupInfo
                                    ?: stringResource(R.string.user_dict_backup_none),
                                onClick = {
                                    if (!state.busy && state.backupInfo != null) {
                                        showRestoreConfirm = true
                                    }
                                },
                            )
                        }
                    }
                    if (dicts.size > 1) {
                        item(key = "other") {
                            SettingsGroup(title = stringResource(R.string.settings_section_other)) {
                                NavRow(
                                    title = state.selectedDict.orEmpty(),
                                    subtitle = stringResource(R.string.user_dict_switch_dict),
                                    onClick = { if (!state.busy) showDictDialog = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDictDialog && dicts != null) {
        SingleChoiceDialog(
            title = stringResource(R.string.user_dict),
            options = dicts,
            selectedIndex = dicts.indexOf(state.selectedDict).coerceAtLeast(0),
            onSelect = {
                state.selectedDict = dicts[it]
                showDictDialog = false
            },
            onDismiss = { showDictDialog = false },
        )
    }

    val remoteFiles = state.remoteFiles
    if (remoteFiles != null) {
        SingleChoiceDialog(
            title = stringResource(R.string.user_dict_pick_remote),
            options = remoteFiles,
            selectedIndex = 0,
            onSelect = { onPickRemoteFile(remoteFiles[it]) },
            onDismiss = onDismissRemoteFiles,
        )
    }

    val deletedWords = state.deletedWords
    if (deletedWords != null) {
        SettingsDialog(
            onDismissRequest = onDismissDeletedWords,
            title = stringResource(R.string.user_dict_deleted_words),
            scrollable = false,
            body = {
                if (deletedWords.isEmpty()) {
                    Text(stringResource(R.string.user_dict_deleted_words_empty))
                } else {
                    LazyColumn(Modifier.heightIn(max = SettingsMetrics.Spacing.dialogMaxHeight)) {
                        items(deletedWords) { word ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(word, Modifier.weight(1f))
                                TextButton(onClick = { onRestoreDeletedWord(word) }) {
                                    Text(stringResource(R.string.user_dict_restore))
                                }
                            }
                        }
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.user_dict_dialog_close),
                    onClick = onDismissDeletedWords,
                ),
            ),
        )
    }

    if (showHttpRiskConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showHttpRiskConfirm = false },
            title = stringResource(R.string.user_dict_allow_http_confirm_title),
            text = stringResource(R.string.user_dict_allow_http_confirm_msg),
            confirmText = stringResource(R.string.user_dict_allow_http_confirm_ok),
            onConfirm = {
                showHttpRiskConfirm = false
                onAllowHttpChange(true)
            },
            dismissText = stringResource(R.string.user_dict_cancel),
        )
    }

    if (showRestoreConfirm) {
        SettingsConfirmDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = stringResource(R.string.user_dict_restore_confirm_title),
            text = stringResource(R.string.user_dict_restore_confirm_msg),
            confirmText = stringResource(R.string.user_dict_restore_confirm_ok),
            onConfirm = {
                showRestoreConfirm = false
                onRestoreBeforeMerge()
            },
            dismissText = stringResource(R.string.user_dict_cancel),
        )
    }

    val noticeMsg = state.noticeMessage
    if (noticeMsg != null) {
        SettingsConfirmDialog(
            onDismissRequest = onDismissNotice,
            title = state.noticeTitle,
            text = noticeMsg,
            confirmText = stringResource(R.string.user_dict_dialog_close),
            onConfirm = onDismissNotice,
        )
    }

    if (showIntervalDialog) {
        val options = com.jobeen.hime.engine.rime.data.userdict.PeriodicSyncPrefs.INTERVAL_OPTIONS
        SingleChoiceDialog(
            title = stringResource(R.string.user_dict_periodic_interval),
            options = options.map {
                stringResource(R.string.user_dict_periodic_every_hours, it)
            },
            selectedIndex = options.indexOf(state.periodicIntervalHours),
            onSelect = { index ->
                onPeriodicIntervalChange(options[index])
                showIntervalDialog = false
            },
            onDismiss = { showIntervalDialog = false },
        )
    }
}
