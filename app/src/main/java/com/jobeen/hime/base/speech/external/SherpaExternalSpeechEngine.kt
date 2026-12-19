// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import android.os.SystemClock
import android.util.Log
import com.jobeen.hime.base.speech.AsrModelManager
import com.jobeen.hime.base.speech.SpeechIpc
import com.jobeen.hime.base.speech.SpeechRecognitionService
import com.jobeen.hime.base.speech.VoiceRecorder
import com.jobeen.hime.base.speech.findSpeechModelFiles
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import timber.log.Timber

/**
 * D05 生产引擎：本机离线识别（:speech 进程 sherpa-onnx）。
 *
 * 复用 Hime 既有语音管线、不另造识别链：录音在主进程
 * （[VoiceRecorder]，音频先行——绑定与模型加载期间说的
 * 话进保留队列、就绪后回灌），解码在 :speech 进程
 * （[SpeechRecognitionService]，Messenger 协议见 [SpeechIpc]）。
 * 与 [com.jobeen.hime.base.speech.SherpaSpeechClient] 的区别：
 * 结果不进输入框、不进 SpeechUiBridge、不写屏，只经 listener
 * 回给外部调用方；无失败重绑（:speech 进程死亡即本会话失败，
 * 调用方重试）、无空闲常驻（会话结束即解绑）。
 *
 * 线程：录音回调在采集线程，Messenger 回信在主线程，
 * start/stop/cancel/writePcm 在服务 Binder 线程；音频队列与
 * 发送偏移只在 [audioLock] 内碰，终结只走一次（[finished] 门）。
 */
