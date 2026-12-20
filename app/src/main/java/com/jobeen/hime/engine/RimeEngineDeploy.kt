package com.jobeen.hime.engine
import android.content.Context
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.edit
import com.jobeen.hime.ImeApplication
import com.jobeen.hime.R
import com.jobeen.hime.base.learning.CommitLearningLog
import com.jobeen.hime.base.learning.SmartLearningSettings
import com.jobeen.hime.base.ngram.T9SelfTrainModel
import com.jobeen.hime.base.ngram.UpdateImportGate
import com.jobeen.hime.base.speech.VoiceUndoLedger
import com.jobeen.hime.base.util.EmailSuffixes
import com.jobeen.hime.base.util.InputConnectionUtil
import com.jobeen.hime.base.util.PinYinUtil
import com.jobeen.hime.base.util.TextUtil
import com.jobeen.hime.engine.behavior.IBehavior
import com.jobeen.hime.input.InputFieldKey
import com.jobeen.hime.input.InputDropLog
import com.jobeen.hime.input.calculator.CalculatorExpression
import com.jobeen.hime.input.isInputFieldChanged
import com.jobeen.hime.engine.rime.behavior.Segmentation
import com.jobeen.hime.data.database.AppDatabase
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.data.manager.RareCharPolicy
import com.jobeen.hime.data.manager.CandidatePreferCache
import com.jobeen.hime.data.manager.CandidateSortingManager
import com.jobeen.hime.data.manager.applySavedCandidateOrder
import com.jobeen.hime.data.manager.candidateSortingKey
import com.jobeen.hime.data.manager.DeletedWordsStore
import com.jobeen.hime.data.manager.DeployAwaitResult
import com.jobeen.hime.data.manager.DeployKeyGate
import com.jobeen.hime.data.manager.EngineDeployState
import com.jobeen.hime.data.manager.RimeSyncPrefs
import com.jobeen.hime.data.manager.isDeployWindow
import com.jobeen.hime.data.manager.SchemaManager
import com.jobeen.hime.data.manager.SchemeDirs
import com.jobeen.hime.data.merge.ContactCandidates
import com.jobeen.hime.data.merge.ContactSuggestions
import com.jobeen.hime.data.merge.MergeFeatureGate
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.merge.PoetryPrefs
import com.jobeen.hime.data.merge.PoetryStore
import com.jobeen.hime.engine.event.KeyEvent
import com.jobeen.hime.engine.event.KeyModifiers
import com.jobeen.hime.engine.rime.host.BehaviorHost
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import com.jobeen.hime.engine.data.PairCommitQueue
import com.jobeen.hime.engine.rime.behavior.InputKey
import com.jobeen.hime.engine.rime.behavior.InputString
import com.jobeen.hime.engine.rime.behavior.Reset
import com.jobeen.hime.engine.rime.behavior.SelectPinYin
import com.jobeen.hime.engine.rime.behavior.Selection
import com.jobeen.hime.engine.rime.core.IRimeJob
import com.jobeen.hime.engine.rime.core.RimeApi
import com.jobeen.hime.engine.rime.daemon.RimeDaemon
import com.jobeen.hime.engine.rime.daemon.RimeSession
import com.jobeen.hime.engine.manager.CandidateRerankManager
import com.jobeen.hime.engine.manager.NeuralRerankResult
import com.jobeen.hime.engine.manager.PredictionManager
import com.jobeen.hime.input.neural.NeuralRerankModelPack
import com.jobeen.hime.engine.rime.core.KeyMapping
import com.jobeen.hime.engine.rime.core.EngineMessageConverter
import com.jobeen.hime.engine.rime.core.KeycapFilterState
import com.jobeen.hime.engine.rime.core.Rime
import com.jobeen.hime.engine.rime.core.RimeConfig
import com.jobeen.hime.engine.rime.core.RimeMessage
import com.jobeen.hime.engine.rime.core.RimeStoppedException
import com.jobeen.hime.skin.layout.CompactGrouping
import com.jobeen.hime.data.App.modelDir
import com.jobeen.hime.engine.rime.data.CrossProcessUserDataLock
import com.jobeen.hime.engine.rime.data.DataManager.sharedDataDir
import com.jobeen.hime.engine.rime.data.DataManager.userDataDir
import com.jobeen.hime.base.util.TraditionalConverter
import com.jobeen.hime.engine.rime.util.OptionsApplier
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.input.ClearedTextLedger
import com.jobeen.hime.input.CommitRollbackLedger
import com.jobeen.hime.input.EnterDecision
import com.jobeen.hime.input.EnterField
import com.jobeen.hime.input.EnterFieldBoundary
import com.jobeen.hime.input.EnterOutcome
import com.jobeen.hime.input.EnterSession
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.input.TypedUndoLedger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.File
import java.lang.ref.WeakReference
import kotlin.lazy


