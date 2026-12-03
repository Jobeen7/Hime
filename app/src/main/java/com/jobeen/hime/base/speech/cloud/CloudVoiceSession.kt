package com.jobeen.hime.base.speech.cloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputConnection
import com.jobeen.hime.base.speech.VoiceRecorder
import com.jobeen.hime.base.speech.failover.AsrFailureAction
import com.jobeen.hime.base.speech.failover.AsrFailureClassifier
import com.jobeen.hime.base.speech.failover.AsrFailureKind
import com.jobeen.hime.base.speech.failover.AsrTimeoutCalculator
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.skin.diag.DiagLog
import java.util.concurrent.atomic.AtomicLong
import timber.log.Timber

/** 云端会话失败原因（只作原因码，不携带识别文本与密钥）。 */
enum class CloudSessionFailure {
    GENERIC,
    NETWORK,
    BUDGET,

    /** 响应超时：录音开始后预算内无终稿（由响应看门狗上报）。 */
    TIMEOUT,
}

/** 录音采集抽象：生产用 VoiceRecorder 适配，单测用内存假实现。 */
interface CloudRecorder {
    fun start()
    fun stop()
}

/** 插件脚本要求 16kHz：录音器固定 16kHz（见 SpeechIpc），与契约一致。 */
class VoiceRecorderAdapter(
    context: Context,
    onChunk: (ByteArray) -> Unit,
    onAmplitude: (Float) -> Unit,
    onInitFailed: () -> Unit,
    onCaptureFailed: () -> Unit,
    onFocusLost: () -> Unit,
) : CloudRecorder {
    private val recorder = VoiceRecorder(
        context = context,
        onChunk = { _, chunk -> onChunk(chunk) },
        onAmplitude = { _, amp -> onAmplitude(amp) },
        onInitFailed = { onInitFailed() },
        onCaptureFailed = { onCaptureFailed() },
        onFocusLost = { onFocusLost() },
    )

    override fun start() = recorder.start()
    override fun stop() = recorder.stop()
}

/**
 * 输入连接写入口：启动时捕获的连接对象是唯一合法写入目标。
 * 结算时当前连接已换（切了输入框）则丢弃写入，绝不把云端文本
 * 写进新的输入框。写入只在主线程发生。
 */
class ServiceTextSink(
    private val service: ImeInputMethodService,
    private val captured: InputConnection?,
) : CloudTextSink {
    private fun live(): InputConnection? {
        val current = service.activeInputConnection()
        if (current !== captured) {
            Timber.w("cloudVoice sink dropped connection changed")
            return null
        }
        return current
    }

    override fun setPreview(text: String) {
        live()?.setComposingText(text, 1)
    }

    override fun commit(text: String) {
        live()?.commitText(text, 1)
    }

    override fun clearPreview() {
        live()?.setComposingText("", 1)
    }
}

/**
 * 终稿提交拦截（E10b）：只拦 commit，预览与清预览原样透传。
 * 钩子返回 true 即已接管，不再调原 sink；返回 false／未设置／
 * 抛错时走原提交——钩子任何情况下都不吞终稿文本。
 */
private class FinalTextHookSink(
    private val delegate: CloudTextSink,
    private val onFinalText: ((String) -> Boolean)?,
) : CloudTextSink {
    override fun setPreview(text: String) = delegate.setPreview(text)

    override fun commit(text: String) {
        val handled = runCatching { onFinalText?.invoke(text) == true }
            .onFailure { Timber.w(it, "cloudVoice final hook failed") }
            .getOrDefault(false)
        if (!handled) delegate.commit(text)
    }

    override fun clearPreview() = delegate.clearPreview()
}

/**
 * 云端会话世代门：窗口持有单例，每次启动新会话递增。
 * 旧会话在新会话开始后到达的任何结果（文本提交、完成／失败通知、
 * 幅度）一律丢弃，不串入新会话；宽限本身的结算语义不受影响——
 * 无新会话时旧会话仍按 .7 宽限走完。杀旧宿主等清理动作不设门，
 * 旧宿主到期仍正常释放。无门（旧调用方）时恒真，行为不变。
 */
class CloudVoiceGeneration {
    private val current = AtomicLong(0)

