// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.jobeen.hime.R
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.ui.screen.ScreenComponent
import com.jobeen.hime.ui.screen.SettingsMetrics
import com.jobeen.hime.ui.screen.SettingsDialog
import com.jobeen.hime.ui.screen.SettingsDialogAction
import com.jobeen.hime.ui.screen.SettingsPageLazyScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class RimeFileEntry(
    val file: File,
    val isDirectory: Boolean,
    val name: String,
    val size: Long,
    val lastModified: Long,
)

/**
 * Rime 文件浏览（C11，参考实现同名文件的 Hime 移植）：
 * 目录导航（根目录/上级/刷新）、文件列表（名/大小/时间）、删文件/删目录（确认框）、
 * 分享单文件、整目录 zip 导出。
 *
 * 偏离（须写进 PR 描述）：
 * - 编辑器替换：Hime 无 sora（rosemoe）依赖，不引入 `io.github.rosemoe.sora`。
 *   `.yaml`/`.txt` 点开为只读文本浏览（纵向滚动，超大文件截断提示）；编辑功能本支不做。
 * - 整包导出不复用 Hime 现有导出能力（Hime 无等价 `RimeExportManager`）：只做单文件
 *   分享 + 整目录 zip 导出（`java.util.zip` 自写，不引入新依赖），导出包先落缓存再分享。
 * - 根目录为 [DataManager.userDataDir]（Rime 用户数据目录），不是 `filesDir/hime-userdict`。
 */
