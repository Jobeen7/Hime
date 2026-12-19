package com.jobeen.hime.ui.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.PrismTextButton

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
    return FileStamp.formatDisplay(time)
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
    // G3-P2-1：WebDAV 对话框开关与输入态改 rememberSaveable——旋转后
    // 对话框不关、已填服务端／账号／路径不丢（口令例外，见下）。
    var showWebDavPage by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = showWebDavPage) { if (!state.busy) showWebDavPage = false }
    var showDictDialog by rememberSaveable { mutableStateOf(false) }
    var showHttpRiskConfirm by rememberSaveable { mutableStateOf(false) }
    var showRestoreConfirm by rememberSaveable { mutableStateOf(false) }
    var showIntervalDialog by rememberSaveable { mutableStateOf(false) }
    var serverText by rememberSaveable { mutableStateOf(state.webdavServer) }
    var usernameText by rememberSaveable { mutableStateOf(state.webdavUsername) }
    // 安全：WebDAV 口令不进 saved instance state，旋转后从已保存配置重读。
    var passwordText by remember { mutableStateOf(state.webdavPassword) }
    var syncPathText by rememberSaveable { mutableStateOf(state.webdavSyncPath) }

    val dicts = state.dicts
    val enabled = !state.busy && state.selectedDict != null

    SettingsPageScaffold(
        title = stringResource(if (showWebDavPage) R.string.user_dict_webdav_sync else R.string.user_dict),
        onBack = { if (showWebDavPage) { if (!state.busy) showWebDavPage = false } else onBack() },
    ) {
        if (state.busy) {
                Text(
                    text = state.busyMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = prismColors.secondaryLabel,
                )
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }

            if (showWebDavPage) {
                    SettingsGroup(title = stringResource(R.string.user_dict_webdav_sync)) {
                        // WebDAV 表单：字段与保存逻辑不动，只收进分组卡片。
                        Column(Modifier.padding(vertical = 12.dp)) {
                            PrismTextField(
                                value = serverText,
                                onValueChange = { serverText = it },
                                label = { Text(stringResource(R.string.user_dict_server)) },
                                placeholder = { Text(stringResource(R.string.user_dict_server_hint)) },
                                singleLine = true,
                                enabled = !state.busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            PrismTextField(
                                value = usernameText,
                                onValueChange = { usernameText = it },
                                label = { Text(stringResource(R.string.user_dict_username)) },
                                singleLine = true,
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            PrismTextField(
                                value = passwordText,
                                onValueChange = { passwordText = it },
                                label = { Text(stringResource(R.string.user_dict_password)) },
                                singleLine = true,
                                enabled = !state.busy,
                                visualTransformation = if (passwordText.isEmpty()) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            PrismTextField(
                                value = syncPathText,
                                onValueChange = { syncPathText = it },
                                label = { Text(stringResource(R.string.user_dict_sync_path)) },
                                placeholder = { Text(stringResource(R.string.user_dict_sync_path_hint)) },
                                singleLine = true,
                                enabled = !state.busy,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                PrismWideButton(
                                    text = stringResource(R.string.user_dict_test_connection),
                                    modifier = Modifier.weight(1f),
                                    primary = false,
                                    onClick = onTestConnection,
                                    // 安全：表单未保存时禁用测试，避免测的是旧
                                    // 服务器却误以为新地址已验证（先保存再测）。
                                    enabled = !state.busy &&
                                        serverText == state.webdavServer &&
                                        usernameText == state.webdavUsername &&
                                        passwordText == state.webdavPassword &&
                                        syncPathText == state.webdavSyncPath,
                                )
                                PrismWideButton(
                                    text = stringResource(R.string.user_dict_save),
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSaveWebDav(serverText, usernameText, passwordText, syncPathText) },
                                    enabled = !state.busy,
                                )
                            }
                        }
                    }
            } else when {
                dicts == null && state.dictsLoadFailed -> {
                    // 加载失败态：不冒充“暂无词典”，给重试入口。
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.user_dict_load_failed),
                            style = MaterialTheme.typography.bodyMedium,
                            color = prismColors.secondaryLabel,
                        )
                        Spacer(Modifier.height(12.dp))
                        PrismWideButton(
                            text = stringResource(R.string.user_dict_retry),
                            onClick = onRetryDictList,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                dicts == null -> {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(32.dp)
                            .align(Alignment.CenterHorizontally),
                    )
                }
                dicts.isEmpty() -> {
                    Text(
                        text = stringResource(R.string.user_dict_no_dict),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                else -> {
                    SettingsGroup(title = stringResource(R.string.word_creation_title)) {
                        if (dicts.size > 1) {
                            PrismRow(
                                horizontalPadding = 0.dp,
                                title = state.selectedDict.orEmpty(),
                                modifier = Modifier.rowAnchor(state.selectedDict.orEmpty()),
                                onClick = { if (!state.busy) showDictDialog = true },
                            )
                        }
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.word_creation_title),
                            modifier = Modifier.rowAnchor(stringResource(R.string.word_creation_title)),
                            onClick = { if (!state.busy) onOpenWordCreation() },
                        )
                    }

                    SettingsGroup(title = stringResource(R.string.user_dict_manual_backup)) {
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_export),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_export)),
                            onClick = { if (enabled) onExport() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_import),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_import)),
                            onClick = { if (enabled) onImport() },
                        )
                    }

                    SettingsGroup(title = stringResource(R.string.user_dict_webdav_sync)) {
                        PrismRow(
                            title = stringResource(R.string.user_dict_server),
                            subtitle = state.webdavServer.ifBlank { stringResource(R.string.user_dict_server_hint) },
                            horizontalPadding = 0.dp,
                            enabled = !state.busy,
                            onClick = { showWebDavPage = true },
                        )
                    }

                    SettingsGroup(title = stringResource(R.string.user_dict_periodic_sync)) {
                        val periodicSyncSwitchChange: (Boolean) -> Unit = onPeriodicSyncEnabledChange
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_periodic_sync),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_periodic_sync)),
                            onClick = { periodicSyncSwitchChange(!state.periodicSyncEnabled) },
                            showChevron = false,
                            trailing = {
                                PrismSwitch(checked = state.periodicSyncEnabled, onCheckedChange = periodicSyncSwitchChange)
                            },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_periodic_interval),
                            subtitle = stringResource(
                                R.string.user_dict_periodic_every_hours,
                                state.periodicIntervalHours,
                            ),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_periodic_interval)),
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
                            modifier = Modifier.padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = prismColors.secondaryLabel,
                        )
                    }


                    SettingsGroup(title = stringResource(R.string.user_dict_advanced)) {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            val allowHttpSwitchChange: (Boolean) -> Unit = { wantOn ->
                                    // 开启必须先弹风险确认；关闭直接生效
                                    if (wantOn) showHttpRiskConfirm = true else onAllowHttpChange(false)
                                }
                            PrismRow(
                                horizontalPadding = 0.dp,
                                title = stringResource(R.string.user_dict_allow_http),
                                modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_allow_http)),
                                onClick = { allowHttpSwitchChange(!state.webdavAllowHttp) },
                                showChevron = false,
                                enabled = !state.busy,
                                trailing = {
                                    PrismSwitch(checked = state.webdavAllowHttp, onCheckedChange = allowHttpSwitchChange, enabled = !state.busy)
                                },
                            )
                            Text(
                                text = stringResource(R.string.user_dict_allow_http_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = prismColors.secondaryLabel,
                            )
                            // P1-2：开启期间常驻警示（不只开关下方的小字说明），
                            // 关掉开关即消失。
                            if (state.webdavAllowHttp) {
                                Text(
                                    text = stringResource(R.string.user_dict_allow_http_enabled_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_upload),
                            subtitle = stringResource(R.string.user_dict_last_upload, formatTime(state.lastUpload, stringResource(R.string.user_dict_never))),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_upload)),
                            onClick = { if (enabled) onUpload() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_download),
                            subtitle = stringResource(
                                R.string.user_dict_last_download,
                                formatTime(state.lastDownload, stringResource(R.string.user_dict_never)),
                            ),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_download)),
                            onClick = { if (enabled) onDownload() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_upload_schemes),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_upload_schemes)),
                            onClick = { if (!state.busy) onUploadSchemes() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_download_schemes),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_download_schemes)),
                            onClick = { if (!state.busy) onDownloadSchemes() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_deleted_words),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_deleted_words)),
                            onClick = { if (!state.busy) onShowDeletedWords() },
                        )
                        PrismRow(
                            horizontalPadding = 0.dp,
                            title = stringResource(R.string.user_dict_backup_title),
                            subtitle = state.backupInfo
                                ?: stringResource(R.string.user_dict_backup_none),
                            modifier = Modifier.rowAnchor(stringResource(R.string.user_dict_backup_title)),
                            onClick = {
                                if (!state.busy && state.backupInfo != null) {
                                    showRestoreConfirm = true
                                }
                            },
                        )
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
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(deletedWords) { word ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(word, Modifier.weight(1f))
                                PrismTextButton(
                                    text = stringResource(R.string.user_dict_restore),
                                    onClick = { onRestoreDeletedWord(word) },
                                )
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
