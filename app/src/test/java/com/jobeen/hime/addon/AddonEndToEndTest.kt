// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import com.jobeen.hime.addon.sample.SampleAddon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import android.view.SurfaceControlViewHost

/**
 * 端到端（进程内传输）：宿主会话直连示例扩展的协议分发，不经过 Binder。
 * 验的是整条协议——协商、握手、工具运行、语音、面板失败关门——以及
 * 防泄漏结构。真机 Binder 绑定（跨 App）不在 JVM 单测里，由 debug
 * 构建的示例服务在真机联调时验。
 */
class AddonEndToEndTest {
    /** 测试用进程内传输：宿主客户端直连扩展的协议分发。 */
    private class LocalAddonTransport(
        private val core: AddonServiceCore,
    ) : AddonTransport {
        override fun negotiate(hostInfo: AddonWireMap): AddonWireMap = core.negotiate(hostInfo)

        override fun openSession(
            hostInfo: AddonWireMap,
            protocolVersion: Int,
            hostFactory: (AddonHostInfo, Int) -> AddonHost,
        ): AddonServiceCore.OpenedSession? = core.openSession(hostInfo, hostFactory)

        override fun close() {
            core.disconnect()
        }
    }

    private class RecordingListener : AddonHostClient.Listener {
        val toolResults = mutableListOf<Pair<String, List<String>>>()
        val toolFailures = mutableListOf<Pair<String, AddonFailure>>()
        val voiceTexts = mutableListOf<Pair<String, Boolean>>()
        val voiceStates = mutableListOf<AddonVoiceState>()
        var connected: AddonHandshake? = null
        var incompatible: AddonHandshake? = null
        var disconnected = false

        override fun onConnected(handshake: AddonHandshake) {
            connected = handshake
        }

        override fun onIncompatible(handshake: AddonHandshake) {
            incompatible = handshake
        }

        override fun onDisconnected() {
            disconnected = true
        }

        override fun onToolResults(
            requestId: String,
            results: List<String>,
        ) {
            toolResults.add(requestId to results)
        }

        override fun onToolFailed(
            requestId: String,
            failure: AddonFailure,
        ) {
            toolFailures.add(requestId to failure)
        }

        override fun onVoiceText(
            text: String,
            isFinal: Boolean,
        ) {
            voiceTexts.add(text to isFinal)
        }

        override fun onVoiceState(state: AddonVoiceState) {
            voiceStates.add(state)
        }
    }

    private fun immediateSample(): SampleAddon =
        SampleAddon(
            addonName = "示例扩展",
            postDelayed = { _, block -> block() },
            postNow = { block -> block() },
        )

    private fun connectSample(
        listener: RecordingListener = RecordingListener(),
    ): Triple<AddonHostSession, AddonHostInfo, RecordingListener> {
        val core =
            AddonServiceCore(
                createAddon = { immediateSample() },
                rejectionReason = { null },
            )
        val session = AddonHostSession()
        val hostInfo = AddonHostInfo()
        val result = session.connectTransport(LocalAddonTransport(core), hostInfo, listener)
        assertTrue(result is AddonConnectResult.Connected)
        assertTrue(session.isConnected)
        return Triple(session, hostInfo, listener)
    }

    @Test
    fun theSampleAddonConnectsAndRunsItsTools() {
        val (session, _, listener) = connectSample()
        val handshake = listener.connected
        assertEquals("com.jobeen.hime.addon.sample", handshake?.addonId)
        assertEquals(1, handshake?.protocolVersion)
        assertTrue(handshake?.supportsPanel == true)
        assertTrue(handshake?.supportsVoice == true)
        assertEquals(listOf("bookTitle", "uppercase"), session.tools().map { it.id }.sorted())

        assertTrue(session.runTextTool("r1", "uppercase", "hello"))
        assertEquals(listOf("r1" to listOf("HELLO")), listener.toolResults)

        assertTrue(session.runTextTool("r2", "bookTitle", "你好"))
        assertEquals(listOf("r2" to listOf("《你好》")), listener.toolResults.drop(1))

        // 不存在的工具不发到扩展，直接拒绝。
        assertFalse(session.runTextTool("r3", "noSuchTool", "hello"))
        assertTrue(listener.toolFailures.isEmpty())

        session.disconnect()
        assertFalse(session.isConnected)
        assertFalse(session.runTextTool("r4", "uppercase", "hello"))
    }

