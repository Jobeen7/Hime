// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.ui.ClipboardActivity
import com.jobeen.hime.ui.UserDictActivity
import com.jobeen.hime.ui.screen.ScreenComponent.NavRow
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 文件页的外部皮肤对齐页面（分类归「文件与传输」/「数据管理」）：
 * - 网络存储：指向 Hime 真实存在的 WebDAV 同步入口（用户词库 / 剪贴板）。
 * - LevelDB：Hime 用 SQLite，不使用 LevelDB；列出真实数据库文件与大小。
 * - 文件清理：统计并清理应用缓存 / 日志等安全目录，真实可用。
 */

/** 外部皮肤式空态 / 说明态：圆形底图标＋标题＋灰色提示。 */
@Composable
private fun FilesNoticeState(
    icon: ImageVector,
    title: String,
    hint: String,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(prismColors.fill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = prismColors.secondaryLabel,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = title,
            style = prismType.subheadline,
            color = prismColors.label,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = hint,
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
    }
}

/** 网络存储：Hime 的 WebDAV 同步分散在各数据页，这里集中给出真实入口。 */
@Composable
fun NetStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    SettingsPageScaffold(
        title = stringResource(R.string.net_storage_title),
        onBack = onBack,
    ) {
        HcCard {
            NavRow(
                title = stringResource(R.string.net_storage_userdict),
                subtitle = stringResource(R.string.net_storage_userdict_sub),
                icon = Icons.Outlined.Cloud,
                iconTint = prismColors.secondaryLabel,
                iconSize = 24.dp,
                onClick = {
                    context.startActivity(
                        android.content.Intent(context, UserDictActivity::class.java)
                            .putExtra("section", "userdict"),
                    )
                },
            )
            PrismHairline()
            NavRow(
                title = stringResource(R.string.clipboard_sync_title),
                subtitle = stringResource(R.string.net_storage_clipboard_sub),
                icon = Icons.Outlined.Cloud,
                iconTint = prismColors.secondaryLabel,
                iconSize = 24.dp,
                onClick = {
                    context.startActivity(
                        android.content.Intent(context, ClipboardActivity::class.java)
                            .putExtra("section", "clipboard_sync"),
                    )
                },
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.net_storage_note),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

/** 数据库浏览（外部皮肤叫 LevelDB；Hime 实际是 SQLite，如实列出真实文件）。 */
@Composable
fun LevelDbScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var dbs by remember { mutableStateOf<List<Pair<String, Long>>>(emptyList()) }
    var dbLoaded by remember { mutableStateOf(false) }
    var dbRefresh by remember { mutableStateOf(0) }
    LaunchedEffect(dbRefresh) {
        dbLoaded = false
        dbs = withContext(Dispatchers.IO) {
            context.databaseList().sorted().map { name ->
                val base = context.getDatabasePath(name).path
                // 大小含 WAL/SHM 旁文件，不偏小。
                val size = listOf("", "-wal", "-shm", "-journal")
                    .sumOf { suffix -> File(base + suffix).length() }
                name to size
            }
        }
        dbLoaded = true
    }
    SettingsPageScaffold(
        title = stringResource(R.string.leveldb_title),
        onBack = onBack,
        actions = {
            Text(
                text = stringResource(R.string.dict_manage_refresh),
                style = prismType.callout,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { dbRefresh++ }.padding(8.dp),
            )
        },
    ) {
        Text(
            text = stringResource(R.string.leveldb_note),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        Spacer(Modifier.height(8.dp))
        if (!dbLoaded) {
            Text(
                text = stringResource(R.string.leveldb_loading),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        } else if (dbs.isEmpty()) {
            FilesNoticeState(
                icon = Icons.Outlined.Storage,
                title = stringResource(R.string.font_files_empty),
                hint = stringResource(R.string.leveldb_empty_hint),
            )
        } else {
            HcCard {
                dbs.forEachIndexed { index, (name, size) ->
                    if (index > 0) PrismHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = name,
                                style = prismType.callout,
                                color = prismColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = Formatter.formatFileSize(context, size),
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 文件清理项：只列可安全清理的应用自有目录。 */
private data class CleanTarget(
    val label: String,
    val dir: File,
    val size: Long,
)

private fun dirSize(dir: File): Long {
    if (!dir.exists()) return 0L
    if (dir.isFile) return dir.length()
    var total = 0L
    dir.listFiles()?.forEach { total += dirSize(it) }
    return total
}

private fun clearDirContents(dir: File) {
    if (!dir.isDirectory) return
    dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
}

/** 文件清理（外部皮肤式：目录勾选列表＋底部「已选 n 个，预计将释放 X」＋删除）。 */
@Composable
fun FileCleanupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val labelCache = stringResource(R.string.file_cleanup_label_cache)
    val labelCodeCache = stringResource(R.string.file_cleanup_label_code_cache)
    val labelLogs = stringResource(R.string.file_cleanup_label_logs)
    val labelExternal = stringResource(R.string.file_cleanup_label_external)
    val scope = rememberCoroutineScope()
    var targets by remember { mutableStateOf<List<CleanTarget>>(emptyList()) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loaded by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var cleaning by remember { mutableStateOf(false) }

    suspend fun rescan() {
        val list = withContext(Dispatchers.IO) {
            buildList {
                add(CleanTarget(labelCache, context.cacheDir, 0L))
                context.codeCacheDir?.let {
                    add(CleanTarget(labelCodeCache, it, 0L))
                }
                File(context.filesDir, "logs").takeIf { it.isDirectory }?.let {
                    add(CleanTarget(labelLogs, it, 0L))
                }
                context.externalCacheDir?.let {
                    add(CleanTarget(labelExternal, it, 0L))
                }
            }.map { it.copy(size = dirSize(it.dir)) }
        }
        targets = list
        // 勾选键用目录路径，标签改名不丢勾选。
        selected = selected.filter { key -> list.any { it.dir.absolutePath == key } }.toSet()
        loaded = true
    }

    LaunchedEffect(Unit) { rescan() }

    val selectedTargets = targets.filter { it.dir.absolutePath in selected }
    val totalBytes = selectedTargets.sumOf { it.size }

    SettingsPageScaffold(
        title = stringResource(R.string.file_cleanup_title),
        onBack = onBack,
    ) {
        if (loaded && targets.isEmpty()) {
            FilesNoticeState(
                icon = Icons.Outlined.Storage,
                title = stringResource(R.string.font_files_empty),
                hint = stringResource(R.string.file_cleanup_empty),
            )
        } else {
            HcCard {
                targets.forEachIndexed { index, target ->
                    if (index > 0) PrismHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable {
                                selected = if (target.dir.absolutePath in selected) {
                                    selected - target.dir.absolutePath
                                } else {
                                    selected + target.dir.absolutePath
                                }
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = target.dir.absolutePath in selected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + target.dir.absolutePath else selected - target.dir.absolutePath
                            },
                        )
                        Spacer(Modifier.width(6.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = target.label,
                                style = prismType.callout,
                                color = prismColors.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = target.dir.absolutePath,
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = Formatter.formatFileSize(context, target.size),
                            style = prismType.footnote,
                            color = prismColors.secondaryLabel,
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(
                    R.string.file_cleanup_selected,
                    selectedTargets.size,
                    Formatter.formatFileSize(context, totalBytes),
                ),
                style = prismType.footnote,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
                    .background(
                        if (selectedTargets.isEmpty()) prismColors.fill
                        else MaterialTheme.colorScheme.error,
                    )
                    .clickable(enabled = selectedTargets.isNotEmpty() && !cleaning) { confirm = true },
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        if (cleaning) R.string.file_cleanup_cleaning else R.string.common_delete,
                    ),
                    style = prismType.callout,
                    color = if (selectedTargets.isEmpty() || cleaning) prismColors.tertiaryLabel
                    else MaterialTheme.colorScheme.onError,
                )
            }
        }
    }

    if (confirm) {
        SettingsConfirmDialog(
            onDismissRequest = { confirm = false },
            title = stringResource(R.string.file_cleanup_title),
            text = stringResource(R.string.file_cleanup_confirm) +
                if (selectedTargets.any { it.dir == context.codeCacheDir }) {
                    "\n" + stringResource(R.string.file_cleanup_code_cache_warn)
                } else {
                    ""
                },
            confirmText = stringResource(R.string.common_delete),
            onConfirm = {
                confirm = false
                cleaning = true
                val toClear = selectedTargets.map { it.dir }
                scope.launch {
                    withContext(Dispatchers.IO) {
                        toClear.forEach { clearDirContents(it) }
                    }
                    selected = emptySet()
                    rescan()
                    cleaning = false
                }
            },
            dismissText = stringResource(R.string.cancel),
            confirmColor = MaterialTheme.colorScheme.error,
        )
    }
}