@Composable
fun RimeFileBrowserContent(onBack: () -> Unit) {
    val context = LocalContext.current
    val rootDir = remember { DataManager.userDataDir }
    var currentDir by remember { mutableStateOf(rootDir) }
    var entries by remember { mutableStateOf(listOf<RimeFileEntry>()) }
    var viewingFile by remember { mutableStateOf<File?>(null) }
    var showDeleteDialog by remember { mutableStateOf<File?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    var exportInProgress by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 组合期预取的文案（lint 禁 LocalContext 读资源；协程里只用此 val）。
    // 导出包名固定为 EXPORT_ARCHIVE_NAME，组合期即可取好带文件名的文案。
    val msgExported = stringResource(R.string.dict_manage_exported, EXPORT_ARCHIVE_NAME)

    fun refresh() {
        val dir = currentDir
        scope.launch {
            entries = withContext(Dispatchers.IO) {
                dir.listFiles()
                    ?.map { RimeFileEntry(it, it.isDirectory, it.name, it.length(), it.lastModified()) }
                    ?.sortedWith(compareByDescending<RimeFileEntry> { it.isDirectory }.thenBy { it.name })
                    ?: emptyList()
            }
        }
    }

    fun deleteFile(file: File, msgDeleted: String) {
        scope.launch(Dispatchers.IO) {
            if (file.isDirectory) file.deleteRecursively() else file.delete()
            withContext(Dispatchers.Main) {
                showDeleteDialog = null
                Toast.makeText(context, msgDeleted, Toast.LENGTH_SHORT).show()
                refresh()
            }
        }
    }

    fun shareFile(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, file.name))
        }.onFailure {
            Toast.makeText(context, R.string.dict_manage_share_failed, Toast.LENGTH_SHORT).show()
        }
    }

    fun exportArchive() {
        exportInProgress = true
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val outDir = File(context.cacheDir, "shared").apply { mkdirs() }
                val outFile = File(outDir, EXPORT_ARCHIVE_NAME)
                ZipOutputStream(FileOutputStream(outFile)).use { zip ->
                    rootDir.walkTopDown().filter { it.isFile }.forEach { file ->
                        val rel = file.relativeTo(rootDir).path
                        zip.putNextEntry(ZipEntry(rel))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                outFile
            }
            withContext(Dispatchers.Main) {
                exportInProgress = false
                showExportDialog = false
                result.onSuccess { file ->
                    Toast.makeText(context, msgExported, Toast.LENGTH_SHORT).show()
                    shareFile(file)
                }.onFailure {
                    Toast.makeText(context, R.string.dict_manage_export_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(currentDir) { refresh() }

    val viewing = viewingFile
    if (viewing != null) {
        RimeTextViewer(file = viewing, onBack = { viewingFile = null })
        return
    }

    SettingsPageLazyScaffold(
        title = stringResource(R.string.dict_manage_files_title),
        onBack = {
            if (currentDir != rootDir) currentDir = currentDir.parentFile ?: rootDir else onBack()
        },
        actions = {
            IconButton(onClick = { currentDir = rootDir }) {
                Icon(Icons.Default.Home, contentDescription = stringResource(R.string.dict_manage_root_dir))
            }
            IconButton(onClick = { refresh() }) {
                Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.dict_manage_refresh))
            }
            IconButton(onClick = { showExportDialog = true }) {
                Icon(Icons.Default.IosShare, contentDescription = stringResource(R.string.dict_manage_export))
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            val rel = if (currentDir == rootDir) "" else
                currentDir.absolutePath.removePrefix(rootDir.absolutePath)
            if (rel.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = SettingsMetrics.Spacing.cardHorizontalPadding, vertical = SettingsMetrics.Spacing.cardVerticalPadding), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { currentDir = currentDir.parentFile ?: rootDir }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.dict_manage_parent_dir))
                    }
                    Text(
                        text = rel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.dict_manage_empty_dir), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val listState = rememberLazyListState()
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(entries, key = { currentDir.absolutePath + "/" + it.name }) { entry ->
                        ListItem(
                            headlineContent = {
                                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                Text(
                                    text = (if (!entry.isDirectory && entry.size > 0) formatFileSize(entry.size) + " · " else "") +
                                        fileDateFormat.format(Date(entry.lastModified)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            leadingContent = {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                                    contentDescription = null,
                                )
                            },
                            trailingContent = {
                                if (!entry.isDirectory) {
                                    Row {
                                        IconButton(onClick = { shareFile(entry.file) }) {
                                            Icon(Icons.Default.IosShare, contentDescription = stringResource(R.string.dict_manage_share))
                                        }
                                        IconButton(onClick = { showDeleteDialog = entry.file }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.dict_manage_delete), tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (entry.isDirectory) {
                                    currentDir = entry.file
                                } else if (entry.name.endsWith(".bin") || entry.name.endsWith(".gram") ||
                                    entry.name.endsWith(".userdb") || entry.name.endsWith(".db")
                                ) {
                                    Toast.makeText(context, R.string.dict_manage_binary_not_openable, Toast.LENGTH_SHORT).show()
                                } else {
                                    viewingFile = entry.file
                                }
                            },
                        )
                        HorizontalDivider(modifier = Modifier.padding(start = SettingsMetrics.Spacing.rowIndent), color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    showDeleteDialog?.let { file ->
        val isDir = file.isDirectory
        // 组合期预取的文案（lint 禁 LocalContext 读资源；回调里只用此 val）。
        val msgDeleted = stringResource(R.string.dict_manage_file_deleted, file.name)
        // 单项删除：Popconfirm（Vibe §十.4），确认按钮写动词“删除”。
        ScreenComponent.PopconfirmDialog(
            title = stringResource(if (isDir) R.string.dict_manage_delete_dir else R.string.dict_manage_delete_file),
            text = stringResource(R.string.dict_manage_delete_confirm, file.name) +
                if (isDir) "\n" + stringResource(R.string.dict_manage_delete_dir_note) else "",
            confirmText = stringResource(R.string.dict_manage_delete),
            onConfirm = { deleteFile(file, msgDeleted) },
            onDismissRequest = { showDeleteDialog = null },
            dismissText = stringResource(android.R.string.cancel),
        )
    }

    if (showExportDialog) {
        SettingsDialog(
            onDismissRequest = { showExportDialog = false },
            title = stringResource(R.string.dict_manage_export_title),
            body = {
                Text(stringResource(R.string.dict_manage_export_desc))
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(android.R.string.cancel),
                    onClick = { showExportDialog = false },
                    enabled = !exportInProgress,
                ),
                SettingsDialogAction(
                    text = stringResource(if (exportInProgress) R.string.dict_manage_exporting else R.string.dict_manage_export_start),
                    onClick = { exportArchive() },
                    enabled = !exportInProgress,
                ),
            ),
        )
    }
}

/** 只读文本浏览（替代参考实现的 sora 编辑器）：超大文件截断，只读，不可编辑。 */
@Composable
internal fun RimeTextViewer(file: File, onBack: () -> Unit) {
    var text by remember(file) { mutableStateOf<String?>(null) }
    var truncated by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = file.readBytes()
                val limit = MAX_VIEW_BYTES
                truncated = bytes.size > limit
                val shown = if (truncated) bytes.copyOf(limit) else bytes
                var decoded = shown.toString(Charsets.UTF_8)
                if (decoded.startsWith('\uFEFF')) decoded = decoded.substring(1)
                decoded
            }.getOrNull()
        }
        text = loaded
    }
    SettingsPageLazyScaffold(
        title = file.name,
        onBack = onBack,
    ) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SettingsMetrics.Spacing.cardHorizontalPadding, vertical = SettingsMetrics.Spacing.cardVerticalPadding),
        ) {
            Text(
                text = formatFileSize(file.length()) + " · " + fileDateFormat.format(Date(file.lastModified())),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (truncated) {
                Text(
                    text = stringResource(R.string.dict_manage_view_truncated),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = SettingsMetrics.Spacing.gapSmall),
                )
            }
            Text(
                text = text ?: stringResource(R.string.dict_manage_view_loading),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = stringResource(R.string.dict_manage_view_readonly),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = SettingsMetrics.Spacing.rowGap),
            )
        }
    }
}

private const val MAX_VIEW_BYTES: Int = 200 * 1024
private const val EXPORT_ARCHIVE_NAME = "rime-config.zip"

private val fileDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "%.1f MB".format(bytes.toDouble() / (1024 * 1024))
    }
}
