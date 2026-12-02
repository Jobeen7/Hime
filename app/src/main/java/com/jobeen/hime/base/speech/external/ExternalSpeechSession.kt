// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.base.speech.SpeechIpc
import java.util.concurrent.atomic.AtomicBoolean

/**
 * D05 一次外部语音会话（纯逻辑，可单测）：状态机 + 终结门 +
 * 引擎编排。结果不进输入框、不进 SpeechUiBridge、不写屏——
 * 只经 [ExternalSpeechSink] 回给本次调用方。
 *
 * 时序：
 * - start()：先 onState(RECORDING)，再起引擎；stop 先于 start
 *   到达时记 stopPending，start 后立即补 stop（引擎的
 *   start/stop 顺序与 :speech 服务端的 STOP 先行口径一致）。
 * - stop()：onState(PROCESSING) 后引擎收尾，终结事件
 *   （onFinal / onStopped）到时再 onState(IDLE) + done。
 * - cancel()：终结门先置位再停引擎，引擎的后续回调一律被门挡下。
 * - 终结事件每会话只采信第一个（FINAL/ERROR/空停三选一）。
 */
class ExternalSpeechSession(
    val id: Int,
    private val engine: ExternalSpeechEngine,
    private val sink: ExternalSpeechSink,
    private val pushPcmInput: Boolean,
) : ExternalSpeechEngineListener {

    /** 终结门：FINAL/ERROR/空停/取消四路只许一路走完收尾。 */
    private val finished = AtomicBoolean(false)

    @Volatile
    private var started = false

    @Volatile
    private var stopPending = false

    /** 引擎是否在跑（管理器忙判定用；终结后恒 false）。 */
    val isRecording: Boolean get() = !finished.get() && engine.isRunning

    /** 会话是否已终结。 */
    val isFinished: Boolean get() = finished.get()

    fun start() {
        if (finished.get()) return
        started = true
        sink.onState(id, ExternalSpeechContract.SessionState.RECORDING, "recording")
        try {
            engine.start()
        } catch (t: Throwable) {
            fail(
                ExternalSpeechContract.ErrorCode.ENGINE_FAILED,
                "engine start failed",
            )
            return
        }
        // stop 先于 start 到达：引擎刚起即停，收尾走引擎终结事件。
        if (stopPending && !finished.get()) stop()
    }

    fun stop() {
        if (finished.get()) return
        if (!started) {
            stopPending = true
            return
        }
        sink.onState(id, ExternalSpeechContract.SessionState.PROCESSING, "processing")
        try {
            engine.stop()
        } catch (t: Throwable) {
            fail(
                ExternalSpeechContract.ErrorCode.ENGINE_FAILED,
                "engine stop failed",
            )
        }
    }

    fun cancel() {
        if (!finished.compareAndSet(false, true)) return
        runCatching { engine.cancel() }
        sink.onState(id, ExternalSpeechContract.SessionState.IDLE, "canceled")
        sink.onSessionDone(id)
    }

    fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
        if (finished.get()) return
        if (!pushPcmInput) return
        if (sampleRate != SpeechIpc.SAMPLE_RATE || channels != 1) {
            fail(
                ExternalSpeechContract.ErrorCode.PCM_FORMAT,
                "pcm must be 16kHz mono",
            )
            return
        }
        runCatching { engine.writePcm(pcm, sampleRate, channels) }
    }

    override fun onPartial(text: String) {
        if (finished.get()) return
        if (text.isNotEmpty()) sink.onPartial(id, text)
    }

    override fun onFinal(text: String) {
        if (!finished.compareAndSet(false, true)) return
        if (text.isNotEmpty()) sink.onFinal(id, text)
        sink.onState(id, ExternalSpeechContract.SessionState.IDLE, "final")
        sink.onSessionDone(id)
    }

    override fun onError(message: String) {
        fail(ExternalSpeechContract.ErrorCode.ENGINE_FAILED, message)
    }

    override fun onAmplitude(amplitude: Float) {
        if (finished.get()) return
        sink.onAmplitude(id, amplitude)
    }

    override fun onStopped() {
        if (!finished.compareAndSet(false, true)) return
        sink.onState(id, ExternalSpeechContract.SessionState.IDLE, "stopped")
        sink.onSessionDone(id)
    }

    private fun fail(code: Int, message: String) {
        if (!finished.compareAndSet(false, true)) return
        sink.onError(id, code, message)
        sink.onState(id, ExternalSpeechContract.SessionState.ERROR, message)
        sink.onSessionDone(id)
    }
}
