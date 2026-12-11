// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.data.merge.AiHttp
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

    // ── 窄链旧端点 ──────────────────────────────────────────────

    private class FakeHttpClient(private val response: AiHttp.Response) : AiHttp.Client {
        var calls = 0
        override fun send(r: AiHttp.Request): AiHttp.Response {
            calls++
            return response
        }
    }

    @Test
    fun `legacy builds same-shaped request as narrow chain`() {
        val engine = LegacyEndpointEngine("https://api.example.com/v1")
        val req = engine.buildRequest("", "请把下面文本总结如下： 你好")
        assertEquals("https://api.example.com/v1", req?.endpoint)
        assertEquals("请把下面文本总结如下： 你好", req?.prompt)
        assertEquals(512, req?.maxTokens)
    }

    @Test
    fun `legacy empty endpoint builds nothing and never networks`() = runBlocking {
        val http = FakeHttpClient(AiHttp.Response(true, "x", 200))
        val engine = LegacyEndpointEngine("", http)
        assertTrue(engine.availability() is EngineAvailability.Unavailable)
        assertEquals(EngineResult.Fail("no_endpoint", "未配置助手端点"), engine.complete("", "hi"))
        assertEquals(0, http.calls)
    }

    @Test
    fun `legacy public http endpoint rejected`() = runBlocking {
        val http = FakeHttpClient(AiHttp.Response(true, "x", 200))
        val engine = LegacyEndpointEngine("http://api.example.com", http)
        assertTrue(engine.availability() is EngineAvailability.Unavailable)
        assertEquals(0, http.calls)
    }

    @Test
    fun `legacy success cleans reply`() = runBlocking {
        val http = FakeHttpClient(AiHttp.Response(true, "  hello  \n", 200))
        val engine = LegacyEndpointEngine("https://api.example.com/v1", http)
        assertTrue(engine.availability() is EngineAvailability.Available)
        assertEquals(EngineResult.Ok("hello"), engine.complete("", "hi"))
        assertEquals(1, http.calls)
    }

    @Test
    fun `legacy http error does not retry on 4xx`() = runBlocking {
        val http = FakeHttpClient(AiHttp.Response(false, "bad", 401))
        val engine = LegacyEndpointEngine("https://api.example.com/v1", http)
        val result = engine.complete("", "hi")
        assertEquals(EngineResult.Fail("http", "接口返回 401"), result)
        assertEquals(1, http.calls)
    }

    // ── 本地引擎与模型目录 ──────────────────────────────────────

    @Test
    fun `local engine is honestly unavailable`() = runBlocking {
        val engine = LocalLlmEngine(null)
        assertTrue(engine.availability() is EngineAvailability.Unavailable)
        val result = engine.complete("sys", "hi")
        assertEquals(
            EngineResult.Fail("local_engine_missing", "本机构建未含本地 LLM 推理库，本地模型暂不可用，请用云端服务商"),
            result,
        )
    }

    @Test
    fun `local model catalog scans gguf only`() {
        val dir = Files.createTempDirectory("f12-gguf").toFile()
        try {
            File(dir, "model.gguf").writeBytes(ByteArray(16))
            File(dir, "notes.txt").writeText("nope")
            File(dir, "empty.gguf").createNewFile()
            File(dir, "Qwen2-0.5B.GGUF").writeBytes(ByteArray(8))
            val found = LocalModelCatalog.scan(dir)
            assertEquals(listOf("model.gguf", "Qwen2-0.5B.GGUF"), found.map { it.name })
            assertTrue(LocalModelCatalog.hasModel(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `local model catalog empty dir and missing dir`() {
        val dir = Files.createTempDirectory("f12-empty").toFile()
        try {
            assertTrue(LocalModelCatalog.scan(dir).isEmpty())
            assertFalse(LocalModelCatalog.hasModel(dir))
            assertTrue(LocalModelCatalog.scan(File(dir, "nope")).isEmpty())
            assertTrue(LocalModelCatalog.scan(null).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 选择决策 ────────────────────────────────────────────────

    private class StubEngine(
        override val kind: EngineKind,
        private val available: Boolean,
    ) : AssistantEngine {
        override suspend fun availability(): EngineAvailability =
            if (available) EngineAvailability.Available
            else EngineAvailability.Unavailable("stub_missing")
        override suspend fun complete(systemPrompt: String, userText: String): EngineResult =
            EngineResult.Fail("stub_missing")
    }

    @Test
    fun `selector cloud prefers byok then legacy`() = runBlocking {
        val byok = StubEngine(EngineKind.BYOK_CLOUD, true)
        val local = StubEngine(EngineKind.LOCAL_LLM, false)
        val legacy = StubEngine(EngineKind.LEGACY_ENDPOINT, true)
        assertEquals(byok, AssistantEngineSelector.select(EnginePreference.CLOUD, byok, local, legacy))
        val byokOff = StubEngine(EngineKind.BYOK_CLOUD, false)
        assertEquals(legacy, AssistantEngineSelector.select(EnginePreference.CLOUD, byokOff, local, legacy))
        assertEquals(null, AssistantEngineSelector.select(EnginePreference.CLOUD, byokOff, local, StubEngine(EngineKind.LEGACY_ENDPOINT, false)))
    }

    @Test
    fun `selector local prefers local then byok`() = runBlocking {
        val byok = StubEngine(EngineKind.BYOK_CLOUD, true)
        val local = StubEngine(EngineKind.LOCAL_LLM, true)
        val legacy = StubEngine(EngineKind.LEGACY_ENDPOINT, false)
        assertEquals(local, AssistantEngineSelector.select(EnginePreference.LOCAL, byok, local, legacy))
        assertEquals(byok, AssistantEngineSelector.select(EnginePreference.LOCAL, byok, StubEngine(EngineKind.LOCAL_LLM, false), legacy))
    }
}