// 自 RimeEngine.kt 拆出（god 文件拆分，行为不变）。

/**
 * 部署入口的统一守门谓词：reload() 与 deployAndAwait() 共用同一判定，
 * 两路不得再各自演化出不同的“忙”口径。
 * - 部署进行中（running）或有超时孤儿在跑（orphanRunning）时禁新部署：
 *   新部署只会串行排在旧部署之后，白白重编一次。
 * - 引擎作用域已死时禁新部署：作业根本不会执行，入口置位将无复位方。
 * 纯函数：单元测试直接覆盖真值表，引擎本体不依赖它做 Android/ native 调用。
 */
internal fun deployGateAllows(
    running: Boolean,
    orphanRunning: Boolean,
    scopeActive: Boolean,
): Boolean = scopeActive && !running && !orphanRunning

/**
 * 队列满时控制类补投的专属域：单并发。补投协程在多线程域上乱序起跑
 * 时，后起跑的 send 会先进入通道发送队列、超车先起跑的；单并发域
 * 按起跑顺序执行任务，挂起后按通道发送队列（FIFO）顺序恢复，合起来
 * 严格 FIFO。正常深度是个位数、512/256 只是异常兜底，满队列本身
 * 即异常态——本域只修该边界的顺序，不改正常路径。生产与测试共用本工厂。
 */
internal fun createResendDispatcher(): CoroutineDispatcher =
    Dispatchers.Default.limitedParallelism(1)

/** 部署作业等待 native 成功/失败通知的上限：通知在 join 返回前已入队，分发只是毫秒级异步；超时按未知处理（走既有成功路径，不把通知丢失误报为失败）。 */
internal const val DEPLOY_OUTCOME_TIMEOUT_MS = 10_000L

/**
 * 部署失败单发补跑：失败标记 → 下次键盘出现时恰好消费一次补跑；
 * 补跑自身的失败不得续订（否则每次出现都重编），补跑结束后的新失败
 * 仍可再次标记。两字段同锁：先标记后消费的竞态下消费清标记、
 * 补跑期内标记被抑制，两种顺序都只补跑一次。
 */
internal class PendingRedeploy {
    private val lock = Any()
    private var pending = false
    private var retryInProgress = false

    fun markFailed() = synchronized(lock) {
        if (!retryInProgress) pending = true
    }

    fun consumeForRetry(): Boolean = synchronized(lock) {
        val had = pending
        pending = false
        if (had) retryInProgress = true
        had
    }

    fun finishRetry() = synchronized(lock) {
        retryInProgress = false
    }
}

/**
 * deployAndAwait 等待超时的结果判定：作用域已死说明部署作业已死
 * （消费循环已取消、排队作业永不执行），此时“仍在后台继续”不成立，
 * 返回 FAILED 而不是 TIMEOUT_RUNNING——后者会让等待方记孤儿标志，
 * 而孤儿的唯一复位点在永不执行的作业体内，等于把孤儿钉成终态。
 */
internal fun deployWaitTimeoutResult(scopeActive: Boolean): DeployAwaitResult =
    if (scopeActive) DeployAwaitResult.TIMEOUT_RUNNING else DeployAwaitResult.FAILED

/**
 * 部署等待竞速（I-L1）：等部署 deferred、引擎作用域死亡信号、超时
 * 三者先到者。作用域已死（finalize 已调）时立即 FAILED，不等作业
 * 体 native 收尾——作业体跑在 rime-main 单线程上，取消恢复须排在
 * 阻塞 native 调用之后，作业体 finally 到不了等待方；超时返回 null
 * （调用方走既有超时分支）。返回 FAILED 时调用方须经
 * [claimDeployReleaseOnce] 只释放一次标志（作业体 finally 与
 * onDropped 共用同一认领）。
 */
