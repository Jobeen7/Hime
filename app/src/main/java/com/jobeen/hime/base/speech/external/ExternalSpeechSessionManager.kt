// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.aidl.SpeechConfig

/**
 * D05 外部语音会话管理器（纯逻辑，可单测）：会话登记、门控、
 * 忙判定、供应商分流。服务适配层只做 Binder 桥接与死亡监听，
 * 判定全在这里。
 *
 * 判定顺序与参照实现的对外接口一致：开关 → mock → 录音权限 → 忙 →
 * 建会话。开关/权限/供应商失败时先给调用方 onError(-1, code)
 * 再回负数错误码；忙只回 -2，不发回调（调用方已持有活会话，
 * 不再多发一条无会话 id 的错误）。
 * 会话 start 由服务层在 startSession 返回后下一转再调
 * （Handler.post），保证回调到达时调用方已拿到会话 id。
 *
 * 归属校验（S2）：会话 id 从 1 顺序递增、可猜测，故建会话时登记
 * 调用方 uid（+ 包名只作诊断记录），stop/cancel/writePcm/
 * finish/isRecording 一律先比对当前调用方 uid——不符时与未知
 * 会话 id 同等处理（静默忽略 / isRecording 回 false），不泄露
 * 会话是否存在。uid 由调用方注入（生产取 Binder.getCallingUid），
 * 本类不直接碰 Binder，保持纯逻辑可单测。onCallbackDied 与
 * cancelAllSessions 是内部生命周期（死亡监听本就绑在建会话方
 * 的回调 binder 上），不走归属校验。
 */
