// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import com.jobeen.hime.ui.theme.prism.PrismRadio
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.data.scheme.DiffStatus
import com.jobeen.hime.data.scheme.Placement
import com.jobeen.hime.data.scheme.RepairPlan
import com.jobeen.hime.data.scheme.SchemeBackups
import com.jobeen.hime.data.scheme.SchemeCatalog
import com.jobeen.hime.data.scheme.SchemeCatalogEntry
import com.jobeen.hime.data.scheme.SchemeChecker
import com.jobeen.hime.data.scheme.SchemeDiff
import com.jobeen.hime.data.scheme.SchemeDiffItem
import com.jobeen.hime.data.scheme.SchemeDigest
import com.jobeen.hime.data.scheme.SchemeEntry
import com.jobeen.hime.data.scheme.SchemeHistoryRecord
import com.jobeen.hime.data.scheme.SchemeHistoryStore
import com.jobeen.hime.data.scheme.SchemeHostClient
import com.jobeen.hime.data.scheme.SchemeManifestStore
import com.jobeen.hime.data.scheme.SchemeRepair
import com.jobeen.hime.data.scheme.SchemeSelection
import com.jobeen.hime.data.scheme.SchemeSnapshot
import com.jobeen.hime.data.scheme.SchemeStatus
import com.jobeen.hime.data.scheme.SchemeSyncPlanner
import com.jobeen.hime.data.scheme.SchemeToolApplier
import com.jobeen.hime.data.scheme.SchemeToolFinish
import com.jobeen.hime.data.scheme.SchemeZipRoot
import com.jobeen.hime.data.scheme.StagedSyncFile
import com.jobeen.hime.data.scheme.SyncMode
import com.jobeen.hime.data.scheme.LocalStatus
import com.jobeen.hime.data.scheme.HealthReport
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.ui.screen.ScreenComponent.SettingsGroup
import com.jobeen.hime.ui.screen.ScreenComponent.SingleChoiceDialog
import com.jobeen.hime.ui.theme.prism.PrismRow
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * 方案工具页（§3.2-4）：独立页，不动现有设置页/编辑器页。
 *
 * E3 已挂接：SchemaSettingsActivity 分段 "scheme_tool"（目录行 +
 * rowClicks + 深链键，见 MainSettingsCatalog）；本页无脚手架，
 * 宿主以 SettingsPageScaffold 包裹（提供顶栏标题与返回）。
 *
 * 流程：Git/Release 双源拉取（v1 只做 GitHub 公开仓库）→ 先对比再挑文件
 * （增量默认只勾新增/修改，全新默认全勾）→ 暂存校验后原子提交 →
 * 写清单+历史+词库自检+预选 schema；另有检测修复（4 动作）、备份/恢复、
 * 本地状态检查。同步完成不自动部署；同一时间只有一个同步任务，可取消。
 */