internal suspend fun awaitDeployOutcome(
    deferred: Deferred<DeployAwaitResult>,
    scopeDeath: Deferred<Unit>,
    timeoutMs: Long,
): DeployAwaitResult? = withTimeoutOrNull(timeoutMs) {
    select {
        deferred.onAwait { it }
        scopeDeath.onAwait { DeployAwaitResult.FAILED }
    }
}

/**
 * initialize 作业的部署位抢占（S15）：部署进行中时直接丢弃本次
 * 作业、不置位、不堵队列；空闲时抢占、执行 work、finally 释放。
 * 抢占点在作业体内（原来 setRunning(true) 的位置），不要放在
 * initialize() 入口——入口抢占会把排队等待时间也算进忙窗口，
 * deployAndAwait 会无谓失败。丢弃安全：在途部署的 Finish 会交付
 * 同一终态，部署失败有 pendingRedeploy 补跑，两路调用方
 * （AppStartup、RimeMaintenanceService.ensureEngine）均为
 * fire-and-forget，丢弃对调用方不可见。
 */
internal suspend fun runInitializeDeployGuarded(work: suspend () -> Unit) {
    if (!EngineDeployState.tryAcquireRunning()) return
    try {
        work()
    } finally {
        EngineDeployState.releaseRunning()
    }
}

/**
 * 部署标志释放权的单次认领（I-L1）：同一 deployAndAwait 调用的
 * 三方释放点（作业体 finally、onDropped、等待方的作用域已死／
 * 超时／取消分支）共用一个认领，首次调用返回 true（调用方执行
 * 释放），之后恒 false。releaseRunning／releaseOrphanRunning 是
 * 普通置位，多放一次之间另一路抢到部署位会被误删，单次性不在
 * 释放函数内、而在此认领保证。
 */
internal fun claimDeployReleaseOnce(
    claimed: java.util.concurrent.atomic.AtomicBoolean,
): Boolean = claimed.compareAndSet(false, true)

/**
 * 超时孤儿部署的目标快照：作业启动时读到的指针目录名＋镜像原始串。
 * 镜像比原始串（不解析成列表）：回滚写镜像与快照读同一偏好键、同一
 * 拼接格式，串相等即启用表未变；串不等即回滚（或等价改动）发生。
 */
internal data class OrphanDeployTarget(val dir: String, val mirror: String)

/**
 * 孤儿对齐判定（案-O5，纯函数，单元测试覆盖）：
 * - 等待方未放弃（正常完成）时恒 false：调用方仍在等结果，指针
 *   变动不是回滚，且多编一次会改完成语义、浪费一次全量编译。
 * - 等待方已放弃但快照不变时 false：无回滚的超时（如 FAB 部署），
 *   native 表即当前目标，重编纯属浪费。
 * - 等待方已放弃且指针或镜像任一变了时 true：切换/导入回滚指针＋
 *   镜像、管理页回滚同目录 custom＋镜像，native 表编的是已回滚掉
 *   的内容，必须在孤儿收尾当场重编当前指针目录，不留到下次部署。
 * - 任一快照读不到（null）时 false：无法证明回滚发生，盲目重编会
 *   把无回滚的超时也拖进双倍编译；读失败的部署走旧行为（Finish
 *   照发、结果 COMPLETED），残余只在快照读点本身，不扩散。
 */
internal fun orphanDeployNeedsRealign(
    waitingGaveUp: Boolean,
    before: OrphanDeployTarget?,
    after: OrphanDeployTarget?,
): Boolean = waitingGaveUp && before != null && after != null && before != after

