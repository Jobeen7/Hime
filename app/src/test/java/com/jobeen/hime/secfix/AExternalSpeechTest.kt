// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.aidl.SpeechConfig
import com.jobeen.hime.base.speech.external.ExternalSpeechContract
import com.jobeen.hime.base.speech.external.ExternalSpeechEngine
import com.jobeen.hime.base.speech.external.ExternalSpeechEngineListener
import com.jobeen.hime.base.speech.external.ExternalSpeechSessionManager
import com.jobeen.hime.base.speech.external.ExternalSpeechSink
import com.jobeen.hime.base.speech.external.ExternalVoiceSwitchStore
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 组：外部语音忙判定原子性、mock 并发封顶、关开关通知。 */
class AExternalSpeechTest {

    private class Sink : ExternalSpeechSink {
        override fun onState(sessionId: Int, state: Int, message: String) {}
        override fun onPartial(sessionId: Int, text: String) {}
        override fun onFinal(sessionId: Int, text: String) {}
        override fun onError(sessionId: Int, code: Int, message: String) {}
        override fun onAmplitude(sessionId: Int, amplitude: Float) {}
        override fun onSessionDone(sessionId: Int) {}
    }

    private class FakeEngine : ExternalSpeechEngine {
        override var isRunning: Boolean = false
            private set
        override fun start() { isRunning = true }
        override fun stop() { isRunning = false }
        override fun cancel() { isRunning = false }
        override fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {}
    }

    private fun manager() = ExternalSpeechSessionManager(
        gateEnabled = { true },
        recordPermissionGranted = { true },
        engineFactory = { _, _, _ -> FakeEngine() },
        callingUid = { 10123 },
    )

    @Test
    fun createdButNotStartedRealSession_blocksSecondRealSession() {
        val m = manager()
        val first = m.createSession(SpeechConfig(), Sink(), pushPcm = false)
        assertTrue(first is ExternalSpeechSessionManager.CreateResult.Ok)
        // 第一个会话尚未 start（引擎未运行），第二个仍须判忙。
        val second = m.createSession(SpeechConfig(), Sink(), pushPcm = false)
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(
                ExternalSpeechContract.StartError.BUSY,
            ),
            second,
        )
    }

    @Test
    fun mockSessions_cappedAndDoNotBlockRealSession() {
        val m = manager()
        repeat(ExternalSpeechSessionManager.MAX_CONCURRENT_MOCK_SESSIONS) {
            val r = m.createSession(
                SpeechConfig(vendorId = "mock"), Sink(), pushPcm = false,
            )
            assertTrue(r is ExternalSpeechSessionManager.CreateResult.Ok)
        }
        val overflow = m.createSession(
            SpeechConfig(vendorId = "mock"), Sink(), pushPcm = false,
        )
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(
                ExternalSpeechContract.StartError.BUSY,
            ),
            overflow,
        )
        // mock 不占真会话的忙判定。
        val real = m.createSession(SpeechConfig(), Sink(), pushPcm = false)
        assertTrue(real is ExternalSpeechSessionManager.CreateResult.Ok)
    }

    @Test
    fun switchDisable_notifiesListeners() {
        val dir = Files.createTempDirectory("a-voice-switch").toFile()
        val store = ExternalVoiceSwitchStore(File(dir, "switch.txt"))
        var notified = 0
        store.addOnDisabledListener { notified++ }
        assertTrue(store.setEnabled(true))
        assertEquals(0, notified)
        assertTrue(store.setEnabled(false))
        assertEquals(1, notified)
    }
}