    @Test
    fun theSampleVoiceFlowReportsPartialThenFinal() {
        val (session, _, listener) = connectSample()
        assertTrue(session.startVoice("v1"))
        assertEquals(
            listOf(AddonVoiceState.LISTENING, AddonVoiceState.PROCESSING, AddonVoiceState.FINISHED),
            listener.voiceStates,
        )
        assertEquals(
            listOf("示例语音" to false, "示例语音识别结果" to true),
            listener.voiceTexts,
        )
        session.disconnect()
    }

    @Test
    fun aPanelWithoutAHostWindowTokenFailsClosed() {
        val (session, _, listener) = connectSample()
        val panelHost =
            object : AddonPanelHost {
                var surfaced = false

                override fun onSurfaceReady(
                    surface: SurfaceControlViewHost.SurfacePackage,
                    widthPx: Int,
                    heightPx: Int,
                ) {
                    surfaced = true
                }

                override fun insertText(write: AddonTextWrite): AddonWriteResult = AddonWriteResult.APPLIED

                override fun readText(query: AddonTextQuery): AddonTextResult =
                    AddonTextResult(blockReason = AddonReadBlockReason.NO_EDITOR)

                override fun panelContext(): AddonPanelContext = AddonPanelContext()

                override fun requestPanelSize(
                    widthPx: Int,
                    heightPx: Int,
                ): AddonPanelContext = AddonPanelContext(widthPx = widthPx, heightPx = heightPx)

                override fun closePanel() = Unit
            }
        assertTrue(session.openPanel("p1", AddonPanelContext(hostWindowToken = null), panelHost))
        assertEquals(1, listener.toolFailures.size)
        assertEquals("p1", listener.toolFailures[0].first)
        assertEquals(AddonFailureCode.INVALID_REQUEST, listener.toolFailures[0].second.code)
        assertFalse(panelHost.surfaced)
        session.disconnect()
    }

    @Test
    fun anAddonWithNoCommonVersionIsIncompatibleAndRunsNothing() {
        val futureOnly =
            object : HimeAddon {
                override val addonId: String = "future.addon"
                override val addonName: String = "Future"
                override val supportedProtocolVersions: IntRange = 2..2
                override fun handshake(host: AddonHost): AddonHandshake = error("must not run")
                override fun openSession(host: AddonHost): HimeAddonSession? = error("must not run")
                override fun onDisconnect() = Unit
            }
        val core = AddonServiceCore(createAddon = { futureOnly }, rejectionReason = { null })
        val session = AddonHostSession()
        val listener = RecordingListener()
        val result = session.connectTransport(LocalAddonTransport(core), AddonHostInfo(), listener)
        assertTrue(result is AddonConnectResult.Incompatible)
        assertEquals("no common protocol version", listener.incompatible?.incompatibleReason)
        assertFalse(session.isConnected)
    }

    @Test
    fun aRejectedCallerIsIncompatibleAndRunsNothing() {
        val core =
            AddonServiceCore(
                createAddon = { immediateSample() },
                rejectionReason = { "caller is not the Hime keyboard" },
            )
        val session = AddonHostSession()
        val listener = RecordingListener()
        val result = session.connectTransport(LocalAddonTransport(core), AddonHostInfo(), listener)
        assertTrue(result is AddonConnectResult.Incompatible)
        assertEquals("caller is not the Hime keyboard", listener.incompatible?.incompatibleReason)
        assertFalse(session.isConnected)
    }

    @Test
    fun theWireNeverCarriesInputContentCandidatesClipboardOrDictionary() {
        val forbidden = listOf("candidate", "clipboard", "dictionar", "keyEvent", "inputText", "packageName")
        val hostKeys = AddonHostInfo().toWire().keys
        val handshakeKeys = AddonHandshake(protocolVersion = 1).toWire().keys
        val panelKeys = AddonPanelContext().toWire().keys
        val toolKeys = AddonToolDescriptor("x", "X").toWire().keys
        for (keys in listOf(hostKeys, handshakeKeys, panelKeys, toolKeys)) {
            for (word in forbidden) {
                assertTrue("wire key leaks $word: $keys", keys.none { it.contains(word, ignoreCase = true) })
            }
        }
        // 面板上下文只带尺寸/颜色/编辑器类型，不带任何文本。
        val panelValues = AddonPanelContext().toWire().values
        assertTrue(panelValues.none { it is String && it.isNotEmpty() })
        // 面板宿主的接口方法里没有候选词/剪贴板/词典/按键/包名的入口。
        val methodNames = AddonPanelHost::class.java.methods.map { it.name }
        for (word in listOf("andidate", "lipboard", "ictionary", "eyEvent", "ackage")) {
            assertTrue("panel host leaks $word: $methodNames", methodNames.none { it.contains(word) })
        }
    }
}
