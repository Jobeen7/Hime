/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.ui.screen

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.UserManagerCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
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
import com.jobeen.hime.ui.screen.ScreenComponent.GroupCard
import com.jobeen.hime.ui.theme.prism.PrismSmallButton
import com.jobeen.hime.ui.theme.prism.PrismWideButton
import com.jobeen.hime.ui.theme.prism.prismColors
import com.jobeen.hime.ui.theme.prism.prismType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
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
    // G3-N-P2-1：phase＋holder 不活在 remember 里——remember 在 Activity
    // 重建（旋转）时即丢，旧写法还经 DisposableEffect 关掉旧 holder。
    // phase 是非 Bundle 可存类型（holder／workspace 含 scope 与文件快照），
    // 不能用 rememberSaveable 存它；按 nowinandroid 路子进 ViewModel，
    // 配置变更存活，进程死亡才重 capture（此时 holder 本就无法保留）。
    val activity = context as? ComponentActivity
    val viewModel = remember(activity) {
        activity?.let { ViewModelProvider(it)[RimeAssistantViewModel::class.java] }
            ?: RimeAssistantViewModel()
    }
    val phase = viewModel.phase
    // Lint（LocalContextGetResourceValueCall）：组合期一次解析文案，
    // 回调里只用已解析的值，不在组合外调 context.getString。
    val lockedText = stringResource(R.string.rime_assistant_locked)
    val targetTemplate = stringResource(R.string.rime_assistant_target)
    val errorTemplate = stringResource(R.string.rime_assistant_error)

    LaunchedEffect(Unit) {
        viewModel.ensureLoaded { viewModel.load(context, lockedText, targetTemplate, errorTemplate) }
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
                    style = prismType.subheadline,
                    color = prismColors.secondaryLabel,
                )
            }
            is RimeAssistantPhase.Error -> {
                // 错误正文进玻璃卡（原来是裸文本压在极光上，与全应用卡片体系断裂）。
                GroupCard {
                    SelectionContainer {
                        Text(
                            text = current.message,
                            style = prismType.subheadline,
                            color = prismColors.label,
                            modifier = Modifier.padding(vertical = 12.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                PrismWideButton(
                    text = stringResource(R.string.rime_assistant_reload),
                    onClick = { viewModel.reload { viewModel.load(context, lockedText, targetTemplate, errorTemplate) } },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            is RimeAssistantPhase.Ready -> {
                // 作用范围（方案目录）一张卡：小标题＋可长按选中的目标正文＋行尾重载胶囊。
                GroupCard {
                    Text(
                        text = stringResource(R.string.rime_assistant_scope),
                        style = prismType.footnote,
                        color = prismColors.secondaryLabel,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    SelectionContainer {
                        Text(
                            text = current.targetText,
                            style = prismType.subheadline,
                            color = prismColors.label,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        PrismSmallButton(
                            text = stringResource(R.string.rime_assistant_reload),
                            onClick = {
                                viewModel.reload {
                                    viewModel.load(context, lockedText, targetTemplate, errorTemplate)
                                }
                            },
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                AssistantConversationPanel(
                    holder = current.holder,
                    onBack = onBack,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * Rime 助手页的状态持有者（G3-N-P2-1）。
 *
 * phase＋holder 活在 ViewModel 里，旋转（Activity 重建）不丢、不重 capture；
 * 只有进程死亡才重 capture。旧 holder 只在两处关：load() 换新 Ready 前，
 * 与 [onCleared]（页真正退出时）。
 * [scope] 仅供单测注入（Unconfined）；生产走 [viewModelScope]。
 */
internal class RimeAssistantViewModel(
    private val scope: CoroutineScope? = null,
) : ViewModel() {
    var phase by mutableStateOf<RimeAssistantPhase>(RimeAssistantPhase.Loading)
        private set

    private val workScope get() = scope ?: viewModelScope
    private var loadJob: Job? = null
    private var loadStarted = false

    /** 首次进入才 capture；旋转重组再次调用也不重 capture、不新建 holder。 */
    fun ensureLoaded(load: suspend () -> RimeAssistantPhase) {
        if (loadStarted) return
        loadStarted = true
        loadJob = workScope.launch { phase = load() }
    }

    /** 显式重载：取消进行中的加载，重新 capture 一次。 */
    fun reload(load: suspend () -> RimeAssistantPhase) {
        loadJob?.cancel()
        loadStarted = true
        loadJob = workScope.launch { phase = load() }
    }

    suspend fun load(
        context: Context,
        lockedText: String,
        targetTemplate: String,
        errorTemplate: String,
    ): RimeAssistantPhase {
        val previous = phase
        if (previous is RimeAssistantPhase.Ready) {
            previous.holder.close()
            previous.workspace.invalidate()
        }
        return try {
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
            val holder = AssistantConversationState.create(context, workScope, workspace)
            holder.setUndoAction(workspace::canUndo, workspace::undoLastSave)
            RimeAssistantPhase.Ready(
                holder, workspace,
                String.format(targetTemplate, target.profile, target.path, snapshot.files.size),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            RimeAssistantPhase.Error(String.format(errorTemplate, error.message.orEmpty()))
        }
    }

    /** 第七遍 G3-P3-3：切出助手分段时释放——取消加载、关 holder、失效
     * workspace、phase 回 Loading、loadStarted 复位；重进重新 capture，
     * 不再复用已失效的旧目标。 */
    fun release() {
        loadJob?.cancel()
        loadJob = null
        val ready = phase as? RimeAssistantPhase.Ready
        ready?.holder?.close()
        ready?.workspace?.invalidate()
        phase = RimeAssistantPhase.Loading
        loadStarted = false
    }

    override fun onCleared() {
        release()
    }
}

internal sealed interface RimeAssistantPhase {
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
