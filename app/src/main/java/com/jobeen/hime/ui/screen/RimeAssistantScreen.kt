/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.sp
import androidx.core.os.UserManagerCompat
import com.jobeen.hime.R
import com.jobeen.hime.base.util.FileUtil
import com.jobeen.hime.data.RimeAssistantFiles
import com.jobeen.hime.data.RimeAssistantInstall
import com.jobeen.hime.data.ai.assistant.AssistantConversationState
import com.jobeen.hime.data.ai.assistant.rime.RimeAssistantWorkspace
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.engine.rime.service.MaintenanceResult
import com.jobeen.hime.engine.rime.service.maintenanceDeployTimeout
import com.jobeen.hime.engine.rime.service.rimeMaintenanceClient
import com.jobeen.hime.input.panel.AssistantConversationPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Rime AI 助手页（S3）。
 *
 * 来源是 View 的 RimeAssistantActivity（MaterialToolbar＋
 * AssistantPanel）；Hime 侧改写为 Compose 屏＋导航入口（见
 * SchemaSettingsActivity 的 "rime_assistant" 分段），面板复用 S1 的
 * [AssistantConversationPanel]，不双份 UI。对话层只管问—读—提案；
 * 保存／撤销走 [saveRimeAssistant]／[undoRimeAssistant]：先暂存、
 * 再经 [RimeAssistantInstall] 安装并经维护链部署，部署成功才发
 * 撤销收据。
 */
