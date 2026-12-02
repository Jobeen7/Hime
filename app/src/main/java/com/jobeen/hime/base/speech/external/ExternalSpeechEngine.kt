// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

/**
 * D05 外部语音会话的引擎抽象（纯逻辑接口）：会话状态机只认这个
 * 口，不认具体引擎——生产走 :speech 进程的离线引擎，联通测试
 * 走 mock 引擎，单测走假引擎。
 *
 * 线程：start/stop/cancel/writePcm 由服务侧调用（Binder 线程或
 * 主线程）；listener 回调由引擎实现在其自己的线程上调用，会话
 * 内部用终结门保证只终结一次。
 */
interface ExternalSpeechEngine {
    /** 引擎是否正在录音／解码（会话忙判定用）。 */
    val isRunning: Boolean

    /** 开始采集／解码；失败抛异常，由会话转 onError(500)。 */
    fun start()

    /** 停止采集并等最终结果（listener 后续给 onFinal 或 onStopped）。 */
    fun stop()

    /** 放弃会话（不出 FINAL；listener 的后续回调一律被会话门挡下）。 */
    fun cancel()

    /** PCM 推流模式：调用方推一块音频；mic 模式的引擎可忽略。 */
    fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int)
}

/** 引擎 → 会话的回调（终结事件每会话只采信第一个，见会话门）。 */
interface ExternalSpeechEngineListener {
    fun onPartial(text: String)
    fun onFinal(text: String)
    fun onError(message: String)
    fun onAmplitude(amplitude: Float)

    /** 引擎会话已结束且无 FINAL（如 stop 后空结果、cancel 完成）。 */
    fun onStopped()
}

/**
 * 会话 → 调用方的回调（纯 Kotlin 口，不含 Android 类型，单测可
 * 直接实现；服务适配层再桥到 AIDL ISpeechCallback）。
 * 隐私：文本只经这里回给本次调用方，不广播、不落盘；实现方
 * （服务适配层）日志只记 sessionId 与长度，绝不记文本内容。
 */
interface ExternalSpeechSink {
    fun onState(sessionId: Int, state: Int, message: String)
    fun onPartial(sessionId: Int, text: String)
    fun onFinal(sessionId: Int, text: String)
    fun onError(sessionId: Int, code: Int, message: String)
    fun onAmplitude(sessionId: Int, amplitude: Float)

    /** 会话已终结（FINAL/ERROR/取消/空停任一之后），管理器据此摘会话。 */
    fun onSessionDone(sessionId: Int)
}
