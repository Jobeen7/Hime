// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.data.scheme.DiffStatus
import com.jobeen.hime.data.scheme.HealthReport
import com.jobeen.hime.data.scheme.LocalStatus
import com.jobeen.hime.data.scheme.Placement
import com.jobeen.hime.data.scheme.RepairPlan
import com.jobeen.hime.data.scheme.SchemeDiffItem
import com.jobeen.hime.data.scheme.SchemeHistoryRecord
import com.jobeen.hime.data.scheme.Severity
import java.io.File

/** 挑取器：差异列表勾选 + A/B 放置。默认勾选由调用方按模式算好传入。 */
@Composable
fun SchemeToolDiffPickerDialog(
    diff: List<SchemeDiffItem>,
    initialSelection: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>, Placement) -> Unit,
) {
    var selection by remember { mutableStateOf(initialSelection) }
    var placement by remember { mutableStateOf(Placement.REPO_PATH) }
    val added = diff.count { it.status == DiffStatus.ADDED }
    val modified = diff.count { it.status == DiffStatus.MODIFIED }
    val unchanged = diff.count { it.status == DiffStatus.UNCHANGED }
    val localOnly = diff.count { it.status == DiffStatus.LOCAL_ONLY }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_pick_title)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    "新增 $added 个、有更新 $modified 个、未变化 $unchanged 个、仅本地 $localOnly 个",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(diff.filter { it.status != DiffStatus.LOCAL_ONLY }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selection = if (item.path in selection) {
                                        selection - item.path
                                    } else {
                                        selection + item.path
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = item.path in selection,
                                onCheckedChange = { checked ->
                                    selection = if (checked) selection + item.path else selection - item.path
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.path, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    when (item.status) {
                                        DiffStatus.ADDED -> "新增"
                                        DiffStatus.MODIFIED -> "有更新"
                                        DiffStatus.UNCHANGED -> "未变化"
                                        DiffStatus.LOCAL_ONLY -> "仅本地"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { placement = Placement.REPO_PATH },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = placement == Placement.REPO_PATH,
                        onClick = { placement = Placement.REPO_PATH },
                    )
                    Text(stringResource(R.string.scheme_tool_placement_repo))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { placement = Placement.FLAT },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = placement == Placement.FLAT,
                        onClick = { placement = Placement.FLAT },
                    )
                    Text(stringResource(R.string.scheme_tool_placement_flat))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selection.isNotEmpty(),
                onClick = { onConfirm(selection, placement) },
            ) { Text(stringResource(R.string.scheme_tool_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 体检报告：逐条严重程度 + 可勾选的修复项。 */
@Composable
fun SchemeToolHealthReportDialog(
    report: HealthReport,
    onDismiss: () -> Unit,
    onApply: (List<Int>) -> Unit,
) {
    val fixable = report.items.mapIndexedNotNull { index, item ->
        if (item.fix != null) index else null
    }
    var selected by remember { mutableStateOf(fixable.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_health_report)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    when (report.status) {
                        com.jobeen.hime.data.scheme.ReportStatus.HEALTHY ->
                            stringResource(R.string.scheme_tool_health_healthy)
                        com.jobeen.hime.data.scheme.ReportStatus.REPAIRABLE -> "可修复"
                        com.jobeen.hime.data.scheme.ReportStatus.BROKEN -> "有修不了的问题"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(report.items.withIndex().toList()) { (index, item) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (item.fix != null) {
                                Checkbox(
                                    checked = index in selected,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + index else selected - index
                                    },
                                )
                            } else {
                                Spacer(Modifier.width(48.dp))
                            }
                            Column {
                                Text(item.message, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    when (item.severity) {
                                        Severity.FATAL -> "致命"
                                        Severity.ERROR -> "错误"
                                        Severity.WARNING -> "警告"
                                        Severity.INFO -> "提示"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = { onApply(selected.sorted()) },
            ) { Text(stringResource(R.string.scheme_tool_repair_preview)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 修复预览：逐文件新建/覆盖预览，确认后应用。 */
@Composable
fun SchemeToolRepairPreviewDialog(
    plan: RepairPlan,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_repair_preview)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(plan.changes) { change ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(
                                (if (change.isCreate) "新建 " else "覆盖 ") + change.file,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                change.newText.lineSequence().take(6).joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "写入前会先整目录备份（新建以外）；修复后重启输入法生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.scheme_tool_repair_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 同步历史：最多 30 条，最新在前。 */
@Composable
fun SchemeToolHistoryDialog(
    records: List<SchemeHistoryRecord>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_history)) },
        text = {
            if (records.isEmpty()) {
                Text(stringResource(R.string.scheme_tool_history_empty))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(records) { record ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(
                                "${record.repo}（${record.mode}，写 ${record.written} 个）",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                "新增 ${record.added}、修改 ${record.modified}、删除 ${record.deleted}、${record.bytes} 字节" +
                                    if (record.failures.isNotEmpty()) "、失败 ${record.failures.size} 个" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 备份管理：列出、恢复、删除。 */
@Composable
fun SchemeToolBackupsDialog(
    backups: List<File>,
    onRestore: (File) -> Unit,
    onDelete: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_backups)) },
        text = {
            if (backups.isEmpty()) {
                Text(stringResource(R.string.scheme_tool_backups_empty))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                    items(backups) { backup ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(backup.name, style = MaterialTheme.typography.bodyMedium)
                            Row {
                                TextButton(onClick = { onRestore(backup) }) {
                                    Text(stringResource(R.string.scheme_tool_backup_restore))
                                }
                                TextButton(onClick = { onDelete(backup) }) {
                                    Text(stringResource(R.string.scheme_tool_backup_delete))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 本地状态检查结果。 */
@Composable
fun SchemeToolStatusDialog(
    status: LocalStatus,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.scheme_tool_local_status)) },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(status.summary(), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(status.modified.take(10)) { Text("改过：$it") }
                    items(status.missing.take(10)) { Text("缺失：$it") }
                    items(status.untracked.take(10)) { Text("清单外：$it") }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}

/** 通用确认框。 */
@Composable
fun SchemeToolConfirmDialog(
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("请确认") },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) }
        },
    )
}