/**
 * 部署轮次的成功/失败跟踪（E-S1）：native 部署以 Start 开始、
 * Success/Failure 结束；initialize/Reload 在 join 后合成 Finish——
 * 合成的 Finish 必须查本轮的实际结果，不能无条件报成功。
 * - Start 打开一轮；Failure 记下本轮失败；Finish 消费一次判定。
 * - 失败毒化本轮的全部 Finish，直到下一轮 Start 为止（I-M1，
 *   2026-11-13 复查修正旧口径）：旧口径“失败只毒化其后的第一
 *   个 Finish”之前提不成立——跳部署的 Reload 合成的第二个
 *   Finish 不是“只是补发”，它跑的是完整收尾（含方案表刷新），
 *   此时磁盘产物可能是失败部署留下的半成品；若第二个 Finish
 *   按成功处理，引擎会被重新标为 initialized=true 并用半成品
 *   方案表工作。毒化期内任何 Finish 都按失败处理（不置
 *   initialized、不刷新方案表），pendingRedeploy 亦不被清除，
 *   下次键盘出现仍补跑。下一轮 Start 到达即开新轮次，旧失败失效。
 * - 无 Start 的 Failure 同样记在本轮（部署未及发 Start 即失败时，
 *   下一个 Finish 仍应按失败处理）；从未部署过时失败标志为 -1，
 *   与轮次 0 不相等，Finish 恒按成功处理。
 * 只在 reduce 串行点调用（handleEngineMessage 的 Depoly 分支），无需加锁。
 */
internal class DeployRunTracker {
    private var runId = 0L
    private var failedRunId = -1L

    fun onStart() {
        runId++
    }

    fun onFailure() {
        failedRunId = runId
    }

    /**
     * 消费一次 Finish 判定：本轮明确失败时返回 true；否则返回 false。
     * 同一失败轮次的第二次及以后的 Finish 同样返回 true（I-M1）——
     * 判定是轮次属性，不是“一次性票据”，不再设已消费标记。
     */
    fun consumeFinishFailed(): Boolean {
        return failedRunId == runId
    }
}

/**
 * 动作队列满时丢弃 RimeMessage 的 suppress 标志清理判定（E-L6，纯函数）：
 * Commit 置起的 suppressNextEmptyCandidates 由随后第一帧 Candidates
 * 消费；该帧若在队列满时被丢弃，标志须随丢弃同步清掉，否则滞留吞掉
 * 下一帧合法空候选。只有产出 EngineMessage.Candidates 的两类
 * （Candidate 首屏／Menu 菜单）是标志的消费对象，其余类型不触标志。
 */
internal fun shouldClearSuppressOnDrop(
    messageType: RimeMessage.MessageType,
    suppressSet: Boolean,
): Boolean = suppressSet &&
    (messageType == RimeMessage.MessageType.Candidate ||
        messageType == RimeMessage.MessageType.Menu)

/**
 * finalize 时排空 jobs 通道（E-S3）：关库后残留的作业永不会被消费循环
 * 取走，逐条调丢弃回调让等待方快速失败。单条回调抛错不得阻断其余
 * 条目（回调契约本是不抛错，此处是纵深防御）。tryReceive 只取已入队
 * 条目：消费循环并发取走的条目走它自己的取消路径，两边不重复。
 */
internal fun drainJobsOnFinalize(jobs: Channel<RimeEngine.QueuedJob>) {
    while (true) {
        val entry = jobs.tryReceive().getOrNull() ?: break
        runCatching { entry.onDropped?.invoke() }
    }
}

/**
 * WO52 1.5：native t9PinyinList 的空格切分（与对端“按空格切分”
 * 同口径）。空串／纯空白 → 空列表；连续空格不产生空条目。
 */
internal fun parseT9PinyinList(raw: String): List<String> =
    raw.split(' ').filter { it.isNotEmpty() }

/**
 * P1-1：actions / jobs 两条消费循环的共用守卫（对照 RimeDispatcher
 * 按块 catch Throwable）。单条失败只丢该条：Exception 与 Error
 * （OOM/StackOverflow）都走 [onFailure]，循环继续消费下一条，
 * 绝不能让一次失败杀死循环、堵死后续全部输入；只有
 * [CancellationException] 重抛——取消仍终止循环，[onCancelled]
 * 在重抛前跑（jobs 循环借此在循环死亡前调 onDropped 复位等待方）。
 * 日志与 onDropped 由调用方在回调里做，本函数只定失败语义。
 */
internal suspend fun <T> consumeGuarded(
    items: ReceiveChannel<T>,
    onItem: suspend (T) -> Unit,
    onFailure: (Throwable, T) -> Unit,
    onCancelled: (Throwable, T) -> Unit = { _, _ -> },
) {
    for (item in items) {
        try {
            onItem(item)
        } catch (e: CancellationException) {
            onCancelled(e, item)
            throw e
        } catch (t: Throwable) {
            onFailure(t, item)
        }
    }
}
