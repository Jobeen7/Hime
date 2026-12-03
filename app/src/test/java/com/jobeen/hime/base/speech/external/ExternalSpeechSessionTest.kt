// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech.external

import com.jobeen.hime.aidl.SpeechConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalSpeechSessionTest {

    private class RecordingSink : ExternalSpeechSink {
        val events = mutableListOf<String>()
        override fun onState(sessionId: Int, state: Int, message: String) {
            events += "state:$sessionId:$state:$message"
        }

        override fun onPartial(sessionId: Int, text: String) {
            events += "partial:$sessionId:$text"
        }

        override fun onFinal(sessionId: Int, text: String) {
            events += "final:$sessionId:$text"
        }

        override fun onError(sessionId: Int, code: Int, message: String) {
            events += "error:$sessionId:$code:$message"
        }

        override fun onAmplitude(sessionId: Int, amplitude: Float) {
            events += "amp:$sessionId:$amplitude"
        }

        override fun onSessionDone(sessionId: Int) {
            events += "done:$sessionId"
        }
    }

    private class FakeEngine : ExternalSpeechEngine {
        var listener: ExternalSpeechEngineListener? = null
        var running = false
        var startCalls = 0
        var stopCalls = 0
        var cancelCalls = 0
        val pcmFrames = mutableListOf<Triple<ByteArray, Int, Int>>()

        override val isRunning: Boolean get() = running

        override fun start() {
            startCalls++
            running = true
        }

        override fun stop() {
            stopCalls++
            running = false
            listener?.onStopped()
        }

        override fun cancel() {
            cancelCalls++
            running = false
        }

        override fun writePcm(pcm: ByteArray, sampleRate: Int, channels: Int) {
            pcmFrames += Triple(pcm, sampleRate, channels)
        }
    }

    private fun manager(
        gate: Boolean = true,
        permission: Boolean = true,
        fakes: MutableList<FakeEngine> = mutableListOf(),
        callerUid: () -> Int = { OWNER_UID },
    ) = ExternalSpeechSessionManager(
        gateEnabled = { gate },
        recordPermissionGranted = { permission },
        engineFactory = { _, _, listener ->
            FakeEngine().also { it.listener = listener; fakes += it }
        },
        callingUid = callerUid,
    )

    companion object {
        /** 建会话方 uid（单测注入的调用方）。 */
        private const val OWNER_UID = 10123

        /** 非建会话方 uid（猜到会话 id 的第三方应用）。 */
        private const val OTHER_UID = 10456
    }

    @Test fun mockSessionCompletesOneRecognition() {
        val m = manager()
        val sink = RecordingSink()
        val result = m.createSession(SpeechConfig(vendorId = "mock"), sink, pushPcm = false)
        val ok = result as ExternalSpeechSessionManager.CreateResult.Ok
        assertEquals(1, ok.sessionId)
        ok.session.start()
        assertEquals(
            listOf(
                "state:1:1:recording",
                "partial:1:联通测试中……",
                "final:1:外部语音接口联通成功",
                "state:1:0:final",
                "done:1",
            ),
            sink.events,
        )
        assertEquals(0, m.sessionCount)
        assertFalse(m.isAnyRecording())
    }

    @Test fun mockSessionNeedsNoPermissionAndIgnoresBusy() {
        // mock 不录音：无权限、已有真会话在录时仍可联通测试。
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(permission = false, fakes = fakes)
        val sink = RecordingSink()
        val real = m.createSession(SpeechConfig(), sink, pushPcm = false)
        assertTrue(real is ExternalSpeechSessionManager.CreateResult.Err)
        assertEquals(
            listOf("error:-1:401:record permission denied"),
            sink.events,
        )
        // 权限恢复后建真会话并起录，再跑 mock：mock 不受忙判定挡。
        val m2 = manager(fakes = fakes)
        val sink2 = RecordingSink()
        val ok = m2.createSession(SpeechConfig(), sink2, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        assertTrue(m2.isAnyRecording())
        val mockSink = RecordingSink()
        val mock = m2.createSession(SpeechConfig(vendorId = "mock"), mockSink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        mock.session.start()
        assertTrue(mockSink.events.any { it.startsWith("final:") })
        assertEquals(1, m2.sessionCount)
    }

    @Test fun gateOffRejectsWith403() {
        val m = manager(gate = false)
        val sink = RecordingSink()
        val result = m.createSession(SpeechConfig(vendorId = "mock"), sink, pushPcm = false)
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(-3),
            result,
        )
        assertEquals(listOf("error:-1:403:feature disabled"), sink.events)
        assertEquals(0, m.sessionCount)
    }

    @Test fun permissionDeniedRejectsWith401() {
        val m = manager(permission = false)
        val sink = RecordingSink()
        val result = m.createSession(SpeechConfig(), sink, pushPcm = false)
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(-4),
            result,
        )
        assertEquals(listOf("error:-1:401:record permission denied"), sink.events)
    }

    @Test fun unsupportedVendorRejectsWith501() {
        val m = manager()
        val sink = RecordingSink()
        val result = m.createSession(SpeechConfig(vendorId = "volc"), sink, pushPcm = false)
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(-5),
            result,
        )
        assertEquals(listOf("error:-1:501:unsupported vendor"), sink.events)
    }

    @Test fun busySecondSessionReturnsMinus2WithoutCallback() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink1 = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink1, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        assertTrue(m.isRecording(ok.sessionId))
        val sink2 = RecordingSink()
        val result = m.createSession(SpeechConfig(), sink2, pushPcm = false)
        assertEquals(
            ExternalSpeechSessionManager.CreateResult.Err(-2),
            result,
        )
        assertTrue(sink2.events.isEmpty())
        assertEquals(1, m.sessionCount)
    }

    @Test fun stopBeforeStartStartsThenStops() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.stop()
        assertEquals(0, fakes.single().stopCalls)
        ok.session.start()
        assertEquals(1, fakes.single().startCalls)
        assertEquals(1, fakes.single().stopCalls)
        assertEquals(
            listOf(
                "state:1:1:recording",
                "state:1:2:processing",
                "state:1:0:stopped",
                "done:1",
            ),
            sink.events,
        )
        assertEquals(0, m.sessionCount)
    }

    @Test fun cancelEmitsIdleAndDropsLateCallbacks() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        m.cancelSession(ok.sessionId)
        assertEquals(1, fakes.single().cancelCalls)
        // 引擎迟到的 FINAL 不得再出（终结门）。
        fakes.single().listener?.onFinal("late text")
        fakes.single().listener?.onError("late error")
        assertEquals(
            listOf(
                "state:1:1:recording",
                "state:1:0:canceled",
                "done:1",
            ),
            sink.events,
        )
        assertEquals(0, m.sessionCount)
    }

    @Test fun finalDeliveredOnlyOnce() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        val listener = fakes.single().listener!!
        listener.onPartial("你好")
        listener.onFinal("你好世界")
        listener.onFinal("你好世界 again")
        listener.onStopped()
        assertEquals(
            listOf(
                "state:1:1:recording",
                "partial:1:你好",
                "final:1:你好世界",
                "state:1:0:final",
                "done:1",
            ),
            sink.events,
        )
        assertEquals(0, m.sessionCount)
    }

    @Test fun engineErrorTerminatesOnce() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        fakes.single().listener?.onError("boom")
        fakes.single().listener?.onFinal("too late")
        assertEquals(
            listOf(
                "state:1:1:recording",
                "error:1:500:boom",
                "state:1:3:boom",
                "done:1",
            ),
            sink.events,
        )
    }

    @Test fun writePcmValidatesFormat() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = true)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        m.writePcm(ok.sessionId, byteArrayOf(1, 2, 3, 4), 16000, 1)
        assertEquals(1, fakes.single().pcmFrames.size)
        m.writePcm(ok.sessionId, byteArrayOf(1, 2), 8000, 1)
        assertEquals(
            listOf(
                "state:1:1:recording",
                "error:1:400:pcm must be 16kHz mono",
                "state:1:3:pcm must be 16kHz mono",
                "done:1",
            ),
            sink.events,
        )
        assertEquals(0, m.sessionCount)
    }

    @Test fun writePcmIgnoredOnMicSession() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        m.writePcm(ok.sessionId, byteArrayOf(1, 2), 16000, 1)
        assertTrue(fakes.single().pcmFrames.isEmpty())
        assertTrue(sink.events.none { it.startsWith("error:") })
    }

    @Test fun callbackDeathCancelsSession() {
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes)
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        m.onCallbackDied(ok.sessionId)
        assertEquals(1, fakes.single().cancelCalls)
        assertEquals(0, m.sessionCount)
        assertTrue(sink.events.contains("done:1"))
    }

    @Test fun foreignUidCannotStopCancelWriteOrProbeSession() {
        // S2：会话 id 可猜测，非建会话方猜到 id 也动不了别人的会话；
        // finishPcm 在服务层即 stopSession，同走本校验。
        var callerUid = OWNER_UID
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes, callerUid = { callerUid })
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = true)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        assertTrue(m.isRecording(ok.sessionId))

        callerUid = OTHER_UID
        m.stopSession(ok.sessionId)
        assertEquals(0, fakes.single().stopCalls)
        m.writePcm(ok.sessionId, byteArrayOf(1, 2, 3, 4), 16000, 1)
        assertTrue(fakes.single().pcmFrames.isEmpty())
        assertFalse(m.isRecording(ok.sessionId))
        assertFalse(m.cancelSession(ok.sessionId))
        assertEquals(1, m.sessionCount)

        callerUid = OWNER_UID
        assertTrue(m.isRecording(ok.sessionId))
        assertTrue(m.cancelSession(ok.sessionId))
        assertEquals(0, m.sessionCount)
    }

    @Test fun callbackDeathCancelsRegardlessOfCurrentCallerUid() {
        // 死亡监听绑在建会话方的回调 binder 上，属内部生命周期，
        // 不走归属校验：回调死亡时无论当前调用方是谁都须取消会话。
        var callerUid = OWNER_UID
        val fakes = mutableListOf<FakeEngine>()
        val m = manager(fakes = fakes, callerUid = { callerUid })
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        ok.session.start()
        callerUid = OTHER_UID
        m.onCallbackDied(ok.sessionId)
        assertEquals(1, fakes.single().cancelCalls)
        assertEquals(0, m.sessionCount)
    }

    @Test fun sessionOwnerRecordsUidAndPackage() {
        val m = manager()
        val sink = RecordingSink()
        val ok = m.createSession(
            SpeechConfig(),
            sink,
            pushPcm = false,
            callerPackage = "com.example.app",
        ) as ExternalSpeechSessionManager.CreateResult.Ok
        assertEquals(
            ExternalSpeechSessionManager.SessionOwner(OWNER_UID, "com.example.app"),
            m.ownerOf(ok.sessionId),
        )
        assertEquals(null, m.ownerOf(999))
    }

    @Test fun mockSessionIsOwnershipBoundToo() {
        // mock 会话同样登记归属（可达性不动：仍可建、仍不录音）；
        // 未 start 的 mock 会话留在登记里，正好验归属。
        var callerUid = OWNER_UID
        val m = manager(callerUid = { callerUid })
        val sink = RecordingSink()
        val ok = m.createSession(SpeechConfig(vendorId = "mock"), sink, pushPcm = false)
            as ExternalSpeechSessionManager.CreateResult.Ok
        callerUid = OTHER_UID
        assertFalse(m.cancelSession(ok.sessionId))
        assertEquals(1, m.sessionCount)
        callerUid = OWNER_UID
        assertTrue(m.cancelSession(ok.sessionId))
        assertEquals(0, m.sessionCount)
    }

    @Test fun resolveVendor() {
        assertTrue(
            ExternalSpeechContract.resolveVendor(null) is
                ExternalSpeechContract.VendorResolution.Local,
        )
        assertTrue(
            ExternalSpeechContract.resolveVendor(SpeechConfig(vendorId = "local")) is
                ExternalSpeechContract.VendorResolution.Local,
        )
        assertTrue(
            ExternalSpeechContract.resolveVendor(SpeechConfig(vendorId = "MOCK")) is
                ExternalSpeechContract.VendorResolution.Mock,
        )
        assertTrue(
            ExternalSpeechContract.resolveVendor(SpeechConfig(vendorId = "  mock  ")) is
                ExternalSpeechContract.VendorResolution.Mock,
        )
        val unsupported = ExternalSpeechContract.resolveVendor(SpeechConfig(vendorId = "volc"))
        assertEquals(
            ExternalSpeechContract.VendorResolution.Unsupported("volc"),
            unsupported,
        )
    }
}
