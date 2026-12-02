// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.aidl.SpeechConfig

/**
 * D05 外部语音会话管理器（纯逻辑，可单测）：会话登记、门控、
 * 忙判定、供应商分流。服务适配层只做 Binder 桥接与死亡监听，
 * 判定全在这里。
 *
 * 判定顺序与 来源仓-F 对外接口一致：开关 → mock → 录音权限 → 忙 →
 * 建会话。开关/权限/供应商失败时先给调用方 onError(-1, code)
 * 再回负数错误码；忙只回 -2，不发回调（调用方已持有活会话，
 * 不再多发一条无会话 id 的错误）。
 * 会话 start 由服务层在 startSession 返回后下一转再调
 * （Handler.post），保证回调到达时调用方已拿到会话 id。
 */
class ExternalSpeechSessionManager(
    /** 设置页外部语音开关（默认关，见 ExternalVoiceSwitchStore）。 */
    private val gateEnabled: () -> Boolean,
    /** Hime 是否已获 RECORD_AUDIO 授权。 */
    private val recordPermissionGranted: () -> Boolean,
    /** 生产引擎工厂（:speech 进程离线引擎）。 */
    private val engineFactory: (sessionId: Int, pushPcm: Boolean, listener: ExternalSpeechEngineListener) -> ExternalSpeechEngine,
) {
    sealed interface CreateResult {
        /** 建会话成功；服务层随后调 [session].start()。 */
        data class Ok(val sessionId: Int, val session: ExternalSpeechSession) : CreateResult

        /** 失败；code 见 [ExternalSpeechContract.StartError]。 */
        data class Err(val code: Int) : CreateResult
    }

    private val lock = Any()
    private val sessions = HashMap<Int, ExternalSpeechSession>()
    private var nextId = 1

    /** 当前登记会话数（单测用）。 */
    val sessionCount: Int get() = synchronized(lock) { sessions.size }

    fun createSession(
        config: SpeechConfig?,
        sink: ExternalSpeechSink,
        pushPcm: Boolean,
    ): CreateResult {
        if (!gateEnabled()) {
            sink.onError(
                -1,
                ExternalSpeechContract.ErrorCode.FEATURE_DISABLED,
                "feature disabled",
            )
            return CreateResult.Err(ExternalSpeechContract.StartError.DISABLED_OR_PREPARE)
        }
        val vendor = ExternalSpeechContract.resolveVendor(config)
        if (vendor is ExternalSpeechContract.VendorResolution.Unsupported) {
            sink.onError(
                -1,
                ExternalSpeechContract.ErrorCode.UNSUPPORTED_VENDOR,
                "unsupported vendor",
            )
            return CreateResult.Err(ExternalSpeechContract.StartError.UNSUPPORTED_VENDOR)
        }
        // mock 联通测试不录音、不碰引擎：权限与忙检查对它不适用，
        // 但开关检查已在上面走过（关闭时连联通测试也拒绝）。
        if (vendor is ExternalSpeechContract.VendorResolution.Mock) {
            return createSessionLocked(
                sink = sink,
                pushPcm = pushPcm,
                engineFactory = { _, listener -> MockExternalSpeechEngine(listener) },
            )
        }
        if (!recordPermissionGranted()) {
            sink.onError(
                -1,
                ExternalSpeechContract.ErrorCode.PERMISSION_DENIED,
                "record permission denied",
            )
            return CreateResult.Err(ExternalSpeechContract.StartError.NO_PERMISSION)
        }
        synchronized(lock) {
            if (sessions.values.any { it.isRecording }) {
                return CreateResult.Err(ExternalSpeechContract.StartError.BUSY)
            }
        }
        return createSessionLocked(
            sink = sink,
            pushPcm = pushPcm,
            engineFactory = { id, listener -> engineFactory(id, pushPcm, listener) },
        )
    }

    fun stopSession(sessionId: Int) {
        synchronized(lock) { sessions[sessionId] }?.stop()
    }

    fun cancelSession(sessionId: Int) {
        val session = synchronized(lock) { sessions.remove(sessionId) }
        session?.cancel()
    }

    /** 取消全部会话（服务 onDestroy 时用，不留幽灵录音）。 */
    fun cancelAllSessions() {
        val all = synchronized(lock) {
            sessions.values.toList().also { sessions.clear() }
        }
        all.forEach { it.cancel() }
    }

    /** 调用方 binder 死亡：会话自动取消，不留幽灵录音。 */
    fun onCallbackDied(sessionId: Int) {
        cancelSession(sessionId)
    }

    fun writePcm(sessionId: Int, pcm: ByteArray, sampleRate: Int, channels: Int) {
        synchronized(lock) { sessions[sessionId] }?.writePcm(pcm, sampleRate, channels)
    }

    fun isRecording(sessionId: Int): Boolean =
        synchronized(lock) { sessions[sessionId] }?.isRecording == true

    fun isAnyRecording(): Boolean =
        synchronized(lock) { sessions.values.any { it.isRecording } }

    private fun createSessionLocked(
        sink: ExternalSpeechSink,
        pushPcm: Boolean,
        engineFactory: (sessionId: Int, listener: ExternalSpeechEngineListener) -> ExternalSpeechEngine,
    ): CreateResult {
        val sessionId: Int
        val session: ExternalSpeechSession
        synchronized(lock) {
            sessionId = nextId++
            val forwardingSink = ForwardingSink(sessionId, sink)
            // 引擎后于会话构造：listener 须指向已构造好的会话，
            // 故先建会话壳再由工厂以 listener 补引擎——用 holder
            // 解这个自引用：会话的 engine 字段在构造后由工厂闭包
            // 捕获的 listener 绑定，工厂在会话构造完成后才调用。
            val holder = EngineHolder()
            val s = ExternalSpeechSession(
                id = sessionId,
                engine = holder,
                sink = forwardingSink,
                pushPcmInput = pushPcm,
            )
            holder.engine = engineFactory(sessionId, s)
            session = s
            sessions[sessionId] = session
        }
        return CreateResult.Ok(sessionId, session)
    }

    private fun removeSession(sessionId: Int) {
        synchronized(lock) { sessions.remove(sessionId) }
    }

    /** 终结时先摘登记再转交调用方回调（摘晚了忙判定会误判）。 */
    private inner class ForwardingSink(
        private val sessionId: Int,
        private val outer: ExternalSpeechSink,
    ) : ExternalSpeechSink {
        override fun onState(sessionId: Int, state: Int, message: String) {
            outer.onState(sessionId, state, message)
        }

        override fun onPartial(sessionId: Int, text: String) {
            outer.onPartial(sessionId, text)
        }

        override fun onFinal(sessionId: Int, text: String) {
            outer.onFinal(sessionId, text)
        }

        override fun onError(sessionId: Int, code: Int, message: String) {
            outer.onError(sessionId, code, message)
        }

        override fun onAmplitude(sessionId: Int, amplitude: Float) {
            outer.onAmplitude(sessionId, amplitude)
        }

        override fun onSessionDone(sessionId: Int) {
            removeSession(sessionId)
            outer.onSessionDone(sessionId)
        }
    }

    /**
     * 引擎占位：会话构造时引擎尚不存在（listener 须指向会话本身），
     * 先以 holder 占位，工厂返回真引擎后立即填入；填入前不会有
     * 任何引擎调用（start 由服务层在 createSession 返回后才调）。
     */
    private class EngineHolder : ExternalSpeechEngine {
        @Volatile
        var engine: ExternalSpeechEngine? = null

        override val isRunning: Boolean get() = engine?.isRunning == true

        override fun start() {
            engine?.start()
        }

        override fun stop() {
            engine?.stop()
        }

        override fun cancel() {
            engine?.cancel()
        }

        override fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
            engine?.writePcm(pcm, sampleRate, channels)
        }
    }
}
