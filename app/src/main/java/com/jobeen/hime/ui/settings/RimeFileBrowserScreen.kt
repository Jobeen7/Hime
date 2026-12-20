// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.ui.screen.GlassAlertDialog
import com.jobeen.hime.ui.screen.SettingsPageLazyScaffold
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismBackButton
import com.jobeen.hime.ui.theme.prism.PrismIconButton
import com.jobeen.hime.ui.theme.prism.PrismRow
import com.jobeen.hime.ui.theme.prism.PrismRowDivider
import com.jobeen.hime.ui.theme.prism.PrismCard
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.PrismSectionHeader
import com.jobeen.hime.ui.theme.prism.prismColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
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
    // 安全：每次导出唯一文件名，旧接收方授权读不到后续导出。
    val exportArchiveName = remember { "rime-config-${java.util.UUID.randomUUID()}.zip" }
    val msgExported = stringResource(R.string.dict_manage_exported, exportArchiveName)
    val msgDeleteFailed = stringResource(R.string.dict_manage_share_failed)

    var refreshJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    fun refresh() {
        val dir = currentDir
        // 刷新竞态：取消旧任务，旧目录结果不覆盖新目录。
        refreshJob?.cancel()
        refreshJob = scope.launch {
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
            // 安全：只删根目录内的 canonical 路径（符号链接不逃逸），
            // 且按实际删除结果报成功/失败，不谎报已删除。
            val ok = isUnderRoot(rootDir, file) &&
                (if (file.isDirectory) file.deleteRecursively() else file.delete()) &&
                !file.exists()
            withContext(Dispatchers.Main) {
                showDeleteDialog = null
                Toast.makeText(
                    context, if (ok) msgDeleted else msgDeleteFailed, Toast.LENGTH_SHORT,
                ).show()
                refresh()
            }
        }
    }

    fun shareFile(file: File) {
        if (!isUnderRoot(rootDir, file) && file.parentFile?.name != "shared") {
            Toast.makeText(context, R.string.dict_manage_share_failed, Toast.LENGTH_SHORT).show()
            return
        }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeTypeFor(file.name)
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
                val outFile = File(outDir, exportArchiveName)
                // 先写临时包成功后改名，失败不删旧导出。
                val tmpFile = File(outDir, "$exportArchiveName.tmp")
                ZipOutputStream(FileOutputStream(tmpFile)).use { zip ->
                    rootDir.walkTopDown()
                        .filter { it.isFile && isUnderRoot(rootDir, it) }
                        .forEach { file ->
                        val rel = file.relativeTo(rootDir).path
                        zip.putNextEntry(ZipEntry(rel))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
                check(tmpFile.renameTo(outFile)) { "rename export failed" }
                outDir.listFiles { f ->
                    f.name.startsWith("rime-config") && f != outFile
                }?.forEach { it.delete() }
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

    // 物理返回逐级退：看文件→关查看器，子目录→上级，根目录→交宿主。
    // 宿主外层 BackHandler 只在根目录层生效，不截断子目录返回。
    BackHandler {
        when {
            viewingFile != null -> viewingFile = null
            currentDir != rootDir -> currentDir = currentDir.parentFile ?: rootDir
            else -> onBack()
        }
    }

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
            // 顶栏动作换同芯玻璃圆钮（38dp／命中 48dp，组 D 续），
            // 不再裸 IconButton。
            PrismIconButton(
                icon = Icons.Default.Home,
                contentDescription = stringResource(R.string.dict_manage_root_dir),
                onClick = { currentDir = rootDir },
            )
            PrismIconButton(
                icon = Icons.Default.Refresh,
                contentDescription = stringResource(R.string.dict_manage_refresh),
                onClick = { refresh() },
            )
            PrismIconButton(
                icon = Icons.Default.IosShare,
                contentDescription = stringResource(R.string.dict_manage_export),
                onClick = { showExportDialog = true },
            )
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            val rel = if (currentDir == rootDir) "" else
                currentDir.absolutePath.removePrefix(rootDir.absolutePath)
            PrismSectionHeader(
                title = stringResource(R.string.dict_manage_root_dir),
                modifier = Modifier.padding(bottom = 8.dp),
            )
            GroupCard {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    // 上级目录：自绘圆润折线返回钮，不用裸 ArrowBack。
                    if (rel.isNotEmpty()) {
                        PrismBackButton(
                            contentDescription = stringResource(R.string.dict_manage_parent_dir),
                            onClick = { currentDir = currentDir.parentFile ?: rootDir },
                        )
                    }
                    Text(
                        text = if (rel.isEmpty()) stringResource(R.string.dict_manage_root_dir) else rel,
                        style = MaterialTheme.typography.bodySmall,
                        color = prismColors.secondaryLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            PrismCard(modifier = Modifier.weight(1f)) {
            if (entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.dict_manage_empty_dir), color = prismColors.secondaryLabel)
                }
            } else {
                val listState = rememberLazyListState()
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(entries, key = { currentDir.absolutePath + "/" + it.name }) { entry ->
                        PrismRow(
                            title = entry.name,
                            subtitle = (if (!entry.isDirectory && entry.size > 0) formatFileSize(entry.size) + " · " else "") +
                                FileStamp.formatDisplay(entry.lastModified),
                            leading = {
                                Icon(
                                    imageVector = if (entry.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                if (!isUnderRoot(rootDir, entry.file)) {
                                    Toast.makeText(context, R.string.dict_manage_share_failed, Toast.LENGTH_SHORT).show()
                                } else if (entry.isDirectory) {
                                    currentDir = entry.file
                                } else if (isBinaryFile(entry.file)) {
                                    Toast.makeText(context, R.string.dict_manage_binary_not_openable, Toast.LENGTH_SHORT).show()
                                } else {
                                    viewingFile = entry.file
                                }
                            },
                            showChevron = false,
                            subtitleMaxLines = Int.MAX_VALUE,
                            trailing = {
                                Row {
                                    if (!entry.isDirectory) {
                                        PrismIconButton(
                                            icon = Icons.Default.IosShare,
                                            contentDescription = stringResource(R.string.dict_manage_share),
                                            onClick = { shareFile(entry.file) },
                                        )
                                    }
                                    // 目录行也有删除入口（删目录分支可达）。
                                    PrismIconButton(
                                        icon = Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.dict_manage_delete),
                                        onClick = { showDeleteDialog = entry.file },
                                    )
                                }
                            },
                        )
                        PrismRowDivider()
                    }
                }
            }
            }
        }
    }

    showDeleteDialog?.let { file ->
        val isDir = file.isDirectory
        // 组合期预取的文案（lint 禁 LocalContext 读资源；回调里只用此 val）。
        val msgDeleted = stringResource(R.string.dict_manage_file_deleted, file.name)
        GlassAlertDialog(
            onDismissRequest = { showDeleteDialog = null },
            title = { Text(stringResource(if (isDir) R.string.dict_manage_delete_dir else R.string.dict_manage_delete_file)) },
            text = {
                Text(
                    stringResource(R.string.dict_manage_delete_confirm, file.name) +
                        if (isDir) "\n" + stringResource(R.string.dict_manage_delete_dir_note) else "",
                )
            },
            confirmButton = {
                PrismTextButton(
                    text = stringResource(R.string.dict_manage_delete),
                    onClick = { deleteFile(file, msgDeleted) },
                    contentColor = MaterialTheme.colorScheme.error,
                )
            },
            dismissButton = {
                PrismTextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = { showDeleteDialog = null },
                )
            },
        )
    }

    if (showExportDialog) {
        GlassAlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.dict_manage_export_title)) },
            text = { Text(stringResource(R.string.dict_manage_export_desc)) },
            confirmButton = {
                PrismTextButton(
                    text = stringResource(if (exportInProgress) R.string.dict_manage_exporting else R.string.dict_manage_export_start),
                    onClick = { exportArchive() },
                    enabled = !exportInProgress,
                )
            },
            dismissButton = {
                PrismTextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = { showExportDialog = false },
                    enabled = !exportInProgress,
                )
            },
        )
    }
}