    fun next(): Long = current.incrementAndGet()

    fun isCurrent(gen: Long): Boolean = current.get() == gen
}

/**
 * 云端语音会话：录音采集 → 插件宿主 → 文本收尾。
 *
 * 时序：宿主就绪后才开始采集（就绪前喂的音频宿主会丢弃）；
 * 插件自结束／失败／超时停用时先停采集、再结算、再通知视图；
 * 视图显式停止时视图自己负责界面收尾，会话只结算文本。
 * 停止后一切宿主与采集回调一律丢弃，不串入下一会话；
 * 世代门进一步保证：已被新会话取代的旧会话，其宽限内迟到
 * 结果与超时结算也不落屏（杀旧宿主的清理动作不受门影响）。
 */
class CloudVoiceSession(
    private val plugin: PluginStore.InstalledPlugin,
    private val settings: Map<String, String>,
    private val secrets: SecretStore,
    private val sink: CloudTextSink,
    private val listener: Listener,
    /**
     * 响应看门狗（S7/D3）：录音开始后预算内无终稿即触发超时失败。
     * 注入点在 markBudgetDisabled 之前（尾随 lambda 绑定口径，见下方注释）。
     * 不传时会话自建默认看门狗（主线程 Handler 计时）；单测注入
     * 带手动调度器的看门狗。计时器自身失败时静默无看门狗，会话
     * 继续走原失败路径。
     */
    private val processingTimeout: AsrProcessingTimeout? = null,
    private val markBudgetDisabled: () -> Unit,
    private val recorderFactory: (
        onChunk: (ByteArray) -> Unit,
        onAmplitude: (Float) -> Unit,
        onInitFailed: () -> Unit,
        onCaptureFailed: () -> Unit,
        onFocusLost: () -> Unit,
    ) -> CloudRecorder,
    private val networkAvailable: () -> Boolean,
    private val transport: NetworkTransport = OkHttpNetworkTransport(),
    private val codec: Base64Codec = AndroidBase64Codec,
    private val displayTransform: (String) -> String = { it },
    private val graceTimeoutMs: Long = GRACE_TIMEOUT_MS,
    private val graceScheduler: ((Long, () -> Unit) -> (() -> Unit))? = null,
    private val generationGate: CloudVoiceGeneration? = null,
    private val generation: Long = 0L,
    /**
     * 兜底重放音频（D04）：主引擎失败切备用时，已录 PCM 块随新会话带来，
     * 宿主就绪后先于新录音频重放，不丢切换前的说话。空表示首选会话（无重放）。
     * 新增参在 markBudgetDisabled 之前（尾随 lambda 绑定口径，见下方注释）。
     */
    private val retainedAudio: List<ByteArray> = emptyList(),
    /**
     * 重放泵调度器：默认走主线程 Handler 延时；单测注入（JVM 侧 Looper
     * 是空桩，默认调度器不可用）。签名与宽限调度器同款：返回取消句柄。
     */
    private val replayScheduler: ((Long, () -> Unit) -> (() -> Unit))? = null,
    /**
     * 终稿文本钩子（E10b）：终稿提交点（final／无 final 时的 ended／
     * stop 结算）落屏前先问钩子；返回 true 表示已接管（上屏与记账
     * 由钩子负责），不再走原 sink.commit；返回 false／未设置时走原
     * 路径一字不改。partial 预览不经过钩子；同一句迟到重发已被
     * [CloudVoiceSettle] 去重，不会二次触发。钩子抛错时降级为原
     * 提交，终稿文本不丢失。生产由窗口层接 VoiceToAi 桥。
     */
    private val onFinalText: ((String) -> Boolean)? = null,
) {
    companion object {
        /**
         * 显式停止后的宽限：服务端收到 stop 指令后回 final／ended
         * 通常数百毫秒；宽限内到的尾巴照常结算，超时则按已到
         * partial 结算，不无限等（2026-10-31 一句话末尾丢字：
         * 旧语义停录即杀 socket，服务端在途尾巴必丢）。
         */
        const val GRACE_TIMEOUT_MS = 1500L

        /**
         * 重放泵步进：每块 40ms 音频、每 20ms 喂一块（2 倍速）。2 倍速
         * 快于实时故队列能收敛（新录块同时以 1 倍速入队），又远低于
         * 宿主 1280ms 积压上限（泵在途积压约 40–80ms），不触发拥塞丢弃。
         */
        const val REPLAY_INTERVAL_MS = 20L
    }
    interface Listener {
        fun onStarted()
        fun onAmplitude(amp: Float)
        fun onDone()
        fun onFailed(reason: CloudSessionFailure)
    }

    private val settle = CloudVoiceSettle(FinalTextHookSink(sink, onFinalText), displayTransform)

    @Volatile
    private var stopped = false

    /** 宽限收尾中：已停采集、已发 stop 指令，未结算、未杀会话。 */
    @Volatile
    private var stopping = false

    /** 宽限超时取消句柄（注入调度器时由调用方提供，默认走主线程 Handler）。 */
    private var graceCancel: (() -> Unit)? = null

    /** 响应看门狗（S7/D3）：不传时自建默认计时器。 */
    private val responseTimeout: AsrProcessingTimeout =
        processingTimeout ?: AsrProcessingTimeout()

    /** 响应看门狗计时起点（宿主就绪、录音开始时记；partial/final 到达即重算预算）。 */
    private var responseWatchStartMs: Long = 0L

    private var host: PluginHost? = null
    private var recorder: CloudRecorder? = null

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * 兜底重放泵（D04）：保留音频与泵工作期间新录的块都排在这里，
     * 泵按 20ms/块依次喂给宿主，顺序即录制顺序。泵只在切备用后的
     * 会话里起作用；首选会话无保留音频，泵永不启动，热路径零变化。
     * 取块与喂块在同一把锁内完成：喂块先于失活判定，失活后的新录块
     * 才走直发，顺序永不乱。
     */
    private val replayLock = Any()
    private val replayQueue = ArrayDeque<ByteArray>()

    /** 重放泵工作中：为真时新录块一律入队排后，不直发。 */
    private var replayActive = false

    /** 重放泵取消句柄（注入调度器或默认 Handler 延时返回）。 */
    private var replayCancel: (() -> Unit)? = null

    /** 是否已出过 partial（窗口层空探针 discard 的判断依据）。 */
    val hasPartial: Boolean get() = settle.hasPartial

    /** 测试可读：宿主是否仍被持有（终结后应为 null）。 */
    internal val hasLiveHost: Boolean get() = host != null

    /**
     * 世代门：无门时恒真；有门时仅当本会话仍是窗口当前会话才真。
     * 只门文本提交与完成／失败通知，不门杀旧宿主等清理动作。
     */
    private fun isCurrentGeneration(): Boolean =
        generationGate?.isCurrent(generation) ?: true

    fun start() {
        if (stopped) return
        if (!networkAvailable()) {
            Timber.w("cloudVoice session no network plugin=%s", plugin.meta.id)
            listener.onFailed(CloudSessionFailure.NETWORK)
            return
        }
        val created = PluginHost(
            plugin = plugin,
            settings = settings,
            secrets = secrets,
            transport = transport,
            listener = object : PluginHost.Listener {
                override fun onReady() {
                    if (stopped) return
                    // 兜底重放先行（D04）：保留音频入队并起泵，须赶在录音器
                    // 启动之前——此后新录块才会在泵工作期间排进同一队列、
                    // 跟在保留音频后面，顺序不乱。
                    startRetainedReplay()
                    recorder = recorderFactory(
                        { chunk -> onRecorderChunk(chunk) },
                        { amp -> postMain { if (isCurrentGeneration()) listener.onAmplitude(amp) } },
                        { onRecorderInitFailed() },
                        { onRecorderCaptureFailed() },
                        { onRecorderFocusLost() },
                    )
                    recorder?.start()
                    // S7/D3：宿主就绪、录音开始即为响应看门狗计时起点。
                    responseWatchStartMs = System.currentTimeMillis()
                    armResponseTimeout()
                    postMain { listener.onStarted() }
                }

                override fun onPartial(text: String) {
                    if (stopped) return
                    postMain {
                        if (!isCurrentGeneration()) return@postMain
                        Timber.i(
                            "cloudVoice partial plugin=%s len=%d",
                            plugin.meta.id, text.length,
                        )
                        settle.onPartial(text)
                        // 引擎还在出字：重算预算重布看门狗，不算超时。
                        armResponseTimeout()
                    }
                }

                override fun onFinal(text: String) {
                    if (stopped) return
                    postMain {
                        if (!isCurrentGeneration()) return@postMain
                        Timber.i(
                            "cloudVoice final plugin=%s len=%d",
                            plugin.meta.id, text.length,
                        )
                        settle.onFinal(text)
                        // 终稿也是进展：重算预算重布看门狗。
                        armResponseTimeout()
                    }
                }

                override fun onError() {
                    if (stopped) return
                    stopRecorder()
                    postMain {
                        if (stopping) {
                            // 宽限中服务端报错：不再清预览（用户已松手，
                            // 预览即已说出的话），按已到 partial 结算收尾。
                            // 世代门只门结算，杀旧宿主的清理照常跑。
                            if (isCurrentGeneration()) settle.stop(discard = false)
                            finalizeGrace()
                        } else {
                            if (!isCurrentGeneration()) return@postMain
                            settle.onError()
                            terminateHost()
                            listener.onFailed(CloudSessionFailure.GENERIC)
                        }
                    }
                }

                override fun onEnded() {
                    if (stopped) return
                    stopRecorder()
                    postMain {
                        if (stopping) {
                            if (isCurrentGeneration()) settle.onEnded()
                            finalizeGrace()
                        } else {
                            if (!isCurrentGeneration()) return@postMain
                            settle.onEnded()
                            terminateHost()
                            listener.onDone()
                        }
                    }
                }

                override fun onBudgetDisabled() {
                    if (stopped) return
                    // 宽限中 stop 指令本身超预算：旧语义下 stop 后回调
                    // 本就被 stopped 门丢弃，故此处同样不标记禁用、
                    // 不通知失败，只按已到 partial 结算收尾。
                    if (stopping) {
                        postMain {
                            if (isCurrentGeneration()) settle.stop(discard = false)
                            finalizeGrace()
                        }
                        return
                    }
                    markBudgetDisabled()
                    stopRecorder()
                    postMain {
                        if (!isCurrentGeneration()) return@postMain
                        settle.onError()
                        terminateHost()
                        listener.onFailed(CloudSessionFailure.BUDGET)
                    }
                }
            },
            base64 = codec,
        )
        host = created
        created.start()
    }

    /**
     * 显式停止：界面收尾归视图，会话只结算文本。
     * discard=true（探针／主动丢弃）：旧语义不变，立即清预览并杀会话。
     * discard=false（正常松手）：优雅停止——停采集、发 stop 指令但
     * 不立即结算、不杀会话；宽限内到的 final／ended 照常结算，
     * 宽限超时或服务端终结时再按已到 partial 结算并杀会话。
     * 宽限中再调 stop(discard=true)，丢弃胜出：取消宽限、清预览、杀会话。
     */
    fun stop(discard: Boolean) {
        if (stopped) return
        cancelResponseTimeout()
        if (stopping) {
            if (!discard) return
            runCatching { graceCancel?.invoke() }
            graceCancel = null
            stopping = false
            stopped = true
            cancelReplay()
            stopRecorder()
            settle.stop(discard = true)
            host?.kill()
            host = null
            return
        }
        if (discard) {
            stopped = true
            cancelReplay()
            stopRecorder()
            settle.stop(discard = true)
            host?.stop()
            host = null
            return
        }
        stopping = true
        stopRecorder()
        val currentHost = host
        if (currentHost == null) {
            stopping = false
            stopped = true
            settle.stop(discard = false)
            return
        }
        currentHost.requestStop()
        val scheduler = graceScheduler ?: { delay, task -> defaultGraceScheduler(delay, task) }
        graceCancel = runCatching { scheduler(graceTimeoutMs) { finalizeGraceFromTimeout() } }.getOrNull()
        if (graceCancel == null) {
            // 调度失败：不等宽限，立即按超时结算，避免 stopping 永久为真、
            // 宿主永不释放；结算语义与超时一致，只是提前。
            finalizeGraceFromTimeout()
        }
    }

    /** 默认宽限调度：主线程 Handler 延时＋可取消（与注入调度器同口径）。 */
    private fun defaultGraceScheduler(delay: Long, task: () -> Unit): () -> Unit {
        val runnable = Runnable { task() }
        runCatching { mainHandler.postDelayed(runnable, delay) }
        return { runCatching { mainHandler.removeCallbacks(runnable) } }
    }

    /**
     * 响应看门狗布防（S7/D3）：预算由 [AsrTimeoutCalculator] 按
     * 已录时长算（基准 10 秒、上限 40 秒）；partial/final 到达
     * 即重算重布——引擎还在出字就不算超时，只有“录着却无进展”
     * 才会到时触发。已停／宽限中／已被新会话取代时不布防。
     */
    private fun armResponseTimeout() {
        if (stopped || stopping || !isCurrentGeneration()) return
        val elapsed = System.currentTimeMillis() - responseWatchStartMs
        responseTimeout.schedule(AsrTimeoutCalculator.timeoutMs(elapsed)) {
            onResponseTimeout()
        }
    }

    /** 响应看门狗撤防（终结／停止／宽限收尾时调用）。 */
    private fun cancelResponseTimeout() = responseTimeout.cancel()

    /**
     * 响应超时到时（S7/D3 的生产来源）：先显式打诊断事件
     * （只记插件 id 与已录时长，不记识别文本），再按分类器
     * 决策——TIMEOUT 已是等到截止的结果，立即失败并切下一跳
     * （与宿主报错同口径：清预览、杀宿主、报 TIMEOUT）。
     * 宿主就绪前（计时未起）无看门狗：宿主启动挂起是另一路
     * 看门狗的范围，不在本项虚构超时。
     */
    private fun onResponseTimeout() {
        if (stopped || stopping || !isCurrentGeneration()) return
        val elapsed = System.currentTimeMillis() - responseWatchStartMs
        DiagLog.w("voice", "timeout", mapOf("plugin" to plugin.meta.id, "elapsedMs" to elapsed))
        if (AsrFailureClassifier.classify(AsrFailureKind.TIMEOUT) !=
            AsrFailureAction.ImmediateFailover
        ) {
            return
        }
        stopRecorder()
        settle.onError()
        terminateHost()
        listener.onFailed(CloudSessionFailure.TIMEOUT)
    }

    /** 宽限收尾：结算已由各终结分支完成，此处只杀会话、关宽限门。 */
    private fun finalizeGrace() {
        if (!stopping) return
        stopping = false
        stopped = true
        cancelResponseTimeout()
        cancelReplay()
        runCatching { graceCancel?.invoke() }
        graceCancel = null
        host?.kill()
        host = null
    }

    /** 宽限超时：按已到 partial 结算，再走宽限收尾。 */
    private fun finalizeGraceFromTimeout() {
        if (!stopping) return
        if (isCurrentGeneration()) settle.stop(discard = false)
        finalizeGrace()
    }

    private fun stopRecorder() {
        runCatching { recorder?.stop() }
        recorder = null
    }

    private fun onRecorderChunk(chunk: ByteArray) {
        if (stopped) return
        // 泵工作中新录块入队排后（保留音频在前、新录在后，顺序不乱）；
        // 泵停后直发（首选会话常态，热路径零变化）。
        val queued = synchronized(replayLock) {
            if (replayActive) {
                replayQueue.addLast(chunk)
                true
            } else {
                false
            }
        }
        if (queued) return
        val encoded = runCatching { codec.encodeToString(chunk) }.getOrNull() ?: return
        host?.audio(encoded)
    }

    /**
     * 兜底重放起泵（D04）：保留音频入队，泵按 20ms/块喂给宿主。
     * 无保留音频时不启动（首选会话）。调度失败是极端情况（主线程
     * Handler 不可用）：保留音频不得静默丢一半——整队丢弃并记日志，
     * 会话仍按无重放继续（新录不受影响）。
     */
    private fun startRetainedReplay() {
        if (retainedAudio.isEmpty()) return
        synchronized(replayLock) {
            replayQueue.addAll(retainedAudio)
            replayActive = true
        }
        scheduleReplayTick()
    }

    /** 默认重放调度：主线程 Handler 延时＋可取消（与注入调度器同口径）。 */
    private fun defaultReplayScheduler(delay: Long, task: () -> Unit): () -> Unit {
        val runnable = Runnable { task() }
        runCatching { mainHandler.postDelayed(runnable, delay) }
        return { runCatching { mainHandler.removeCallbacks(runnable) } }
    }

    private fun scheduleReplayTick() {
        val scheduler = replayScheduler ?: { delay: Long, task: () -> Unit ->
            defaultReplayScheduler(delay, task)
        }
        replayCancel = runCatching { scheduler(REPLAY_INTERVAL_MS) { pumpReplayTick() } }.getOrNull()
        if (replayCancel == null) {
            Timber.w("cloudVoice replay scheduler failed; retained audio dropped")
            synchronized(replayLock) {
                replayQueue.clear()
                replayActive = false
            }
        }
    }

    /**
     * 重放泵单步：取一块、喂给宿主（取与喂同一把锁内，喂完才失活，
     * 失活后的新录块直发必在其后）；队空即停泵，不再调度。
     * 会话已停或宿主已死时清队停泵（丢弃的是已无接收方的音频）。
     */
    private fun pumpReplayTick() {
        val reschedule = synchronized(replayLock) {
            if (stopped) {
                replayQueue.clear()
                replayActive = false
                replayCancel = null
                false
            } else {
                val next = replayQueue.removeFirstOrNull()
                if (next == null) {
                    replayActive = false
                    replayCancel = null
                    false
                } else {
                    val currentHost = host
                    if (currentHost == null) {
                        replayQueue.clear()
                        replayActive = false
                        replayCancel = null
                        false
                    } else {
                        runCatching { codec.encodeToString(next) }.getOrNull()?.let {
                            currentHost.audio(it)
                        }
                        true
                    }
                }
            }
        }
        if (reschedule) scheduleReplayTick()
    }

    /** 停泵并清队：丢弃（用户主动丢弃）与终结收尾时调用。 */
    private fun cancelReplay() {
        runCatching { replayCancel?.invoke() }
        replayCancel = null
        synchronized(replayLock) {
            replayQueue.clear()
            replayActive = false
        }
    }

    private fun onRecorderInitFailed() {
        if (stopped) return
        stopped = true
        stopRecorder()
        postMain {
            if (!isCurrentGeneration()) return@postMain
            settle.onError()
            terminateHost()
            listener.onFailed(CloudSessionFailure.GENERIC)
        }
    }

    /** 采集中途失败：已录部分按正常松手结算（与离线口径一致）。 */
    private fun onRecorderCaptureFailed() {
        if (stopped) return
        stopped = true
        stopRecorder()
        postMain {
            if (!isCurrentGeneration()) return@postMain
            settle.stop(discard = false)
            terminateHost()
            listener.onDone()
        }
    }

    /** 焦点被抢：停采集、按正常松手结算。 */
    private fun onRecorderFocusLost() {
        if (stopped) return
        stopped = true
        stopRecorder()
        postMain {
            if (!isCurrentGeneration()) return@postMain
            settle.stop(discard = false)
            terminateHost()
            listener.onDone()
        }
    }

    /**
     * 非宽限终结统一收尾：杀宿主、置空、标 stopped（置于通知之前，
     * 使终结可观测；停采集仍由各路径到达时立即做，块里再停会多录
     * 音频）。宽限路径不走这里，继续走 finalizeGrace。
     */
    private fun terminateHost() {
        cancelResponseTimeout()
        cancelReplay()
        host?.kill()
        host = null
        stopped = true
    }

    /**
     * 回主线程投递：已在主线程直接跑，否则经 Handler。
     * JVM 单测里 Looper 是未 mock 的空桩（调用即抛），此时
     * 直接跑——测试替身本就与调用线程同处，不存在线程问题。
     */
    private fun postMain(task: () -> Unit) {
        val onMain = runCatching {
            Looper.myLooper() == Looper.getMainLooper()
        }.getOrDefault(true)
        if (onMain) {
            task()
        } else {
            mainHandler.post(task)
        }
    }
}
