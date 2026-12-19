package com.jobeen.hime.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileStamp
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismHairline
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismTextField
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType

/**
 * 中断还原横幅主文案是否提回滚（D-L1，WO36）：回滚入口禁用时
 * （快照不可用——损坏 journal 或快照丢失，回滚钮已禁用）主文案
 * 不再提回滚，只说重新导入备份文件；快照在位时主文案保留“或回滚
 * 到还原前的状态”。回滚钮的启用条件与此同值（snapshotAvailable，
 * 见下文按钮 enabled），文案与按钮永不同步错位。
 */
internal fun interruptedRestoreMessageMentionsRollback(
    info: com.jobeen.hime.data.backup.BackupManager.InterruptedRestoreInfo,
): Boolean = info.snapshotAvailable

/** 备份与还原页的 UI 状态与动作：文件读写与加解密在 BackupActivity 中完成 */
class BackupUiState {
    var busyText: String? by mutableStateOf(null)
    var showCreatePasswordDialog: Boolean by mutableStateOf(false)
    var showRestorePasswordDialog: Boolean by mutableStateOf(false)
    /** S24：最近一次成功备份的完成报告行（四项是否在内＋超限明细）；未备份时为 null。 */
    var backupReportLines: List<String>? by mutableStateOf(null)
    /** 启动对账检出的中断还原（D-S2）：非空时本页顶部显示提示横幅。 */
    var interruptedRestore: com.jobeen.hime.data.backup.BackupManager.InterruptedRestoreInfo? by mutableStateOf(null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(
    state: BackupUiState,
    onBack: () -> Unit,
    onCreateBackup: (password: String) -> Unit,
    onPickRestoreFile: () -> Unit,
    onRestoreWithPassword: (password: String) -> Unit,
    onRollbackInterruptedRestore: () -> Unit = {},
    onDismissInterruptedRestore: () -> Unit = {},
) {
    val locale = LocalConfiguration.current.locales[0]
    val context = LocalContext.current
    var gateOn by androidx.compose.runtime.remember {
        mutableStateOf(MergeWiring.gateSnapshot(context)[MergeFeatureGate.Feature.BACKUP] == true)
    }
    SettingsPageScaffold(
        title = stringResource(R.string.backup_restore),
        onBack = onBack,
    ) {
        // 中断还原提示（D-S2）：上次还原被进程杀死中断，journal 仍在。
        state.interruptedRestore?.let { info ->
            ScreenComponent.ErrorCard {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.backup_restore_interrupted_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = stringResource(
                            if (interruptedRestoreMessageMentionsRollback(info)) {
                                R.string.backup_restore_interrupted_message
                            } else {
                                R.string.backup_restore_interrupted_message_no_rollback
                            },
                            FileStamp.formatDisplay(info.startedAt, locale),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    if (!info.snapshotAvailable) {
                        Text(
                            text = stringResource(
                                if (info.journalCorrupt) {
                                    R.string.backup_restore_interrupted_journal_corrupt
                                } else {
                                    R.string.backup_restore_interrupted_no_snapshot
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PrismSmallButton(
                            text = stringResource(R.string.backup_restore_interrupted_reimport),
                            onClick = onPickRestoreFile,
                            enabled = state.busyText == null,
                        )
                        PrismSmallButton(
                            text = stringResource(R.string.backup_restore_interrupted_rollback),
                            onClick = onRollbackInterruptedRestore,
                            enabled = state.busyText == null && info.snapshotAvailable,
                        )
                        PrismSmallButton(
                            text = stringResource(R.string.backup_restore_interrupted_dismiss),
                            onClick = onDismissInterruptedRestore,
                            enabled = state.busyText == null,
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // 顶部门控卡（外部皮肤：图标＋标题＋开关＋说明）。
        HcCard {
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.merged_backup_title),
                        style = prismType.callout,
                        color = prismColors.label,
                    )
                    Text(
                        text = stringResource(R.string.merged_backup_sub),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                    )
                }
                com.jobeen.hime.ui.theme.prism.PrismSwitch(
                    checked = gateOn,
                    onCheckedChange = {
                        gateOn = it
                        MergeWiring.setFeature(context, MergeFeatureGate.Feature.BACKUP, it)
                    },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // 备份／从文件还原两行：右侧「▶ 运行」强调色药丸（外部皮肤样式）。
        HcCard {
            BackupRunRow(
                title = stringResource(R.string.backup_title),
                enabled = state.busyText == null,
                onClick = { state.showCreatePasswordDialog = true },
            )
            PrismHairline()
            BackupRunRow(
                title = stringResource(R.string.backup_restore_from_file),
                enabled = state.busyText == null,
                onClick = onPickRestoreFile,
            )
        }
        Spacer(Modifier.height(10.dp))

        if (state.busyText == null && state.backupReportLines == null) {
            // 外部皮肤空态：页面中部灰字「暂无备份数据」。
            Box(
                modifier = Modifier.fillMaxWidth().height(360.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.backup_empty),
                    style = prismType.callout,
                    color = prismColors.secondaryLabel,
                )
            }
        } else {
            state.backupReportLines?.let { lines ->
                HcCard {
                    Column(
                        modifier = Modifier.padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.backup_report_title),
                            style = prismType.body,
                            color = prismColors.label,
                        )
                        for (line in lines) {
                            Text(
                                text = line,
                                style = prismType.footnote,
                                color = prismColors.secondaryLabel,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            state.busyText?.let {
                Box(
                    modifier = Modifier.fillMaxWidth().height(160.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = it, style = prismType.callout, color = prismColors.label)
                }
            }
        }

        Text(
            text = stringResource(R.string.backup_intro),
            style = prismType.footnote,
            color = prismColors.secondaryLabel,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        Spacer(Modifier.height(20.dp))
    }

    if (state.showCreatePasswordDialog) {
        var pw by androidx.compose.runtime.remember { mutableStateOf("") }
        var pw2 by androidx.compose.runtime.remember { mutableStateOf("") }
        var error by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
        val tooShort = stringResource(R.string.backup_password_too_short)
        val mismatch = stringResource(R.string.backup_password_mismatch)
        SettingsDialog(
            onDismissRequest = { state.showCreatePasswordDialog = false },
            title = stringResource(R.string.backup_create),
            body = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrismTextField(
                        shape = MaterialTheme.shapes.medium,
                        value = pw,
                        onValueChange = { pw = it; error = null },
                        label = { Text(stringResource(R.string.backup_password)) },
                        supportingText = { Text(stringResource(R.string.backup_password_hint)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PrismTextField(
                        shape = MaterialTheme.shapes.medium,
                        value = pw2,
                        onValueChange = { pw2 = it; error = null },
                        label = { Text(stringResource(R.string.backup_password_confirm)) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.backup_cancel),
                    onClick = { state.showCreatePasswordDialog = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.backup_confirm_create),
                    onClick = {
                        when {
                            pw.length < 8 -> error = tooShort
                            pw != pw2 -> error = mismatch
                            else -> {
                                state.showCreatePasswordDialog = false
                                onCreateBackup(pw)
                            }
                        }
                    },
                ),
            ),
        )
    }

    if (state.showRestorePasswordDialog) {
        var pw by androidx.compose.runtime.remember { mutableStateOf("") }
        SettingsDialog(
            onDismissRequest = { state.showRestorePasswordDialog = false },
            title = stringResource(R.string.backup_restore_from_file),
            body = {
                PrismTextField(
                    shape = MaterialTheme.shapes.medium,
                    value = pw,
                    onValueChange = { pw = it },
                    label = { Text(stringResource(R.string.backup_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            actions = listOf(
                SettingsDialogAction(
                    text = stringResource(R.string.backup_cancel),
                    onClick = { state.showRestorePasswordDialog = false },
                ),
                SettingsDialogAction(
                    text = stringResource(R.string.backup_confirm_restore),
                    onClick = {
                        state.showRestorePasswordDialog = false
                        onRestoreWithPassword(pw)
                    },
                    enabled = pw.isNotEmpty(),
                ),
            ),
        )
    }
}

/** 备份页运行行：标题＋右侧「▶ 运行」强调色药丸。 */
@Composable
private fun BackupRunRow(
    title: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = prismType.callout,
            color = prismColors.label,
            modifier = Modifier.weight(1f),
        )
        HcPillAction(
            text = stringResource(R.string.backup_run),
            icon = Icons.Filled.PlayArrow,
            enabled = enabled,
            onClick = onClick,
        )
    }
}
