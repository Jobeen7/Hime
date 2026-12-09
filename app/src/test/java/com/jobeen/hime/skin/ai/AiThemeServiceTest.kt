// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.ai.EngineAvailability
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.data.merge.AiHttp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-2 AI 主题助手服务单测（TDD RED 先行）：
 * BYOK 解析 → 非流式窄链 → 抽取/解析 → 失败分级。
 * 假仓库 + 假 HTTP 客户端，不联网；缺 Key 时零请求。
 */
class AiThemeServiceTest {

    private class FakeDataSource(
        private val provider: AIProvider?,
        private val models: List<AIProviderModel> = emptyList(),
    ) : AiDataSource {
        override suspend fun getInstructionById(id: String): AIInstruction? = null
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? = provider
        override suspend fun getProviderById(id: String): AIProvider? = provider?.takeIf { it.id == id }
        override suspend fun getModelById(id: String): AIProviderModel? = models.firstOrNull { it.id == id }
        override suspend fun getModelsByProviderId(providerId: String): List<AIProviderModel> = models
    }

    private class FakeClient(
        private val body: String,
        private val code: Int = 200,
    ) : AiHttp.Client {
        var calls = 0
        var lastRequest: AiHttp.Request? = null
        override fun send(r: AiHttp.Request): AiHttp.Response {
            calls++
            lastRequest = r
            return AiHttp.Response(code in 200..299, body, code)
        }
    }

    private fun provider(token: String = "test-token", defaultModelId: String? = "m1") =
        AIProvider(
            id = "p1", name = "Test", baseURL = "https://api.example.com", apiPath = "v1",
            apiToken = token, defaultModelId = defaultModelId,
        )

    private fun model(id: String = "m1", modelID: String = "test-model") =
        AIProviderModel(id = id, providerId = "p1", displayName = "Test Model", modelID = modelID)

    private fun okBody(patchJson: String): String {
        val escaped = patchJson.replace("\\", "\\\\").replace("\"", "\\\"")
        return "{\"choices\":[{\"message\":{\"content\":\"$escaped\"}}]}"
    }

    private val snapshot = "{\"themeId\":\"amoled\",\"schemeId\":\"light\",\"colors\":{},\"keys\":[]}"

    @Test
    fun generate_successParsesPatchAndSendsNonStreamingBody() = runBlocking {
        val client = FakeClient(
            okBody("```json\n{\"summary\":\"深海蓝\",\"colors\":{\"panel\":\"#FF001133\"}}\n```"),
        )
        val service = AiThemeService(FakeDataSource(provider(), listOf(model())), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertTrue(result is AiThemeService.GenerateResult.Ok)
        val ok = result as AiThemeService.GenerateResult.Ok
        assertEquals("深海蓝", ok.parsed.summary)
        assertEquals(1, client.calls)
        val req = client.lastRequest!!
        // 端点 = baseURL + apiPath（UrlClient 再补 /chat/completions，不重复）。
        assertEquals("https://api.example.com/v1", req.endpoint)
        assertEquals("test-token", req.apiToken)
        assertEquals("test-model", req.model)
        assertEquals(AiThemeService.MAX_TOKENS, req.maxTokens)
        val body = req.requestBodyOverride!!
        assertTrue(body.contains("\"stream\":false"))
        assertTrue(body.contains("\"temperature\":0.2"))
        assertTrue(body.contains("\"max_tokens\":1800"))
        assertTrue(body.contains("改成深海蓝"))
    }

    @Test
    fun generate_noProviderNeverCallsClient() = runBlocking {
        val client = FakeClient(okBody("{}"))
        val service = AiThemeService(FakeDataSource(null), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertTrue(result is AiThemeService.GenerateResult.Fail)
        assertEquals("no_provider", (result as AiThemeService.GenerateResult.Fail).code)
        assertEquals(0, client.calls)
    }

    @Test
    fun generate_missingTokenNeverCallsClient() = runBlocking {
        val client = FakeClient(okBody("{}"))
        val service = AiThemeService(
            FakeDataSource(provider(token = ""), listOf(model())), client,
        )
        val result = service.generate("改成深海蓝", snapshot)
        assertEquals("missing_token", (result as AiThemeService.GenerateResult.Fail).code)
        assertEquals(0, client.calls)
    }

    @Test
    fun generate_noModelNeverCallsClient() = runBlocking {
        val client = FakeClient(okBody("{}"))
        val service = AiThemeService(FakeDataSource(provider(), emptyList()), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertEquals("no_model", (result as AiThemeService.GenerateResult.Fail).code)
        assertEquals(0, client.calls)
    }

    @Test
    fun generate_requestTooLongNeverCallsClient() = runBlocking {
        val client = FakeClient(okBody("{}"))
        val service = AiThemeService(FakeDataSource(provider(), listOf(model())), client)
        val result = service.generate("x".repeat(2001), snapshot)
        assertEquals("request_too_long", (result as AiThemeService.GenerateResult.Fail).code)
        assertEquals(0, client.calls)
    }

    @Test
    fun generate_http401FailsWithoutRetry() = runBlocking {
        val client = FakeClient("{\"error\":\"bad key\"}", 401)
        val service = AiThemeService(FakeDataSource(provider(), listOf(model())), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertTrue(result is AiThemeService.GenerateResult.Fail)
        assertEquals("http", (result as AiThemeService.GenerateResult.Fail).code)
        assertEquals(1, client.calls)
    }

    @Test
    fun generate_replyWithoutJsonFails() = runBlocking {
        val client = FakeClient(okBody("抱歉，我做不到。"))
        val service = AiThemeService(FakeDataSource(provider(), listOf(model())), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertEquals("no_json", (result as AiThemeService.GenerateResult.Fail).code)
    }

    @Test
    fun generate_emptyPatchFailsNoChanges() = runBlocking {
        val client = FakeClient(okBody("{\"summary\":\"没改\"}"))
        val service = AiThemeService(FakeDataSource(provider(), listOf(model())), client)
        val result = service.generate("改成深海蓝", snapshot)
        assertEquals("no_changes", (result as AiThemeService.GenerateResult.Fail).code)
    }

    @Test
    fun availability_missingTokenIsUnavailable() = runBlocking {
        val service = AiThemeService(
            FakeDataSource(provider(token = ""), listOf(model())),
            FakeClient(okBody("{}")),
        )
        val availability = service.availability()
        assertTrue(availability is EngineAvailability.Unavailable)
        assertEquals(
            "missing_token",
            (availability as EngineAvailability.Unavailable).code,
        )
    }

    @Test
    fun availability_configuredIsAvailable() = runBlocking {
        val service = AiThemeService(
            FakeDataSource(provider(), listOf(model())),
            FakeClient(okBody("{}")),
        )
        assertTrue(service.availability() is EngineAvailability.Available)
    }
}