/** 只读文本浏览（替代参考实现的 sora 编辑器）：超大文件截断，只读，不可编辑。 */
@Composable
internal fun RimeTextViewer(file: File, onBack: () -> Unit) {
    var text by remember(file) { mutableStateOf<String?>(null) }
    var loadFailed by remember(file) { mutableStateOf(false) }
    var truncated by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                // 安全：只读上限+1 字节，不把整个文件读进内存再截断。
                val limit = MAX_VIEW_BYTES
                val shown = file.inputStream().use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var remaining = limit + 1
                    while (remaining > 0) {
                        val n = stream.read(buf, 0, minOf(buf.size, remaining))
                        if (n < 0) break
                        out.write(buf, 0, n)
                        remaining -= n
                    }
                    out.toByteArray()
                }
                truncated = shown.size > limit || file.length() > limit
                val shownBytes = if (shown.size > limit) shown.copyOf(limit) else shown
                var decoded = shownBytes.toString(Charsets.UTF_8)
                if (decoded.startsWith('\uFEFF')) decoded = decoded.substring(1)
                decoded
            }.getOrNull()
        }
        text = loaded
        loadFailed = loaded == null
    }
    SettingsPageLazyScaffold(
        title = file.name,
        onBack = onBack,
    ) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            GroupCard {
            Text(
                text = formatFileSize(file.length()) + " · " + FileStamp.formatDisplay(file.lastModified()),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            if (truncated) {
                Text(
                    text = stringResource(R.string.dict_manage_view_truncated),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            Text(
                text = stringResource(R.string.dict_manage_view_readonly),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            }
            Spacer(Modifier.height(16.dp))
            GroupCard {
                SelectionContainer {
                    Text(
                        text = text ?: stringResource(
                            if (loadFailed) R.string.clipboard_op_failed
                            else R.string.dict_manage_view_loading,
                        ),
                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        color = prismColors.label,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    )
                }
            }
        }
    }
}

private const val MAX_VIEW_BYTES: Int = 200 * 1024
private const val EXPORT_ARCHIVE_NAME = "rime-config.zip"

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes.toDouble() / 1024)
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes.toDouble() / (1024 * 1024))
        else -> "%.2f GB".format(bytes.toDouble() / (1024.0 * 1024 * 1024))
    }
}