@Composable
fun SchemeToolScreen() {
    val context = LocalContext.current
    // 回调/协程里不能调 @Composable 的 stringResource：文案在组合时一次读出，
    // 回调只用读好的值（CloudVoicePluginsScreen 同款写法；直接调
    // context.getString 会触发 LocalContextGetResourceValueCall lint 错误）。
    // 带参的三条只取模板，调用处再 String.format（显式 Locale，不触发 DefaultLocale）。
    val strNotSynced = stringResource(R.string.scheme_tool_not_synced)
    val strFetching = stringResource(R.string.scheme_tool_fetching)
    val strUpToDate = stringResource(R.string.scheme_tool_up_to_date)
    val strDownloading = stringResource(R.string.scheme_tool_downloading)
    val strApplying = stringResource(R.string.scheme_tool_applying)
    val strDictMissing = stringResource(R.string.scheme_tool_dict_missing)
    val strPreselected = stringResource(R.string.scheme_tool_preselected)
    val strNoAutoDeploy = stringResource(R.string.scheme_tool_no_auto_deploy)
    val strCancelled = stringResource(R.string.scheme_tool_cancelled)
    val strRepairRestartNote = stringResource(R.string.scheme_tool_repair_restart_note)
    val strRestoreConfirm = stringResource(R.string.scheme_tool_restore_confirm)
    val strDeleteConfirm = stringResource(R.string.scheme_tool_delete_confirm)
    val scope = rememberCoroutineScope()
    val hostClient = remember {
        SchemeHostClient(
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build(),
        )
    }

    var catalog by remember { mutableStateOf<List<SchemeCatalogEntry>>(emptyList()) }
    var selectedEntry by remember { mutableStateOf<SchemeCatalogEntry?>(null) }
    var showCatalogPicker by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(SyncMode.INCREMENTAL) }
    var statusSummary by remember { mutableStateOf("") }
    var lastSyncText by remember { mutableStateOf("") }

    var busyText by remember { mutableStateOf<String?>(null) }
    var syncJob by remember { mutableStateOf<Job?>(null) }
    var remoteEntries by remember { mutableStateOf<List<SchemeEntry>>(emptyList()) }
    var localEntries by remember { mutableStateOf<List<SchemeEntry>?>(null) }
    var diffItems by remember { mutableStateOf<List<SchemeDiffItem>?>(null) }
    var lastDiff by remember { mutableStateOf<List<SchemeDiffItem>>(emptyList()) }
    var pendingMode by remember { mutableStateOf(SyncMode.INCREMENTAL) }
    var lastMapping by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var lastFailedRemote by remember { mutableStateOf<List<String>>(emptyList()) }

    var resultText by remember { mutableStateOf<String?>(null) }
    var healthDir by remember { mutableStateOf("") }
    var healthReport by remember { mutableStateOf<HealthReport?>(null) }
    var repairPlan by remember { mutableStateOf<RepairPlan?>(null) }
    var historyRecords by remember { mutableStateOf<List<SchemeHistoryRecord>?>(null) }
    var backupFiles by remember { mutableStateOf<List<File>?>(null) }
    var localStatus by remember { mutableStateOf<LocalStatus?>(null) }
    var confirmMessage by remember { mutableStateOf<String?>(null) }
    var confirmAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun currentPackageDir(): File =
        File(DataManager.schemeDirsRoot, SchemeDirs.currentDirName(context))

    fun targetDir(entry: SchemeCatalogEntry): File =
        File(DataManager.schemeDirsRoot, entry.packageDir())

    fun refreshStatusCard() {
        val dir = currentPackageDir()
        val manifest = SchemeManifestStore.read(dir)
        lastSyncText = if (manifest == null) {
            strNotSynced
        } else {
            val whenText = FileStamp.formatDisplay(manifest.updatedAt)
            "上次同步 $whenText（${manifest.source}）"
        }
        statusSummary = SchemeStatus.detect(dir, manifest).summary()
        if (healthDir.isEmpty()) healthDir = dir.path
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val text = runCatching {
                context.assets.open("scheme-catalog.json").bufferedReader().readText()
            }.getOrDefault("")
            val entries = SchemeCatalog.parse(text)
            catalog = entries
            if (selectedEntry == null) selectedEntry = entries.firstOrNull()
        }
        refreshStatusCard()
    }

    fun startSync(requestMode: SyncMode) {
        val entry = selectedEntry ?: return
        if (syncJob?.isActive == true) return
        lastFailedRemote = emptyList()
        pendingMode = requestMode
        syncJob = scope.launch {
            busyText = strFetching
            try {
                val remote = withContext(Dispatchers.IO) {
                    hostClient.fetchTree(entry.repo, entry.branch, entry.root)
                        .map { SchemeEntry(it.path, it.size, it.sha) }
                        .filter { entry.filter()(it.path) }
                }
                val target = targetDir(entry)
                val local = if (target.isDirectory) {
                    withContext(Dispatchers.IO) {
                        SchemeSnapshot.fromDirectory(
                            target,
                            SchemeDigest.ShaKind.GIT_BLOB_SHA1,
                            entry.filter(),
                        )
                    }
                } else {
                    null
                }
                remoteEntries = remote
                localEntries = local
                val plan = SchemeSyncPlanner.plan(remote, local)
                // R2：增量无差异时给“已是最新”提示，不静默返回。
                if (requestMode == SyncMode.INCREMENTAL &&
                    plan.writesFor(SyncMode.INCREMENTAL).isEmpty()
                ) {
                    resultText = strUpToDate
                } else {
                    val diff = SchemeDiff.compute(remote, local)
                    lastDiff = diff
                    diffItems = diff
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                resultText = "拉取失败：${e.message}"
            } finally {
                busyText = null
                syncJob = null
            }
        }
    }

    fun applyMapping(mapping: Map<String, String>) {
        val entry = selectedEntry ?: return
        if (mapping.isEmpty() || syncJob?.isActive == true) return
        lastMapping = mapping
        val target = targetDir(entry)
        syncJob = scope.launch {
            val stagingDir = File(
                context.cacheDir,
                "scheme-tool-staging-${System.currentTimeMillis()}",
            )
            stagingDir.mkdirs()
            try {
                val remoteByPath = remoteEntries.associateBy { it.path }
                val staged = mutableListOf<StagedSyncFile>()
                val failed = mutableListOf<String>()
                val total = mapping.size
                var index = 0
                for ((remotePath, targetRel) in mapping) {
                    index++
                    busyText = String.format(
                        Locale.getDefault(),
                        strDownloading,
                        index,
                        total,
                    )
                    val remote = remoteByPath[remotePath] ?: continue
                    val dest = File(stagingDir, targetRel)
                    dest.parentFile?.mkdirs()
                    try {
                        withContext(Dispatchers.IO) {
                            hostClient.downloadRawToFile(
                                entry.repo,
                                entry.branch,
                                remotePath,
                                dest,
                                isCancelled = { !isActive },
                            )
                        }
                        staged += StagedSyncFile(targetRel, dest, remote.size, remote.sha)
                    } catch (e: SchemeHostClient.CancelledException) {
                        throw CancellationException()
                    } catch (e: Exception) {
                        failed += "$remotePath: ${e.message}"
                    }
                }
                busyText = strApplying
                val disposition = if (pendingMode == SyncMode.OVERWRITE) {
                    SchemeToolApplier.Disposition.BACKUP
                } else {
                    SchemeToolApplier.Disposition.DIRECT
                }
                val result = withContext(Dispatchers.IO) {
                    SchemeToolApplier.commit(target, staged, disposition)
                }
                val allFailures = failed + result.failures
                val selectedDiff = lastDiff.filter { it.path in mapping.keys }
                // 清单记目标相对路径（FLAT 放置时与远端路径不同），供本地状态检查比对。
                val manifestFiles = result.written.mapNotNull { targetRel ->
                    val remotePath = mapping.entries.find { it.value == targetRel }?.key
                        ?: return@mapNotNull null
                    remoteEntries.find { it.path == remotePath }
                        ?.let { SchemeEntry(targetRel, it.size, it.sha) }
                }
                val finish = withContext(Dispatchers.IO) {
                    SchemeToolFinish.finish(
                        packageDir = target,
                        source = entry.gitSource(),
                        commit = null,
                        mode = pendingMode,
                        disposition = disposition.name,
                        written = result.written,
                        added = selectedDiff.count { it.status == DiffStatus.ADDED },
                        modified = selectedDiff.count { it.status == DiffStatus.MODIFIED },
                        deleted = 0,
                        bytes = result.bytesWritten,
                        failures = allFailures,
                        backupName = result.backupDir?.name,
                        files = manifestFiles,
                        catalogSchemaList = entry.schemaList,
                    )
                }
                lastFailedRemote = allFailures.map { it.substringBefore(':') }
                    .filter { it in mapping.keys }
                val lines = StringBuilder()
                lines.append("写 ${result.written.size} 个文件")
                if (result.backupDir != null) lines.append("，已备份 ${result.backupDir!!.name}")
                if (allFailures.isNotEmpty()) lines.append("，失败 ${allFailures.size} 个")
                if (finish.selfCheckIssues.isNotEmpty()) {
                    lines.append("\n")
                    lines.append(
                        finish.selfCheckIssues.joinToString("\n") {
                            String.format(Locale.getDefault(), strDictMissing, it.dictionary)
                        },
                    )
                }
                if (finish.preselected.isNotEmpty()) {
                    lines.append("\n")
                    lines.append(
                        String.format(
                            Locale.getDefault(),
                            strPreselected,
                            finish.preselected.joinToString("、"),
                        ),
                    )
                }
                lines.append("\n").append(strNoAutoDeploy)
                resultText = lines.toString()
                refreshStatusCard()
            } catch (e: CancellationException) {
                resultText = strCancelled
            } catch (e: Exception) {
                resultText = "同步失败：${e.message}"
            } finally {
                busyText = null
                syncJob = null
                runCatching { stagingDir.deleteRecursively() }
            }
        }
    }

    fun runHealthCheck() {
        val dir = File(healthDir.trim())
        if (!dir.isDirectory) {
            resultText = "目录不存在：${healthDir.trim()}"
            return
        }
        scope.launch {
            busyText = "正在体检…"
            try {
                val report = withContext(Dispatchers.IO) { SchemeChecker.check(dir) }
                healthReport = report
            } catch (e: Exception) {
                resultText = "体检失败：${e.message}"
            } finally {
                busyText = null
            }
        }
    }

    fun applyRepairPlan(plan: RepairPlan) {
        val dir = File(healthDir.trim())
        val root = SchemeZipRoot.findSchemeRoot(dir) ?: dir
        scope.launch {
            busyText = strApplying
            try {
                val result = withContext(Dispatchers.IO) { SchemeRepair.apply(root, plan) }
                val lines = StringBuilder()
                lines.append("写 ${result.written.size} 个文件")
                if (result.backupDir != null) lines.append("，已备份 ${result.backupDir!!.name}")
                if (result.failures.isNotEmpty()) lines.append("，失败 ${result.failures.size} 个")
                lines.append("\n").append(strRepairRestartNote)
                resultText = lines.toString()
            } catch (e: Exception) {
                resultText = "修复失败：${e.message}"
            } finally {
                busyText = null
                repairPlan = null
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
        ) {
            SettingsGroup(title = stringResource(R.string.scheme_tool_status_title)) {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = SchemeDirs.currentDirName(context),
                    subtitle = "$lastSyncText\n$statusSummary",
                    modifier = Modifier.rowAnchor(SchemeDirs.currentDirName(context)),
                    showChevron = false,
                    trailing = {},
                )
            }
            SettingsGroup(title = stringResource(R.string.scheme_tool_scheme_title)) {
                val entry = selectedEntry
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = entry?.name ?: "—",
                    subtitle = entry?.let { "${it.repo}@${it.branch}" },
                    modifier = Modifier.rowAnchor(entry?.name ?: "—"),
                    onClick = { showCatalogPicker = true },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_mode_incremental),
                    subtitle = stringResource(R.string.scheme_tool_mode_incremental_desc),
                    leading = {
                        PrismRadio(
                            selected = mode == SyncMode.INCREMENTAL,
                            onClick = { mode = SyncMode.INCREMENTAL },
                        )
                    },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_mode_fresh),
                    subtitle = stringResource(R.string.scheme_tool_mode_fresh_desc),
                    leading = {
                        PrismRadio(
                            selected = mode == SyncMode.OVERWRITE,
                            onClick = { mode = SyncMode.OVERWRITE },
                        )
                    },
                )
                val target = selectedEntry?.let { targetDir(it) }
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_target_dir),
                    subtitle = target?.path,
                    modifier = Modifier.rowAnchor(stringResource(R.string.scheme_tool_target_dir)),
                    showChevron = false,
                    trailing = {},
                )
                Button(
                    onClick = { startSync(mode) },
                    enabled = selectedEntry != null && busyText == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.scheme_tool_start))
                }
            }
            SettingsGroup(title = stringResource(R.string.scheme_tool_health_title)) {
                OutlinedTextField(
                    value = healthDir,
                    onValueChange = { healthDir = it },
                    label = { Text(stringResource(R.string.scheme_tool_health_dir)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { runHealthCheck() },
                    enabled = busyText == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.scheme_tool_health_run))
                }
            }
            SettingsGroup(title = stringResource(R.string.scheme_tool_tools_title)) {
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_check_update),
                    modifier = Modifier.rowAnchor(stringResource(R.string.scheme_tool_check_update)),
                    onClick = { startSync(SyncMode.INCREMENTAL) },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_local_status),
                    modifier = Modifier.rowAnchor(stringResource(R.string.scheme_tool_local_status)),
                    onClick = {
                        scope.launch {
                            val dir = currentPackageDir()
                            localStatus = withContext(Dispatchers.IO) {
                                SchemeStatus.detect(dir, SchemeManifestStore.read(dir))
                            }
                        }
                    },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_history),
                    modifier = Modifier.rowAnchor(stringResource(R.string.scheme_tool_history)),
                    onClick = {
                        scope.launch {
                            historyRecords = withContext(Dispatchers.IO) {
                                SchemeHistoryStore.read(currentPackageDir())
                            }
                        }
                    },
                )
                PrismRow(
                    horizontalPadding = 0.dp,
                    title = stringResource(R.string.scheme_tool_backups),
                    modifier = Modifier.rowAnchor(stringResource(R.string.scheme_tool_backups)),
                    onClick = {
                        scope.launch {
                            backupFiles = withContext(Dispatchers.IO) {
                                SchemeBackups.list(currentPackageDir())
                            }
                        }
                    },
                )
            }
        }

        if (busyText != null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Card(modifier = Modifier.fillMaxWidth().padding(32.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(busyText!!, style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { syncJob?.cancel() }) {
                            Text(stringResource(R.string.scheme_tool_cancel))
                        }
                    }
                }
            }
        }
    }

    if (showCatalogPicker) {
        SingleChoiceDialog(
            title = stringResource(R.string.scheme_tool_scheme_title),
            options = catalog.map { it.name },
            selectedIndex = catalog.indexOf(selectedEntry),
            onSelect = { index ->
                selectedEntry = catalog.getOrNull(index)
                showCatalogPicker = false
            },
            onDismiss = { showCatalogPicker = false },
        )
    }

    val diff = diffItems
    if (diff != null) {
        SchemeToolDiffPickerDialog(
            diff = diff,
            initialSelection = SchemeSelection.defaultSelection(diff, pendingMode),
            onDismiss = { diffItems = null },
            onConfirm = { selection, placement ->
                diffItems = null
                val mapped = SchemeSelection.mapPaths(selection, placement)
                val (finalMap, _) = if (placement == Placement.FLAT) {
                    val entry = selectedEntry
                    val existing = entry?.let { targetDir(it) }
                        ?.listFiles()?.filter { it.isFile }?.map { it.name }?.toSet()
                        ?: emptySet()
                    SchemeSelection.resolveFlatConflicts(mapped, existing, rename = true)
                } else {
                    mapped to emptyList()
                }
                applyMapping(finalMap)
            },
        )
    }

    val report = healthReport
    if (report != null) {
        SchemeToolHealthReportDialog(
            report = report,
            onDismiss = { healthReport = null },
            onApply = { selected ->
                healthReport = null
                val fixes = selected.mapNotNull { report.items.getOrNull(it)?.fix }
                val dir = File(healthDir.trim())
                val root = SchemeZipRoot.findSchemeRoot(dir) ?: dir
                scope.launch {
                    val plan = withContext(Dispatchers.IO) { SchemeRepair.plan(root, fixes) }
                    if (plan.isEmpty) {
                        resultText = "无实际改动"
                    } else {
                        repairPlan = plan
                    }
                }
            },
        )
    }

    val plan = repairPlan
    if (plan != null) {
        SchemeToolRepairPreviewDialog(
            plan = plan,
            onDismiss = { repairPlan = null },
            onConfirm = { applyRepairPlan(plan) },
        )
    }

    val records = historyRecords
    if (records != null) {
        SchemeToolHistoryDialog(
            records = records,
            onDismiss = { historyRecords = null },
        )
    }

    val backups = backupFiles
    if (backups != null) {
        SchemeToolBackupsDialog(
            backups = backups,
            onRestore = { backup ->
                confirmMessage = strRestoreConfirm
                confirmAction = {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            SchemeBackups.restore(currentPackageDir(), backup)
                        }
                        resultText = if (ok) "已恢复 ${backup.name}" else "恢复失败"
                        backupFiles = withContext(Dispatchers.IO) {
                            SchemeBackups.list(currentPackageDir())
                        }
                    }
                }
            },
            onDelete = { backup ->
                confirmMessage = strDeleteConfirm
                confirmAction = {
                    scope.launch {
                        SchemeBackups.delete(backup)
                        backupFiles = withContext(Dispatchers.IO) {
                            SchemeBackups.list(currentPackageDir())
                        }
                    }
                }
            },
            onDismiss = { backupFiles = null },
        )
    }

    val status = localStatus
    if (status != null) {
        SchemeToolStatusDialog(status = status, onDismiss = { localStatus = null })
    }

    val confirm = confirmMessage
    val action = confirmAction
    if (confirm != null && action != null) {
        SchemeToolConfirmDialog(
            message = confirm,
            onDismiss = {
                confirmMessage = null
                confirmAction = null
            },
            onConfirm = {
                confirmMessage = null
                confirmAction = null
                action()
            },
        )
    }

    val result = resultText
    if (result != null) {
        AlertDialog(
            onDismissRequest = { resultText = null },
            title = { Text(stringResource(R.string.scheme_tool_result_title)) },
            text = { Text(result) },
            confirmButton = {
                if (lastFailedRemote.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            resultText = null
                            val retry = lastMapping.filterKeys { it in lastFailedRemote }
                            lastFailedRemote = emptyList()
                            applyMapping(retry)
                        },
                    ) { Text(stringResource(R.string.scheme_tool_retry_failed)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { resultText = null }) {
                    Text(stringResource(R.string.done))
                }
            },
        )
    }
}