class ExternalSpeechSessionManager(
    /** 设置页外部语音开关（默认关，见 ExternalVoiceSwitchStore）。 */
    private val gateEnabled: () -> Boolean,
    /** Hime 是否已获 RECORD_AUDIO 授权。 */
    private val recordPermissionGranted: () -> Boolean,
    /** 生产引擎工厂（:speech 进程离线引擎）。 */
    private val engineFactory: (sessionId: Int, pushPcm: Boolean, listener: ExternalSpeechEngineListener) -> ExternalSpeechEngine,
    /**
     * 当前 Binder 调用方 uid（生产：Binder.getCallingUid；单测注入）。
     * 必填、无默认值——漏传即编译失败，不留静默放行的缺省。
     */
    private val callingUid: () -> Int,
) {
    sealed interface CreateResult {
        /** 建会话成功；服务层随后调 [session].start()。 */
        data class Ok(val sessionId: Int, val session: ExternalSpeechSession) : CreateResult

        /** 失败；code 见 [ExternalSpeechContract.StartError]。 */
        data class Err(val code: Int) : CreateResult
    }

    private val lock = Any()
    private val sessions = HashMap<Int, SessionRecord>()
    private var nextId = 1

    /** 一次登记会话 + 建会话时登记的调用方归属。 */
    private data class SessionRecord(
        val session: ExternalSpeechSession,
        val ownerUid: Int,
        /** mock 联通会话：不录音，忙判定与真会话分开计数。 */
        val isMock: Boolean,
        /** 调用方包名：只作诊断记录，校验只比 uid。 */
        val ownerPackage: String?,
    )

    /** 建会话时登记的调用方归属（单测核对记录用）。 */
    data class SessionOwner(val uid: Int, val packageName: String?)

    /** 当前登记会话数（单测用）。 */
    val sessionCount: Int get() = synchronized(lock) { sessions.size }

    /** 登记的调用方归属；会话不存在时回 null。 */
    internal fun ownerOf(sessionId: Int): SessionOwner? =
        synchronized(lock) {
            sessions[sessionId]?.let { SessionOwner(it.ownerUid, it.ownerPackage) }
        }

    fun createSession(
        config: SpeechConfig?,
        sink: ExternalSpeechSink,
        pushPcm: Boolean,
        callerPackage: String? = null,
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
        // mock 联通测试不录音、不碰引擎：权限检查对它不适用，
        // 但开关检查已在上面走过（关闭时连联通测试也拒绝）；
        // 并发数单独封顶，防反复建 mock 会话刷会话 id 与登记表。
        if (vendor is ExternalSpeechContract.VendorResolution.Mock) {
            return createSessionLocked(
                sink = sink,
                pushPcm = pushPcm,
                callerPackage = callerPackage,
                isMock = true,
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
        // 忙判定与登记在同一临界区内完成（见 createSessionLocked）：
        // 已建未启的会话同样占位，分开判定会被并发/连发绕过。
        return createSessionLocked(
            sink = sink,
            pushPcm = pushPcm,
            callerPackage = callerPackage,
            isMock = false,
            engineFactory = { id, listener -> engineFactory(id, pushPcm, listener) },
        )
    }

    /**
     * 归属内的一次会话；调用方 uid 与登记的 ownerUid 不符时回 null，
     * 与未知会话 id 同等处理（不泄露会话是否存在）。
     */
    private fun ownedSession(sessionId: Int): ExternalSpeechSession? =
        synchronized(lock) {
            sessions[sessionId]?.takeIf { it.ownerUid == callingUid() }?.session
        }

    /** 归属内才停录；非归属方调用静默忽略（与未知 id 同等）。 */
    fun stopSession(sessionId: Int) {
        ownedSession(sessionId)?.stop()
    }

    /**
     * 归属内才取消并摘登记；回 true 表示确实取消了一次会话。
     * 非归属方 / 未知 id 回 false（服务层据此决定是否摘死亡监听，
     * 避免非归属方顺带摘掉受害会话的死亡监听）。
     */
    fun cancelSession(sessionId: Int): Boolean {
        val session = synchronized(lock) {
            sessions[sessionId]
                ?.takeIf { it.ownerUid == callingUid() }
                ?.also { sessions.remove(sessionId) }
                ?.session
        } ?: return false
        session.cancel()
        return true
    }

    /** 取消全部会话（服务 onDestroy 时用，不留幽灵录音）。 */
    fun cancelAllSessions() {
        val all = synchronized(lock) {
            sessions.values.map { it.session }.also { sessions.clear() }
        }
        all.forEach { it.cancel() }
    }

    /** 调用方 binder 死亡：会话自动取消，不留幽灵录音。 */
    fun onCallbackDied(sessionId: Int) {
        val session = synchronized(lock) { sessions.remove(sessionId)?.session }
        session?.cancel()
    }

    /** 归属内才推 PCM；非归属方调用静默忽略（与未知 id 同等）。 */
    fun writePcm(sessionId: Int, pcm: ByteArray, sampleRate: Int, channels: Int) {
        ownedSession(sessionId)?.writePcm(pcm, sampleRate, channels)
    }

    /** 归属内且在录才回 true；非归属方一律 false（不泄露）。 */
    fun isRecording(sessionId: Int): Boolean =
        ownedSession(sessionId)?.isRecording == true

    fun isAnyRecording(): Boolean =
        synchronized(lock) { sessions.values.any { it.session.isRecording } }

    private fun createSessionLocked(
        sink: ExternalSpeechSink,
        pushPcm: Boolean,
        callerPackage: String?,
        isMock: Boolean,
        engineFactory: (sessionId: Int, listener: ExternalSpeechEngineListener) -> ExternalSpeechEngine,
    ): CreateResult {
        val sessionId: Int
        val session: ExternalSpeechSession
        synchronized(lock) {
            // 一次只许一个未终结的真会话（含已建未启）：忙判定
            // 与登记同锁，连发/并发建会话只有一个能过。mock 不
            // 录音、不与真会话互斥，但自身并发封顶。
            val busy = if (isMock) {
                sessions.values.count { it.isMock && !it.session.isFinished } >=
                    MAX_CONCURRENT_MOCK_SESSIONS
            } else {
                sessions.values.any { !it.isMock && !it.session.isFinished }
            }
            if (busy) {
                return CreateResult.Err(ExternalSpeechContract.StartError.BUSY)
            }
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
            sessions[sessionId] =
                SessionRecord(session, callingUid(), isMock, callerPackage)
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

    companion object {
        /** mock 联通会话并发上限（不录音，只防刷 id 与登记表）。 */
        const val MAX_CONCURRENT_MOCK_SESSIONS = 4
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