class SherpaExternalSpeechEngine(
    context: Context,
    private val sessionId: Int,
    private val pushPcm: Boolean,
    private val listener: ExternalSpeechEngineListener,
) : ExternalSpeechEngine {

    private val appContext = context.applicationContext

    private val mainHandler = Handler(Looper.getMainLooper())

    /** 终结门：FINAL/ERROR/超时/断连只许一路收尾。 */
    private val finished = AtomicBoolean(false)

    @Volatile
    private var running = false

    override val isRunning: Boolean get() = running && !finished.get()

    // ── :speech 连接 ──────────────
    private val connectLock = Any()
    private var speechMessenger: Messenger? = null
    private var speechBinder: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    private var bound = false
    private val pending = mutableListOf<Int>()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val messenger = Messenger(binder)
            Timber.d("ExtSpeech engine connected session=%d", sessionId)
            val toReplay: List<Int>
            synchronized(connectLock) {
                // 取消/收尾已解绑后迟到的连接回调：不登记
                // messenger、不挂死亡监听，否则连接与引擎引用
                // 泄漏且无人再解绑。
                if (!bound) return

                speechMessenger = messenger
                if (binder != null) {
                    val recipient = IBinder.DeathRecipient {
                        mainHandler.post {
                            if (speechBinder === binder) onSpeechBinderDied()
                        }
                    }
                    if (runCatching { binder.linkToDeath(recipient, 0) }.isSuccess) {
                        speechBinder = binder
                        deathRecipient = recipient
                    }
                }
                toReplay = pending.toList()
                pending.clear()
            }
            for (what in toReplay) {
                if (what == SpeechIpc.MSG_START && finished.get()) continue
                sendNow(what)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(connectLock) { speechMessenger = null }
            speechBinder = null
            deathRecipient = null
            onLinkLost()
        }
    }

    private val clientMessenger = Messenger(
        Handler(
            Looper.getMainLooper(),
            { msg ->
                val gen = msg.data?.getInt(SpeechIpc.KEY_GEN, 0) ?: 0
                if (gen != 0 && gen != sessionId) {
                    Timber.d("ExtSpeech drop stale msg what=%d gen=%d", msg.what, gen)
                    return@Handler true
                }
                when (msg.what) {
                    SpeechIpc.MSG_RECORDING_STARTED -> onRecordingStarted()
                    SpeechIpc.MSG_PARTIAL -> onPartial(msg.data.getString(SpeechIpc.KEY_TEXT))
                    SpeechIpc.MSG_FINAL -> onFinal(msg.data.getString(SpeechIpc.KEY_TEXT))
                    SpeechIpc.MSG_ERROR -> fail("speech recognition failed")
                    SpeechIpc.MSG_DONE -> onDone()
                }
                true
            },
        ),
    )

    // ── 音频先行：保留队列 + 后台发送 ──────────────
    private val audioLock = Any()
    private val sessionAudio = ArrayDeque<ByteArray>()

    /** 队列中未发音频字节数（audioLock 内维护，发送后即释放）。 */
    private var queuedAudioBytes = 0L

    /** 本会话累计收到的音频块数（DONE 超时估算用，不随发送释放）。 */
    private var totalAudioBlocks = 0

    /** 本代服务端会话已就绪、可收音频。 */
    @Volatile
    private var sessionLive = false

    /** 松手先于就绪：READY 到达后 flush 全部未发块＋STOP 结算。 */
    @Volatile
    private var pendingFinish = false

    /** 已本地取消：READY 到达时补 CANCEL 释放服务端会话。 */
    @Volatile
    private var cancelPending = false

    private val audioFlushExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "ext-speech-flush").apply { isDaemon = true }
    }
    private val flushTaskActive = AtomicBoolean(false)

    /** 启动截止所属代次（0＝未武装）；READY/收尾时解除。 */
    @Volatile
    private var startDeadlineArmed = false
    private val startDeadlineRunnable = Runnable { onStartDeadline() }

    /** 等 DONE 超时任务是否已挂。 */
    @Volatile
    private var awaitingDone = false
    private val doneTimeoutRunnable = Runnable { onDoneTimeout() }

    /** 会话最长录音时长任务（到时按正常松手结算，不无限录）。 */
    private val maxDurationRunnable = Runnable {
        if (!finished.get()) {
            Timber.w("ExtSpeech max duration reached session=%d", sessionId)
            stop()
        }
    }

    private fun armMaxDuration() {
        mainHandler.removeCallbacks(maxDurationRunnable)
        mainHandler.postDelayed(maxDurationRunnable, MAX_SESSION_DURATION_MS)
    }

    /** 本代最后一次 partial（DONE 超时强制结算时作定稿用）。 */
    @Volatile
    private var lastPartialText: String? = null

    /** 是否已把非空 FINAL 交给 listener（DONE/超时到达时不再补终结事件）。 */
    @Volatile
    private var finalDelivered = false

    /** 最近一次转发电平的时刻（约 10Hz 节流，见 onRecorderAmplitude）。 */
    @Volatile
    private var lastAmpPostedMs = 0L

    private var recorderOrNull: VoiceRecorder? = null

    private fun recorder(): VoiceRecorder = recorderOrNull ?: VoiceRecorder(
        context = appContext,
        onChunk = { tag, chunk -> onRecorderChunk(tag, chunk) },
        onAmplitude = { tag, amp -> onRecorderAmplitude(tag, amp) },
        onInitFailed = { tag -> onRecorderInitFailed(tag) },
        onCaptureFailed = { tag -> onRecorderCaptureFailed(tag) },
        onFocusLost = { tag -> onRecorderFocusLost(tag) },
    ).also { recorderOrNull = it }

    override fun start() {
        if (finished.get()) return
        if (running) return
        running = true
        // 模型缺失时快失败：不等绑定与加载空转 12 秒。编目离线模型
        // 不走 transducer 三件套，有活动条目即有已就绪的模型目录。
        val modelDir = runCatching { AsrModelManager.forApp(appContext).activeModelDir() }.getOrNull()
        val catalogEntry = runCatching { AsrModelManager.forApp(appContext).activeModelEntry() }.getOrNull()
        if (modelDir == null || (catalogEntry == null && findSpeechModelFiles(modelDir) == null)) {
            fail("speech model not installed")
            return
        }
        sessionLive = false
        pendingFinish = false
        cancelPending = false
        lastPartialText = null
        synchronized(audioLock) {
            sessionAudio.clear()
            queuedAudioBytes = 0L
            totalAudioBlocks = 0
        }
        if (!pushPcm) {
            val rec = recorder()
            rec.sessionTag = sessionId
            rec.start()
        }
        postBind()
        send(SpeechIpc.MSG_START)
        armStartDeadline()
        armMaxDuration()
    }

    override fun stop() {
        if (finished.get()) return
        if (!pushPcm) recorderOrNull?.stop()
        val live = sessionLive
        val hasMessenger = synchronized(connectLock) { speechMessenger } != null
        if (live && hasMessenger) {
            armDoneTimeout()
            send(SpeechIpc.MSG_STOP)
        } else {
            // 未就绪或连接已断：READY 到达后 flush＋STOP 整段结算；
            // 一直不来由 DONE 超时（比启动截止先到）按已有文本结算，
            // 不让会话挂在“已停录、未终结”。
            pendingFinish = true
            armDoneTimeout()
        }
    }

    override fun cancel() {
        if (!finished.compareAndSet(false, true)) return
        disarmStartDeadline()
        disarmDoneTimeout()
        if (!pushPcm) recorderOrNull?.stop()
        val live = sessionLive
        if (live) {
            sendNow(SpeechIpc.MSG_CANCEL)
        } else {
            // 未就绪：READY 到达时补 CANCEL；一直不来由启动截止
            // 的收尾清掉连接（截止任务见 finished 门，已置位故
            // 不再报失败，只清连接）。
            cancelPending = true
        }
        cleanup()
        running = false
    }

    override fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
        if (finished.get() || !pushPcm) return
        if (pcm.isEmpty()) return
        // 单块上限：正常块为 40ms/1280B，超大块只可能是滥用，
        // 直接丢弃不入队（队列总字节另有上限，见 onAudioChunk）。
        if (pcm.size > MAX_PCM_CHUNK_BYTES) {
            Log.w(TAG, "ExtSpeech pcm chunk too large session=$sessionId bytes=${pcm.size}")
            return
        }
        onAudioChunk(pcm)
    }

    // ── 录音回调（采集线程） ──────────────
    private fun onRecorderChunk(tag: Int, chunk: ByteArray) {
        if (tag != sessionId || finished.get()) return
        onAudioChunk(chunk)
    }

    private fun onAudioChunk(chunk: ByteArray) {
        synchronized(audioLock) {
            if (sessionAudio.size >= MAX_SESSION_AUDIO_BLOCKS ||
                queuedAudioBytes + chunk.size > MAX_QUEUED_AUDIO_BYTES
            ) {
                // 保留队列到顶（块数与总字节双界，约 120 秒）：
                // 不再收新块，已录部分仍按正常松手结算；不整段
                // 作废。只限块数不限块大小时，调用方可用大块把
                // 保留量撑到 GB 级。
                Log.w(TAG, "ExtSpeech audio queue overflow session=$sessionId")
                return
            }
            sessionAudio.addLast(chunk)
            queuedAudioBytes += chunk.size
            totalAudioBlocks++
            if (sessionLive) scheduleFlush()
        }
    }

    private fun onRecorderAmplitude(tag: Int, amp: Float) {
        if (tag != sessionId || finished.get()) return
        // 约 10Hz 节流：录音器约 25Hz 产生，跨进程回调不必全量转发。
        val now = SystemClock.uptimeMillis()
        if (now - lastAmpPostedMs < AMPLITUDE_POST_INTERVAL_MS) return
        lastAmpPostedMs = now
        listener.onAmplitude(amp)
    }

    private fun onRecorderInitFailed(tag: Int) {
        if (tag != sessionId) return
        mainHandler.post { fail("recorder init failed") }
    }

    private fun onRecorderCaptureFailed(tag: Int) {
        if (tag != sessionId) return
        mainHandler.post {
            if (finished.get()) return@post
            // 采集中途失败：已推送的音频是好的，按正常松手结算。
            stop()
        }
    }

    private fun onRecorderFocusLost(tag: Int) {
        if (tag != sessionId) return
        mainHandler.post {
            if (finished.get()) return@post
            stop()
        }
    }

    // ── 服务端回信（主线程） ──────────────
    private fun onRecordingStarted() {
        // 取消先于就绪到达：本回调是服务端会话唯一能收到 CANCEL
        // 的时机——finished 门已因 cancel() 置位，故取消检查必须
        // 在 finished 检查之前，否则 :speech 侧会话永久占位、
        // 后续 START 全被 CAS 拒绝。
        if (cancelPending) {
            cancelPending = false
            sendNow(SpeechIpc.MSG_CANCEL)
            cleanup()
            return
        }
        if (finished.get()) return
        sessionLive = true
        disarmStartDeadline()
        Timber.i("ExtSpeech ready session=%d", sessionId)
        when {
            cancelPending -> {
                cancelPending = false
                armDoneTimeout()
                sendNow(SpeechIpc.MSG_CANCEL)
            }
            pendingFinish -> {
                pendingFinish = false
                armDoneTimeout()
                scheduleFlush(stopAfterFlush = true)
            }
            else -> scheduleFlush(stopAfterFlush = false)
        }
    }

    private fun onPartial(text: String?) {
        if (finished.get()) return
        text?.takeIf { it.isNotEmpty() }?.let {
            lastPartialText = it
            listener.onPartial(it)
        }
    }

    private fun onFinal(text: String?) {
        if (finished.get()) return
        text?.takeIf { it.isNotEmpty() }?.let {
            lastPartialText = it
            finalDelivered = true
            listener.onFinal(it)
        }
        // 空 FINAL 只等 DONE 收尾（onDone 发 onStopped）。
    }

    private fun onDone() {
        disarmDoneTimeout()
        disarmStartDeadline()
        // FINAL 已给过：只清连接，不再补终结事件（会话门收到
        // 重复终结会直接丢弃，但引擎侧不再多发一次）。
        if (finalDelivered) {
            finishEngine()
            return
        }
        if (finished.compareAndSet(false, true)) {
            running = false
            listener.onStopped()
        }
        cleanup()
    }

    private fun onLinkLost() {
        if (finished.get()) return
        fail("speech service disconnected")
    }

    private fun onSpeechBinderDied() {
        if (finished.get()) return
        fail("speech service died")
    }

    private fun onStartDeadline() {
        if (!startDeadlineArmed || finished.get()) return
        startDeadlineArmed = false
        // 取消先于就绪时 cancel() 已置 finished，走到这里说明
        // 不是取消——直接报超时失败（onRecordingStarted 的
        // cancelPending 支负责取消路径的 CANCEL 补发）。
        fail("speech engine start timeout")
    }

    private fun onDoneTimeout() {
        if (!awaitingDone || finished.get()) return
        awaitingDone = false
        disarmStartDeadline()
        Timber.w("ExtSpeech DONE timeout session=%d", sessionId)
        if (finalDelivered) {
            finishEngine()
            return
        }
        // 服务端大概率已完成识别：以最后一次 partial 定稿，
        // 一字未得时按空停。
        val text = lastPartialText
        sendNow(SpeechIpc.MSG_CANCEL)
        if (finished.compareAndSet(false, true)) {
            running = false
            if (!text.isNullOrEmpty()) listener.onFinal(text) else listener.onStopped()
            cleanup()
        }
    }

    private fun fail(message: String) {
        if (!finished.compareAndSet(false, true)) return
        running = false
        disarmStartDeadline()
        disarmDoneTimeout()
        if (!pushPcm) recorderOrNull?.stop()
        sendNow(SpeechIpc.MSG_CANCEL)
        listener.onError(message)
        cleanup()
    }

    /** FINAL 已交、只等收尾：标记终结并清连接，不再发终结事件。 */
    private fun finishEngine() {
        finished.set(true)
        running = false
        disarmStartDeadline()
        disarmDoneTimeout()
        cleanup()
    }

    // ── 连接与发送 ──────────────
    private fun postBind() {
        val boundNow = synchronized(connectLock) { speechMessenger } != null
        if (boundNow) return
        if (bound) return
        bound = true
        runCatching {
            appContext.bindService(
                Intent(appContext, SpeechRecognitionService::class.java),
                connection,
                Context.BIND_AUTO_CREATE,
            )
        }.onFailure {
            bound = false
            Timber.e(it, "ExtSpeech bindService failed session=%d", sessionId)
            mainHandler.post { fail("speech service bind failed") }
        }
    }

    /** 无连接时入待发队列、连上后重放（只重放 START）。 */
    private fun send(what: Int) {
        val messenger = synchronized(connectLock) { speechMessenger }
        if (messenger != null) {
            sendNow(what)
            return
        }
        synchronized(connectLock) {
            if (speechMessenger == null) {
                if (what == SpeechIpc.MSG_START && !pending.contains(what)) pending.add(what)
                return
            }
        }
        sendNow(what)
    }

    private fun sendNow(what: Int) {
        val messenger = synchronized(connectLock) { speechMessenger } ?: return
        val msg = SpeechIpc.message(what, gen = sessionId)
        if (what == SpeechIpc.MSG_START) msg.replyTo = clientMessenger
        if (runCatching { messenger.send(msg) }.isFailure) {
            Timber.w("ExtSpeech send failed what=%d session=%d", what, sessionId)
            forceDisconnect()
            if (what == SpeechIpc.MSG_START) {
                mainHandler.post { fail("speech service send failed") }
            }
        }
    }

    private fun sendAudioNow(chunk: ByteArray) {
        val messenger = synchronized(connectLock) { speechMessenger } ?: return
        val msg = SpeechIpc.message(SpeechIpc.MSG_AUDIO, gen = sessionId, audio = chunk)
        if (runCatching { messenger.send(msg) }.isFailure) {
            Timber.w("ExtSpeech audio send failed session=%d", sessionId)
            synchronized(audioLock) { sessionLive = false }
            forceDisconnect()
            mainHandler.post { fail("speech service send failed") }
        }
    }

    private fun forceDisconnect() {
        synchronized(connectLock) { speechMessenger = null }
        val oldBinder = speechBinder
        val oldRecipient = deathRecipient
        if (oldBinder != null && oldRecipient != null) {
            runCatching { oldBinder.unlinkToDeath(oldRecipient, 0) }
        }
        speechBinder = null
        deathRecipient = null
        if (bound) {
            bound = false
            runCatching { appContext.unbindService(connection) }
        }
    }

    private fun cleanup() {
        mainHandler.removeCallbacks(maxDurationRunnable)
        synchronized(audioLock) {
            sessionAudio.clear()
            queuedAudioBytes = 0L
        }
        forceDisconnect()
        audioFlushExecutor.shutdownNow()
    }

    // ── flush：后台单线程按序推送保留音频 ──────────────
    private fun scheduleFlush(stopAfterFlush: Boolean = false) {
        if (!flushTaskActive.compareAndSet(false, true)) return
        audioFlushExecutor.execute {
            try {
                flushLoop(stopAfterFlush)
            } finally {
                flushTaskActive.set(false)
                val (hasUnsent, liveNow) = synchronized(audioLock) {
                    sessionAudio.isNotEmpty() to sessionLive
                }
                if (hasUnsent && liveNow && !finished.get()) scheduleFlush(false)
            }
        }
    }

    private fun flushLoop(stopAfterFlush: Boolean) {
        while (!finished.get()) {
            val drained = synchronized(audioLock) {
                if (!sessionLive) return@synchronized true
                var sent = 0
                while (sessionAudio.isNotEmpty() && sent < FLUSH_CHUNK_BLOCKS) {
                    val chunk = sessionAudio.first()
                    sendAudioNow(chunk)
                    if (!sessionLive) break
                    // 发出即释放：已发音频不再整段保留到会话结束。
                    sessionAudio.removeFirst()
                    queuedAudioBytes -= chunk.size
                    sent++
                }
                sessionAudio.isEmpty()
            }
            if (drained) break
            Thread.yield()
        }
        if (stopAfterFlush && !finished.get()) {
            armDoneTimeout()
            sendNow(SpeechIpc.MSG_STOP)
        }
    }

    // ── 超时 ──────────────
    private fun armStartDeadline() {
        startDeadlineArmed = true
        mainHandler.removeCallbacks(startDeadlineRunnable)
        mainHandler.postDelayed(startDeadlineRunnable, START_DEADLINE_MS)
    }

    private fun disarmStartDeadline() {
        startDeadlineArmed = false
        mainHandler.removeCallbacks(startDeadlineRunnable)
    }

    private fun armDoneTimeout() {
        if (awaitingDone) return
        awaitingDone = true
        mainHandler.removeCallbacks(doneTimeoutRunnable)
        mainHandler.postDelayed(doneTimeoutRunnable, doneTimeoutMs())
    }

    private fun disarmDoneTimeout() {
        awaitingDone = false
        mainHandler.removeCallbacks(doneTimeoutRunnable)
    }

    private fun doneTimeoutMs(): Long {
        val blocks = synchronized(audioLock) { totalAudioBlocks }
        return (DONE_TIMEOUT_BASE_MS + blocks * DONE_TIMEOUT_PER_BLOCK_MS)
            .coerceAtMost(DONE_TIMEOUT_MAX_MS)
    }

    companion object {
        private const val TAG = "ExtSpeechEngine"

        /** 启动截止：按下后 12 秒内未收到 RECORDING_STARTED 即失败。 */
        private const val START_DEADLINE_MS = 12_000L

        /** 电平转发节流：约 10Hz，录音器约 25Hz 产生。 */
        private const val AMPLITUDE_POST_INTERVAL_MS = 100L

        /** DONE 超时：基础 3s＋每保留块 20ms，封顶 10s。 */
        private const val DONE_TIMEOUT_BASE_MS = 3000L
        private const val DONE_TIMEOUT_PER_BLOCK_MS = 20L
        private const val DONE_TIMEOUT_MAX_MS = 10_000L

        /** 保留队列上限：40ms/块 × 3000 ≈ 120s（与 :speech 服务端同限）。 */
        private const val MAX_SESSION_AUDIO_BLOCKS = 3000

        /** 单次持锁连发上限：分片让出，避免长时间独占发送锁饿死采集入队。 */
        private const val FLUSH_CHUNK_BLOCKS = 50

        /** 推 PCM 单块上限（正常 1280B/40ms，64KiB 已远超正当块）。 */
        private const val MAX_PCM_CHUNK_BYTES = 64 * 1024

        /** 保留队列总字节上限：3000 块 × 1280B ≈ 120 秒。 */
        private const val MAX_QUEUED_AUDIO_BYTES = 3000L * 1280L

        /** 会话最长录音时长：与保留队列 120 秒同口径，到时自动结算。 */
        private const val MAX_SESSION_DURATION_MS = 120_000L
    }
}
