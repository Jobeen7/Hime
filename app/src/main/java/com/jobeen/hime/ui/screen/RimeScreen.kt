// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jobeen.hime.R
import com.jobeen.hime.data.manager.RimeSyncPrefs
import com.jobeen.hime.data.manager.SchemeDirs
import java.net.URLEncoder
import com.jobeen.hime.engine.rime.data.userdict.UserDictPrefs
import com.jobeen.hime.engine.rime.data.userdict.WebDavSync
import com.jobeen.hime.error.DeepErrorMapper
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismSwitch
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * RIME 页：只含 Lee 定的 6 项，不加日志、不加简繁切换。
 * 部署／同步只走主页 FAB，本页不设入口；重置只留关于页，本页不设入口；
 * 方案列表管理 = 跳转现有管理页；通知开关 = 键盘 RIME 通知；
 * 同步文件夹与完整远程路径均可点按编辑：文件夹名是目录同步的远端
 * 文件夹标识（对齐 Rime 原生多设备同步的 installation_id 角色，改后
 * 下次同步即以新文件夹为词典合并对象）；完整路径 = 同步根／文件夹／
 * 当前目录，编辑时只允许改同步路径与文件夹，服务器地址仍归用户词典页。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RimeScreen(
    onBack: () -> Unit,
    onAssistantClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 回调内不可用 stringResource，提前在组合阶段解析
    val msgCleanupEmpty = stringResource(R.string.rime_sync_cleanup_empty)
    val msgFolderInvalid = stringResource(R.string.rime_sync_folder_invalid)
    val msgPathInvalid = stringResource(R.string.rime_sync_path_invalid)
    val msgPathServerChanged = stringResource(R.string.rime_sync_path_server_changed)
    // 带参格式串：参数只在回调内才知道，先取格式串、回调内 String.format（P3-30）。
    val fmtCleanupDone = stringResource(R.string.rime_sync_cleanup_done)
    val fmtCleanupFailedCount = stringResource(R.string.rime_sync_cleanup_failed_count)
    var noticeEnabled by remember { mutableStateOf(true) }
    var syncFolderUuid by remember { mutableStateOf("") }
    var syncRemotePath by remember { mutableStateOf("") }
    var webdavConfigured by remember { mutableStateOf(false) }
    // 编辑弹窗状态：非空 = 打开中，值为编辑框初始文本。
    var uuidEdit by remember { mutableStateOf<String?>(null) }
    var pathEdit by remember { mutableStateOf<String?>(null) }
    // 旧残留清理：非空 = 确认弹窗打开中，值为 UUID 根的直接子项。
    var cleanupEntries by remember { mutableStateOf<List<WebDavSync.UuidRootEntry>?>(null) }
    var cleanupBusy by remember { mutableStateOf(false) }

    /** 编辑后刷新两行显示（路径由偏好现算，与同步用同一构成）。 */
    fun refreshSyncDisplay() {
        syncFolderUuid = RimeSyncPrefs.syncFolderUuid(context)
        syncRemotePath = if (UserDictPrefs.isConfigured()) {
            WebDavSync.dirSyncRemoteUrl(context)
        } else {
            ""
        }
    }

    /** 全部显示态重读（通知开关／WebDAV 配置／同步文件夹／远程路径）。 */
    fun refreshAll() {
        noticeEnabled = RimeSyncPrefs.isNoticeEnabled(context)
        webdavConfigured = UserDictPrefs.isConfigured()
        refreshSyncDisplay()
    }

    LaunchedEffect(Unit) {
        refreshAll()
    }

    // U-M7：显示态只在首次组合读一次时，去用户词典页改完 WebDAV 配置、
    // 去皮肤库换完皮肤再返回，本页仍显示旧值；回页（ON_RESUME）即重读。
    // 首次打开即生成并持久化 UUID（之后重置会清掉它，见 RimeSyncPrefs）。
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshAll()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun toast(msg: String) {
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    SettingsPageScaffold(
        title = stringResource(R.string.rime_title),
        onBack = onBack,
    ) {
            GroupCard {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.rime_assistant_title),
                    subtitle = stringResource(R.string.rime_assistant_summary),
                    modifier = Modifier.rowAnchor(stringResource(R.string.rime_assistant_title)),
                    onClick = onAssistantClick,
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            GroupCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                ) {
                    val noticeTitle = stringResource(R.string.rime_notice)
                    val onNoticeChange: (Boolean) -> Unit = {
                        noticeEnabled = it
                        RimeSyncPrefs.setNoticeEnabled(context, it)
                    }
                    PrismRow(
                        horizontalPadding = 0.dp,
                        title = noticeTitle,
                        modifier = Modifier.rowAnchor(noticeTitle),
                        onClick = { onNoticeChange(!noticeEnabled) },
                        showChevron = false,
                        trailing = {
                            PrismSwitch(checked = noticeEnabled, onCheckedChange = onNoticeChange)
                        },
                    )
                    Text(
                        text = stringResource(R.string.rime_notice_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(20.dp))
            GroupCard {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.rime_sync_folder),
                    modifier = Modifier.rowAnchor(stringResource(R.string.rime_sync_folder)),
                    onClick = { uuidEdit = syncFolderUuid },
                    showChevron = false,
                    trailing = {
                        Text(
                            text = syncFolderUuid,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                Column(
                    modifier = Modifier
                        .clickable(enabled = webdavConfigured) {
                            pathEdit = syncRemotePath
                        }
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.rime_sync_folder_path),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = if (webdavConfigured) {
                            syncRemotePath
                        } else {
                            stringResource(R.string.rime_sync_folder_unconfigured)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = webdavConfigured && !cleanupBusy) {
                            scope.launch {
                                cleanupBusy = true
                                val result = WebDavSync.listUuidRootEntries(syncFolderUuid)
                                cleanupBusy = false
                                result.onSuccess { entries ->
                                    if (entries.isEmpty()) {
                                        toast(
                                            msgCleanupEmpty
                                        )
                                    } else {
                                        cleanupEntries = entries
                                    }
                                }.onFailure {
                                    // 取消不是失败（S-M1）：不报失败提示。
                                    if (DeepErrorMapper.isCancellation(it)) return@onFailure
                                    Timber.w(it, "Rime sync cleanup list failed")
                                    toast(
                                        DeepErrorMapper.userMessage(context, it),
                                    )
                                }
                            }
                        }
                        .padding(vertical = 12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.rime_sync_cleanup_orphans),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            // 外部引擎（原合并页分流）：门控＋端点＋编解码演示。
            MergedExternalSection()
    }

    // 同步文件夹编辑：单段名，非法不保存、弹窗不关闭。
    uuidEdit?.let { initial ->
        var text by remember { mutableStateOf(initial) }
        SettingsDialog(
            onDismissRequest = { uuidEdit = null },
            title = stringResource(R.string.rime_sync_folder_edit_title),
            body = {
                OutlinedTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { uuidEdit = null },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.schema_manage_save),
                    onClick = {
                        if (RimeSyncPrefs.setSyncFolderUuid(context, text)) {
                            refreshSyncDisplay()
                            uuidEdit = null
                        } else {
                            toast(msgFolderInvalid)
                        }
                    },
                ),
            ),
        )
    }

    // 完整远程路径编辑：拆回同步路径与文件夹名（服务器地址不动）。
    pathEdit?.let { initial ->
        var text by remember { mutableStateOf(initial) }
        SettingsDialog(
            onDismissRequest = { pathEdit = null },
            title = stringResource(R.string.rime_sync_folder_path_edit_title),
            body = {
                OutlinedTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.cancel),
                    onClick = { pathEdit = null },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.schema_manage_save),
                    onClick = {
                        when (applyEditedRemotePath(context, text)) {
                            PathEditOutcome.OK -> {
                                refreshSyncDisplay()
                                pathEdit = null
                            }
                            PathEditOutcome.INVALID -> {
                                toast(msgPathInvalid)
                            }
                            PathEditOutcome.SERVER_CHANGED -> {
                                toast(msgPathServerChanged)
                            }
                        }
                    },
                ),
            ),
        )
    }

    // 旧残留清理确认：只删文件，文件夹只计跳过、不自动删。
    cleanupEntries?.let { entries ->
        val fileCount = entries.count { !it.isDirectory }
        val dirCount = entries.count { it.isDirectory }
        SettingsConfirmDialog(
            onDismissRequest = { cleanupEntries = null },
            title = stringResource(R.string.rime_sync_cleanup_orphans),
            text = stringResource(
                R.string.rime_sync_cleanup_confirm,
                fileCount,
                dirCount,
            ),
            confirmText = stringResource(R.string.schema_manage_save),
            onConfirm = {
                    val doomed = entries.filter { !it.isDirectory }
                    cleanupEntries = null
                    scope.launch {
                        cleanupBusy = true
                        var deleted = 0
                        var failed = 0
                        for (entry in doomed) {
                            if (WebDavSync.deleteRemoteFile(
                                    WebDavSync.uuidFileUrl(syncFolderUuid, entry.name)
                                )
                            ) {
                                deleted++
                            } else {
                                failed++
                            }
                        }
                        cleanupBusy = false
                        var msg = String.format(fmtCleanupDone, deleted, dirCount)
                        if (failed > 0) {
                            msg += String.format(fmtCleanupFailedCount, failed)
                        }
                        toast(msg)
                    }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
}

/** 完整远程路径编辑的解析结果。 */
private enum class PathEditOutcome { OK, INVALID, SERVER_CHANGED }

/**
 * 把编辑后的完整远程路径拆回偏好：
 * - 末尾必须为当前目录名（URL 编码后），否则 INVALID；
 * - 倒数第二段为文件夹名，须单段合法，否则 INVALID；
 * - 剩余前缀必须为当前服务器（或其下路径），否则 SERVER_CHANGED
 *   （服务器地址改动请到用户词典页，那里连同账号密码一起改）。
 * 成功时写回 syncPath 与文件夹名。
 */
private fun applyEditedRemotePath(context: Context, input: String): PathEditOutcome {
    val text = input.trim().trimEnd('/')
    val dir = SchemeDirs.currentDirName(context)
    val encodedDir = URLEncoder.encode(dir, Charsets.UTF_8.name()).replace("+", "%20")
    if (!text.endsWith("/$encodedDir")) return PathEditOutcome.INVALID
    val head = text.removeSuffix("/$encodedDir")
    val slash = head.lastIndexOf('/')
    if (slash < 0) return PathEditOutcome.INVALID
    val root = head.substring(0, slash)
    val uuid = head.substring(slash + 1)
    if (!RimeSyncPrefs.isValidSyncFolderName(uuid)) return PathEditOutcome.INVALID
    val server = UserDictPrefs.normalizedServer()
    if (root != server && !root.startsWith("$server/")) {
        return PathEditOutcome.SERVER_CHANGED
    }
    val syncPath = if (root == server) "" else root.removePrefix("$server/")
    UserDictPrefs.syncPath = syncPath
    RimeSyncPrefs.setSyncFolderUuid(context, uuid)
    return PathEditOutcome.OK
}
