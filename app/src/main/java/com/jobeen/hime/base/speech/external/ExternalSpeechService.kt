// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import android.Manifest
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.aidl.IExternalSpeechService
import com.jobeen.hime.aidl.ISpeechCallback
import com.jobeen.hime.aidl.SpeechConfig
import java.io.File
import timber.log.Timber

/**
 * D05 外部语音输入服务（AIDL 薄适配层）：同签名应用经
 * [IExternalSpeechService] 调 Hime 语音识别。
 *
 * 判定全在 [ExternalSpeechSessionManager]（纯逻辑、可单测），
 * 本层只做三件事：Binder 桥接、回调 binder 死亡监听、会话
 * start 的下一转投递（保证 startSession 的返回值先于任何回调
 * 到达调用方）。
 *
 * 导出面：exported=true，自定义 signature 级权限
 * `${applicationId}.permission.EXTERNAL_SPEECH`（与 WO52 4.1 的
 * EXTERNAL_ACTION 同款）：仅与 Hime 同签名的应用能绑定，
 * 未授权调用方由系统直接拒绝；其余门控不变——设置页外部
 * 语音开关（默认关）+ RECORD_AUDIO 授权。归属：会话 id 从 1
 * 顺序递增、可猜测，建会话时登记调用方 uid，stop/cancel/
 * writePcm/finish/isRecording 一律先比对 uid，非建会话方
 * 调用静默忽略（见 ExternalSpeechSessionManager）。
 * 隐私：识别文本只经本次传入的 [ISpeechCallback] 回给调用方，
 * 不广播、不落盘；日志只记 sessionId 与结果长度，绝不记文本。
 */