@Composable
fun RimeAssistantScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<RimeAssistantPhase>(RimeAssistantPhase.Loading) }
    var reloadTick by remember { mutableStateOf(0) }
    // Lint（LocalContextGetResourceValueCall）：组合期一次解析文案，
    // 回调里只用已解析的值，不在组合外调 context.getString。
    val lockedText = stringResource(R.string.rime_assistant_locked)
    val targetTemplate = stringResource(R.string.rime_assistant_target)
    val errorTemplate = stringResource(R.string.rime_assistant_error)

    suspend fun load() {
        val previous = phase
        phase = RimeAssistantPhase.Loading
        if (previous is RimeAssistantPhase.Ready) {
            previous.holder.close()
            previous.workspace.invalidate()
        }
        try {
            check(UserManagerCompat.isUserUnlocked(context)) { lockedText }
            val target = withContext(Dispatchers.IO) { currentRimeAssistantTarget(context) }
            // Fail before opening network settings when the selected directory cannot be captured safely.
            val snapshot = withContext(Dispatchers.IO) { RimeAssistantFiles.capture(target) }
            val workspace = RimeAssistantWorkspace(
                context, target,
                currentTarget = { currentRimeAssistantTarget(context) },
                save = { snap, changes -> saveRimeAssistant(context, snap, changes) },
                undo = { record -> undoRimeAssistant(context, record) },
            )
            val holder = AssistantConversationState.create(context, scope, workspace)
            holder.setUndoAction(workspace::canUndo, workspace::undoLastSave)
            phase = RimeAssistantPhase.Ready(
                holder, workspace,
                String.format(targetTemplate, target.profile, target.path, snapshot.files.size),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            phase = RimeAssistantPhase.Error(String.format(errorTemplate, error.message.orEmpty()))
        }
    }

    LaunchedEffect(reloadTick) { load() }
    DisposableEffect(phase) {
        onDispose {
            val ready = phase as? RimeAssistantPhase.Ready ?: return@onDispose
            ready.holder.close()
            ready.workspace.invalidate()
        }
    }

    SettingsPageScaffold(
        title = stringResource(R.string.rime_assistant_title),
        onBack = onBack,
    ) {
        when (val current = phase) {
            is RimeAssistantPhase.Loading -> {
                Spacer(modifier = Modifier.height(16.dp))
                CircularProgressIndicator()
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.rime_assistant_loading),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is RimeAssistantPhase.Error -> {
                Spacer(modifier = Modifier.height(16.dp))
                SelectionContainer {
                    Text(
                        text = current.message,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Button(onClick = { reloadTick++ }) { Text(stringResource(R.string.rime_assistant_reload)) }
            }
            is RimeAssistantPhase.Ready -> {
                Text(
                    text = stringResource(R.string.rime_assistant_scope),
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                SelectionContainer {
                    Text(
                        text = current.targetText,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = { reloadTick++ }) { Text(stringResource(R.string.rime_assistant_reload)) }
                AssistantConversationPanel(
                    holder = current.holder,
                    onBack = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

private sealed interface RimeAssistantPhase {
    data object Loading : RimeAssistantPhase
    data class Error(val message: String) : RimeAssistantPhase
    data class Ready(
        val holder: AssistantConversationState,
        val workspace: RimeAssistantWorkspace,
        val targetText: String,
    ) : RimeAssistantPhase
}

/** 当前方案目录即助手目标：目录名＝profile，规范路径＝target.path。 */
internal fun currentRimeAssistantTarget(context: Context): RimeAssistantFiles.Target {
    val profile = SchemeDirs.currentDirName(context)
    val dir = DataManager.userDataDir
    return RimeAssistantFiles.Target(profile, dir.canonicalPath)
}

private suspend fun deployRimeAssistant(context: Context): Boolean {
    val client = context.rimeMaintenanceClient()
    return client.deploy(maintenanceDeployTimeout(context)) == MaintenanceResult.Success
}

/**
 * 保存：目标未变才暂存，安装＋部署成功才发撤销收据。
 * 与来源的引擎子配置分发对应：Hime 没有守护进程子配置分发，
 * 安装与部署直接走维护链（[RimeAssistantInstall]＋
 * [com.jobeen.hime.engine.rime.service.RimeMaintenanceClient]）。
 */
internal suspend fun saveRimeAssistant(
    context: Context,
    snapshot: RimeAssistantFiles.Snapshot,
    changes: Map<String, String>,
): RimeAssistantFiles.UndoRecord {
    check(currentRimeAssistantTarget(context) == snapshot.target) {
        context.getString(R.string.rime_assistant_stale)
    }
    return withContext(NonCancellable + Dispatchers.IO) {
        val stagingRoot = File(context.noBackupFilesDir, RimeAssistantFiles.DIRECTORY)
        val id = RimeAssistantFiles.stage(stagingRoot, snapshot, changes)
        val receipt = RimeAssistantFiles.expectSave(id)
        try {
            val job = File(stagingRoot, id.toString())
            val plan = RimeAssistantFiles.readPlan(job)
            val user = File(snapshot.target.path)
            RimeAssistantInstall.install(
                user = user,
                payload = RimeAssistantFiles.validatedPayload(job, user, plan),
                deploy = { deployRimeAssistant(context) },
                validateAfterRecovery = { RimeAssistantFiles.validatedPayload(job, user, plan) },
                onInstalled = RimeAssistantFiles.saveCompletion(id, snapshot, plan),
            )
            receipt.undoRecord()
        } finally {
            RimeAssistantFiles.forgetSave(id)
            FileUtil.delete(File(stagingRoot, id.toString()))
        }
    }
}

/** 撤销：按收据把被替换文件写回、删掉新建文件，再部署。 */
internal suspend fun undoRimeAssistant(context: Context, record: RimeAssistantFiles.UndoRecord) {
    check(currentRimeAssistantTarget(context) == record.target) {
        context.getString(R.string.rime_assistant_stale)
    }
    withContext(NonCancellable + Dispatchers.IO) {
        val user = File(record.target.path)
        val id = RimeAssistantFiles.handoffUndo(record)
        try {
            val payload = RimeAssistantFiles.stageUndo(
                File(context.noBackupFilesDir, "rime-assistant-undo/$id"), record, user,
            )
            RimeAssistantInstall.install(
                user = user,
                payload = payload,
                deploy = { deployRimeAssistant(context) },
                undoRecord = record,
                validateAfterRecovery = { RimeAssistantFiles.validateUndo(payload, record, user) },
                onInstalled = record::completed,
            )
        } finally {
            RimeAssistantFiles.forgetUndo(id)
            FileUtil.delete(File(context.noBackupFilesDir, "rime-assistant-undo/$id"))
        }
    }
}