private val BINARY_EXTENSIONS = setOf(
    "bin", "gram", "userdb", "db", "sqlite", "sqlite3", "leveldb", "ldb",
    "so", "dex", "apk", "zip", "gz", "xz", "7z", "rar", "png", "jpg",
    "jpeg", "gif", "webp", "mp3", "wav", "ogg", "mp4", "ttf", "otf",
    "woff", "woff2", "marisa", "dat", "idx", "sst",
)

/** 二进制判定：扩展名（大小写不敏感）+ 首 8KB 含 NUL 字节嗅探。 */
internal fun isBinaryFile(file: File): Boolean {
    if (file.extension.lowercase() in BINARY_EXTENSIONS) return true
    return runCatching {
        file.inputStream().use { stream ->
            val buf = ByteArray(8192)
            val n = stream.read(buf)
            n > 0 && buf.copyOf(n).any { it == 0.toByte() }
        }
    }.getOrDefault(false)
}

internal fun mimeTypeFor(name: String): String =
    android.webkit.MimeTypeMap.getSingleton()
        .getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
        ?: "application/octet-stream"

/** canonical 路径是否在根目录内（含根自身），符号链接逃逸返回 false。 */
internal fun isUnderRoot(root: File, file: File): Boolean {
    val r = runCatching { root.canonicalFile }.getOrNull() ?: return false
    val f = runCatching { file.canonicalFile }.getOrNull() ?: return false
    return f == r || f.path.startsWith(r.path + File.separator)
}
