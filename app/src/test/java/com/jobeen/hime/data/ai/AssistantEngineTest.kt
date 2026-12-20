// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * F12 助手引擎：BYOK 云端（假客户端＋假仓库：成功／缺服务商／缺模型／缺 token 不发请求）、
 * 窄链旧端点（请求构造与旧窄链同口径、未配端点不联网）、本地引擎诚实不可用＋模型目录扫描、
 * 引擎选择决策。
 */
class AssistantEngineTest {

    private class FakeDataSource(
        private val provider: AIProvider?,
        private val models: List<AIProviderModel> = emptyList(),
    ) : AiDataSource {
        var streamCalls = 0
        /** VA-M2 守门计数：一次 complete() 只应解析默认服务商一次。 */
        var defaultProviderCalls = 0
        override suspend fun getInstructionById(id: String): AIInstruction? = null
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? {
            defaultProviderCalls++
            return provider
        }
        override suspend fun getProviderById(id: String): AIProvider? = provider?.takeIf { it.id == id }
        override suspend fun getModelById(id: String): AIProviderModel? = models.firstOrNull { it.id == id }
        override suspend fun getModelsByProviderId(providerId: String): List<AIProviderModel> = models
    }

    private class FakeChatClient(
        private val events: List<AiStreamEvent>,
    ) : AiChatClient {
        var calls = 0
        override fun stream(provider: AIProvider, modelId: String, messages: List<AiChatMessage>): Flow<AiStreamEvent> {
            calls++
            return flowOf(*events.toTypedArray())
        }
    }

    private fun provider(token: String = "tok", defaultModelId: String? = "m1") = AIProvider(
        id = "p1", name = "Test", baseURL = "https://api.example.com", apiPath = "v1",
        apiToken = token, defaultModelId = defaultModelId,
    )

    private fun model(id: String = "m1", modelID: String = "test-model") = AIProviderModel(
        id = id, providerId = "p1", displayName = "Test Model", modelID = modelID,
    )

    private fun availableEngine() = ByokCloudEngine(
        FakeDataSource(provider(), listOf(model())),
        FakeChatClient(listOf(AiStreamEvent.Delta("你"), AiStreamEvent.Delta("好"), AiStreamEvent.Done)),
    )

    @Test
    fun `byok collects stream and cleans reply`() = runBlocking {
        val engine = availableEngine()
        assertTrue(engine.availability() is EngineAvailability.Available)
        val result = engine.complete("sys", "hello")
        assertEquals(EngineResult.Ok("你好"), result)
    }

    @Test
    fun `byok complete parses provider once`() = runBlocking {
        // 守门测试（D 批 VA-M2）：complete() 只解析一次（原 resolve() +
        // resolvedProvider() 两遍 Room 查询已合并为一次 resolveOnce()）。
        val source = FakeDataSource(provider(), listOf(model()))
        val engine = ByokCloudEngine(
            source,
            FakeChatClient(listOf(AiStreamEvent.Delta("x"), AiStreamEvent.Done)),
        )
        assertEquals(EngineResult.Ok("x"), engine.complete("sys", "hi"))
        assertEquals(1, source.defaultProviderCalls)
    }

    @Test
    fun `byok cancellation propagates instead of network fail`() = runBlocking {
        val cancelling = object : AiChatClient {
            override fun stream(
                provider: AIProvider, modelId: String, messages: List<AiChatMessage>,
            ): Flow<AiStreamEvent> = flow { throw CancellationException("cancelled") }
        }
        val engine = ByokCloudEngine(FakeDataSource(provider(), listOf(model())), cancelling)
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { engine.complete("", "你好") }
        }
        Unit
    }

    @Test
    fun `byok error event surfaces code`() = runBlocking {
        val engine = ByokCloudEngine(
            FakeDataSource(provider(), listOf(model())),
            FakeChatClient(listOf(AiStreamEvent.Error("boom", "http"))),
        )
        assertEquals(EngineResult.Fail("http", "boom"), engine.complete("sys", "hello"))
    }

    @Test
    fun `byok no provider never calls client`() = runBlocking {
        val client = FakeChatClient(listOf(AiStreamEvent.Delta("x"), AiStreamEvent.Done))
        val engine = ByokCloudEngine(FakeDataSource(null), client)
        assertTrue(engine.availability() is EngineAvailability.Unavailable)
        assertEquals(EngineResult.Fail("no_provider", "未配置 AI 服务商"), engine.complete("sys", "hi"))
        assertEquals(0, client.calls)
    }

    @Test
    fun `byok missing token never calls client`() = runBlocking {
        val client = FakeChatClient(listOf(AiStreamEvent.Delta("x"), AiStreamEvent.Done))
        val engine = ByokCloudEngine(FakeDataSource(provider(token = ""), listOf(model())), client)
        assertEquals(EngineResult.Fail("missing_token", "请先在服务商设置里填写 API Token"), engine.complete("sys", "hi"))
        assertEquals(0, client.calls)
    }

    @Test
    fun `byok no model never calls client`() = runBlocking {
        val client = FakeChatClient(listOf(AiStreamEvent.Delta("x"), AiStreamEvent.Done))
        val engine = ByokCloudEngine(FakeDataSource(provider(defaultModelId = null), emptyList()), client)
        assertEquals(EngineResult.Fail("no_model", "服务商未配置模型"), engine.complete("sys", "hi"))
        assertEquals(0, client.calls)
    }

    @Test
    fun `byok blank input rejected without network`() = runBlocking {
        val client = FakeChatClient(listOf(AiStreamEvent.Delta("x"), AiStreamEvent.Done))
        val engine = ByokCloudEngine(FakeDataSource(provider(), listOf(model())), client)
        assertEquals(EngineResult.Fail("empty_input", "没有可发送的文字"), engine.complete("sys", "   "))
        assertEquals(0, client.calls)
    }

    @Test
    fun `byok empty stream result is empty_result`() = runBlocking {
        val engine = ByokCloudEngine(
            FakeDataSource(provider(), listOf(model())),
            FakeChatClient(listOf(AiStreamEvent.Done)),
        )
        assertEquals(EngineResult.Fail("empty_result", "没有生成结果"), engine.complete("sys", "hi"))
    }

    private class StubEngine(private val available: Boolean) : AssistantEngine {
        override val kind: EngineKind = EngineKind.BYOK_CLOUD
        override suspend fun availability(): EngineAvailability =
            if (available) EngineAvailability.Available
            else EngineAvailability.Unavailable("stub_missing")
        override suspend fun complete(systemPrompt: String, userText: String): EngineResult =
            EngineResult.Fail("stub_missing")
    }

    @Test
    fun `selector returns cloud only when available`() = runBlocking {
        val byok = StubEngine(true)
        assertEquals(byok, AssistantEngineSelector.select(byok))
        assertEquals(null, AssistantEngineSelector.select(StubEngine(false)))
        assertEquals("stub_missing", AssistantEngineSelector.unavailableCode(StubEngine(false)))
    }
}
