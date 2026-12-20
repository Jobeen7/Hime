// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.jobeen.hime.R
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.engine.rime.data.ExternalRimeDirStore
import com.jobeen.hime.ui.theme.prism.PrismTextButton
import com.jobeen.hime.ui.theme.prism.prismColors
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F21 外部目录页：用户自选外部 Rime 工作目录（含权限校验与事务切换保护）。
 * 选择经系统文件选择器（SAF `OpenDocumentTree`）授权目录 → 解析为本机路径
 * → 写入探针校验 → 事务切换（失败自动回滚）。切换只改偏好指针，
 * :ime 进程下次启动重读才见新值，故切换后须重新部署并重启输入法（见页内提示）。
 */
@Composable
fun ExternalRimeDirScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // 状态文案在组合期一次解析（stringResource），回调里只用已解析的值：
    // LocalContext 拿到的 context 不得直接查资源（lint LocalContextGetResourceValueCall）。
    val strNotDirectory = stringResource(R.string.external_rime_dir_not_directory)
    val strNotWritable = stringResource(R.string.external_rime_dir_not_writable)
    val strProbeFailed = stringResource(R.string.external_rime_dir_probe_failed)
    val strRestored = stringResource(R.string.external_rime_dir_restored)
    val strSwitched = stringResource(R.string.external_rime_dir_switched)
    val strBusy = stringResource(R.string.external_rime_dir_busy)
    val strFailed = stringResource(R.string.external_rime_dir_failed)
    val strUnresolvable = stringResource(R.string.external_rime_dir_unresolvable)
    val strSwitching = stringResource(R.string.external_rime_dir_switching)
    val strUnavailable = stringResource(R.string.external_rime_dir_unavailable)
    val scope = rememberCoroutineScope()
    var configuredPath by remember { mutableStateOf<String?>(null) }
    var effectivePath by remember { mutableStateOf("") }
    var permissionLost by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }

    fun refresh() {
        configuredPath = ExternalRimeDirStore.configuredRootPath(context)
        effectivePath = DataManager.schemeDirsRoot.canonicalPath
        // SAF 授权被用户在系统里撤销后，目录仍可能 File 可写（或已不可写）：
        // 授权丢失单独提示，请用户重新选择目录取回授权。
        permissionLost = ExternalRimeDirStore.configuredRootUri(context)?.let {
            !ExternalRimeDirStore.hasPersistedPermission(context, it)
        } ?: false
    }

    fun reasonText(reason: ExternalRimeDirStore.InvalidReason): String {
        return when (reason) {
            ExternalRimeDirStore.InvalidReason.NOT_DIRECTORY -> strNotDirectory
            ExternalRimeDirStore.InvalidReason.NOT_WRITABLE -> strNotWritable
            ExternalRimeDirStore.InvalidReason.PROBE_FAILED -> strProbeFailed
        }
    }

    fun reportResult(result: ExternalRimeDirStore.SwitchResult, restored: Boolean = false) {
        when (result) {
            ExternalRimeDirStore.SwitchResult.Success -> {
                status = if (restored) strRestored else strSwitched
                statusIsError = false
            }
            is ExternalRimeDirStore.SwitchResult.Invalid -> {
                status = reasonText(result.reason)
                statusIsError = true
            }
            ExternalRimeDirStore.SwitchResult.Busy -> {
                status = strBusy
                statusIsError = true
            }
            is ExternalRimeDirStore.SwitchResult.Failed -> {
                status = strFailed
                statusIsError = true
            }
        }
        refresh()
    }

    LaunchedEffect(Unit) { refresh() }

    val treeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null || busy) return@rememberLauncherForActivityResult
        val dir = ExternalRimeDirStore.resolveTreeUriToFile(uri.toString())
        if (dir == null) {
            status = strUnresolvable
            statusIsError = true
            return@rememberLauncherForActivityResult
        }
        // 持久授权尽力取：取不到时后续写入探针会按实测结果拒绝，不静默放行。
        ExternalRimeDirStore.takePersistablePermission(context, uri)
        busy = true
        status = strSwitching
        statusIsError = false
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ExternalRimeDirStore.switchTo(context, dir, uri.toString())
            }
            busy = false
            reportResult(result)
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.external_rime_dir_title),
        onBack = onBack,
    ) {
        val externalUnavailable = configuredPath != null &&
            runCatching { File(configuredPath!!).canonicalPath }.getOrNull() !=
            runCatching { File(effectivePath).canonicalPath }.getOrNull()
        // S27：回落显性提示——进页即 Toast 一次（每页一次），与下方
        // 警告卡外部案；引擎侧回落另有 DiagLog 记账（每进程一次）。
        var fallbackToastShown by remember { mutableStateOf(false) }
        LaunchedEffect(externalUnavailable) {
            if (externalUnavailable && !fallbackToastShown) {
                fallbackToastShown = true
                ToastUtil.showToast(context, strUnavailable)
            }
        }
        ScreenComponent.SettingsGroup(
            title = stringResource(R.string.external_rime_dir_current),
        ) {
            Text(
                text = if (configuredPath == null) {
                    stringResource(R.string.external_rime_dir_builtin) + "\n" + effectivePath
                } else {
                    // 已配置路径与生效路径都显示，回落时看得出配的是哪个。
                    stringResource(R.string.external_rime_dir_configured) + "\n" +
                        configuredPath + "\n" +
                        stringResource(R.string.external_rime_dir_effective) + "\n" +
                        effectivePath
                },
                style = MaterialTheme.typography.bodyMedium,
                color = prismColors.label,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        // 警告卡独立成一张卡：原来嵌在 GroupCard 里＝卡里套卡，双层边光叠在
        // 一起（与「设置组内再套卡片」同一个问题）。
        if (externalUnavailable || permissionLost) {
            ScreenComponent.WarningCard {
                if (externalUnavailable) {
                    Text(
                        text = stringResource(R.string.external_rime_dir_unavailable),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.label,
                    )
                }
                if (permissionLost) {
                    if (externalUnavailable) Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.external_rime_dir_permission_lost),
                        style = MaterialTheme.typography.bodyMedium,
                        color = prismColors.label,
                    )
                }
            }
        }
        ScreenComponent.SettingsGroup(
            // 组标题不再复用页标题（顶栏已写「外部目录」）。
            title = stringResource(R.string.external_rime_dir_switch_group),
        ) {
            ScreenComponent.ActionRow(
                title = stringResource(R.string.external_rime_dir_pick),
                trailing = {
                    PrismTextButton(
                        text = stringResource(R.string.external_rime_dir_choose),
                        onClick = { treeLauncher.launch(null) },
                        enabled = !busy,
                    )
                },
            )
            ScreenComponent.GroupDivider()
            ScreenComponent.ActionRow(
                title = stringResource(R.string.external_rime_dir_restore),
                trailing = {
                    PrismTextButton(
                        text = stringResource(R.string.external_rime_dir_restore_button),
                        onClick = { confirmRestore = true },
                        enabled = !busy && configuredPath != null,
                    )
                },
            )
        }
        // 说明与结果都进卡（原来裸在极光背景上）。裸卡无组头，
        // 自带组间上间距，不与上一组卡贴合。
        Spacer(Modifier.height(16.dp))
        ScreenComponent.GroupCard {
            Text(
                text = stringResource(R.string.external_rime_dir_note),
                style = MaterialTheme.typography.bodySmall,
                color = prismColors.secondaryLabel,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        status?.let { message ->
            Spacer(Modifier.height(16.dp))
            ScreenComponent.GroupCard {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else prismColors.label,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            }
        }
    }

    if (confirmRestore) {
        SettingsConfirmDialog(
            onDismissRequest = { confirmRestore = false },
            title = stringResource(R.string.external_rime_dir_restore),
            text = stringResource(R.string.external_rime_dir_restore_confirm),
            confirmText = stringResource(R.string.external_rime_dir_restore_button),
            onConfirm = {
                confirmRestore = false
                busy = true
                status = strSwitching
                statusIsError = false
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        ExternalRimeDirStore.restoreBuiltin(context)
                    }
                    busy = false
                    reportResult(result, restored = true)
                }
            },
            dismissText = stringResource(R.string.cancel),
        )
    }
}
