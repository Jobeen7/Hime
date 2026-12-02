// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

/**
 * D05 联通测试引擎（纯逻辑，可单测；生产 mock 会话也走它）：
 * 不录音、不碰 :speech 进程，start() 内同步依次给
 * onPartial → onFinal，会话随即终结。固定文本不含任何输入内容。
 */
class MockExternalSpeechEngine(
    private val listener: ExternalSpeechEngineListener,
) : ExternalSpeechEngine {

    @Volatile
    private var running = false

    override val isRunning: Boolean get() = running

    override fun start() {
        running = true
        listener.onPartial(ExternalSpeechContract.MOCK_PARTIAL_TEXT)
        listener.onFinal(ExternalSpeechContract.MOCK_FINAL_TEXT)
        running = false
    }

    override fun stop() {
        // mock 会话在 start() 内已终结；stop 是空操作。
    }

    override fun cancel() {
        running = false
    }

    override fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
        // mock 会话不接受音频。
    }
}