class ExternalSpeechService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val switchStore by lazy {
        ExternalVoiceSwitchStore.shared(File(filesDir, ExternalVoiceSwitchStore.FILE_NAME))
    }

    private val manager by lazy {
        ExternalSpeechSessionManager(
            gateEnabled = { switchStore.enabled },
            recordPermissionGranted = {
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
            },
            engineFactory = { id, pushPcm, listener ->
                SherpaExternalSpeechEngine(this, id, pushPcm, listener)
            },
            callingUid = { Binder.getCallingUid() },
        )
    }

    /** 会话 id → 回调死亡监听（会话终结时摘除）。 */
    private val deathLinks = HashMap<Int, DeathLink>()
    private val deathLock = Any()

    private class DeathLink(
        val binder: IBinder,
        val recipient: IBinder.DeathRecipient,
    )

    private val binder = object : IExternalSpeechService.Stub() {
        override fun startSession(config: SpeechConfig?, callback: ISpeechCallback?): Int =
            startSessionInternal(config, callback, pushPcm = false)

        override fun startPcmSession(config: SpeechConfig?, callback: ISpeechCallback?): Int =
            startSessionInternal(config, callback, pushPcm = true)

        override fun stopSession(sessionId: Int) {
            manager.stopSession(sessionId)
        }

        override fun cancelSession(sessionId: Int) {
            // 只有确实取消了一次归属会话才摘死亡监听：非归属方
            // 猜 id 调 cancel 不得顺带摘掉受害会话的死亡监听。
            if (manager.cancelSession(sessionId)) unlinkCallbackDeath(sessionId)
        }

        override fun isRecording(sessionId: Int): Boolean = manager.isRecording(sessionId)

        override fun isAnyRecording(): Boolean = manager.isAnyRecording()

        override fun getVersion(): String = BuildConfig.VERSION_NAME

        override fun writePcm(sessionId: Int, pcm: ByteArray?, sampleRate: Int, channels: Int) {
            manager.writePcm(sessionId, pcm ?: ByteArray(0), sampleRate, channels)
        }

        override fun finishPcm(sessionId: Int) {
            manager.stopSession(sessionId)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 关开关即取消全部在途外部会话：撤销必须即时生效，
        // 已开始的录音不得在开关关闭后继续。
        switchStore.addOnDisabledListener { manager.cancelAllSessions() }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        manager.cancelAllSessions()
        super.onDestroy()
    }

    private fun startSessionInternal(
        config: SpeechConfig?,
        callback: ISpeechCallback?,
        pushPcm: Boolean,
    ): Int {
        if (callback == null) return ExternalSpeechContract.StartError.DISABLED_OR_PREPARE
        val sink = CallbackSink(callback)
        val callerUid = Binder.getCallingUid()
        val callerPackage =
            runCatching { packageManager.getPackagesForUid(callerUid)?.firstOrNull() }
                .getOrNull()
        val result = manager.createSession(config, sink, pushPcm, callerPackage)
        val ok = result as? ExternalSpeechSessionManager.CreateResult.Ok
            ?: return (result as ExternalSpeechSessionManager.CreateResult.Err).code
        // 死亡监听必须在 start 投递之前挂好：否则调用方在回调到达
        // 前死亡会留下一段无人认领的录音会话。
        if (!linkCallbackDeath(ok.sessionId, callback.asBinder())) {
            manager.cancelSession(ok.sessionId)
            return ExternalSpeechContract.StartError.DISABLED_OR_PREPARE
        }
        // 下一转再起会话：startSession 的返回值（会话 id）先于
        // 任何回调到达调用方，调用方按 id 关联回调。
        mainHandler.post { ok.session.start() }
        return ok.sessionId
    }

    private fun linkCallbackDeath(sessionId: Int, binder: IBinder?): Boolean {
        if (binder == null) return false
        val recipient = IBinder.DeathRecipient {
            Timber.w("ExtSpeech callback died session=%d", sessionId)
            unlinkCallbackDeath(sessionId)
            manager.onCallbackDied(sessionId)
        }
        val link = DeathLink(binder, recipient)
        synchronized(deathLock) { deathLinks[sessionId] = link }
        return runCatching { binder.linkToDeath(recipient, 0) }
            .onFailure {
                synchronized(deathLock) { deathLinks.remove(sessionId) }
                Timber.w(it, "ExtSpeech linkToDeath failed session=%d", sessionId)
            }.isSuccess
    }

    private fun unlinkCallbackDeath(sessionId: Int) {
        val link = synchronized(deathLock) { deathLinks.remove(sessionId) } ?: return
        runCatching { link.binder.unlinkToDeath(link.recipient, 0) }
            .onFailure {
                // 远端已死时 Binder 侧已自动摘除，属正常收尾。
                Timber.d("ExtSpeech unlinkToDeath failed session=%d", sessionId)
            }
    }

    /**
     * AIDL 回调桥：把会话 sink 事件转给调用方的 [ISpeechCallback]。
     * oneway 回调抛错（调用方已死）只记日志，不反噬会话；文本
     * 内容绝不进日志（只记长度）。
     */
    private inner class CallbackSink(private val callback: ISpeechCallback) : ExternalSpeechSink {
        override fun onState(sessionId: Int, state: Int, message: String) {
            runCatching { callback.onState(sessionId, state, message) }
                .onFailure { Timber.w("ExtSpeech onState callback failed session=%d", sessionId) }
        }

        override fun onPartial(sessionId: Int, text: String) {
            runCatching { callback.onPartial(sessionId, text) }
                .onFailure {
                    Timber.w(
                        "ExtSpeech onPartial callback failed session=%d len=%d",
                        sessionId,
                        text.length,
                    )
                }
        }

        override fun onFinal(sessionId: Int, text: String) {
            runCatching { callback.onFinal(sessionId, text) }
                .onFailure {
                    Timber.w(
                        "ExtSpeech onFinal callback failed session=%d len=%d",
                        sessionId,
                        text.length,
                    )
                }
        }

        override fun onError(sessionId: Int, code: Int, message: String) {
            runCatching { callback.onError(sessionId, code, message) }
                .onFailure { Timber.w("ExtSpeech onError callback failed session=%d", sessionId) }
        }

        override fun onAmplitude(sessionId: Int, amplitude: Float) {
            runCatching { callback.onAmplitude(sessionId, amplitude) }
                .onFailure { Timber.w("ExtSpeech onAmplitude callback failed session=%d", sessionId) }
        }

        override fun onSessionDone(sessionId: Int) {
            unlinkCallbackDeath(sessionId)
        }
    }
}
