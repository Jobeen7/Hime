// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import com.jobeen.hime.data.ai.AiChatClient
import com.jobeen.hime.data.ai.AiChatMessage
import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.ai.AiStreamEvent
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
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** LLM 润色执行器单测（D06）：假客户端＋假数据源，不碰真网络。 */
class AiEditPolisherTest {

    private val provider = AIProvider(
        id = "p1",
        name = "test",
        baseURL = "https://example.com",
        apiPath = "v1",
        apiToken = "tok",
        defaultModelId = "m1",
    )
    private val model = AIProviderModel(
        id = "m1",
        providerId = "p1",
        displayName = "M",
        modelID = "model-1",
    )

    private class FakeSource(
        val provider: AIProvider? = null,
        val models: List<AIProviderModel> = emptyList(),
    ) : AiDataSource {
        override suspend fun getInstructionById(id: String): AIInstruction? = null
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? = provider
        override suspend fun getProviderById(id: String): AIProvider? =
            if (provider?.id == id) provider else null

        override suspend fun getModelById(id: String): AIProviderModel? =
            models.firstOrNull { it.id == id }

        override suspend fun getModelsByProviderId(providerId: String): List<AIProviderModel> =
            models.filter { it.providerId == providerId }
    }

    private class CapturingClient(
        val events: List<AiStreamEvent> = listOf(
            AiStreamEvent.Delta("润色"),
            AiStreamEvent.Delta("后文本"),
            AiStreamEvent.Done,
        ),
    ) : AiChatClient {
        var calls = 0
        var lastMessages: List<AiChatMessage>? = null

        override fun stream(
            provider: AIProvider,
            modelId: String,
            messages: List<AiChatMessage>,
        ): Flow<AiStreamEvent> {
            calls++
            lastMessages = messages
            return flowOf(*events.toTypedArray())
        }
    }

    private fun polisher(
        source: AiDataSource = FakeSource(provider, listOf(model)),
        client: AiChatClient = CapturingClient(),
    ) = AiEditPolisher(source, client)

    @Test
    fun polishSuccessCollectsDeltas() = runBlocking {
        val client = CapturingClient()
        val result = polisher(client = client).polish(
            BUILTIN_POLISH_PRESETS.first { it.id == DEFAULT_POLISH_PRESET_ID },
            "你好世界",
        )
        assertTrue(result is AiEditPolishResult.Success)
        assertEquals("润色后文本", (result as AiEditPolishResult.Success).text)
        assertEquals(1, client.calls)
        assertTrue(client.lastMessages!!.any { it.content.contains("你好世界") })
    }

    @Test
    fun polishCancellationPropagatesInsteadOfNetworkFail() = runBlocking {
        val cancelling = object : AiChatClient {
            override fun stream(
                provider: AIProvider, modelId: String, messages: List<AiChatMessage>,
            ): Flow<AiStreamEvent> = flow { throw CancellationException("cancelled") }
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking {
                polisher(client = cancelling).polish(
                    BUILTIN_POLISH_PRESETS.first { it.id == DEFAULT_POLISH_PRESET_ID },
                    "你好世界",
                )
            }
        }
        Unit
    }

    @Test
    fun skipPolishDoesNotCallClient() = runBlocking {
        val client = CapturingClient()
        val result = polisher(client = client).polish(
            BUILTIN_POLISH_PRESETS.first(),
            "原文",
            PolishPresetResolution.SkipPolish,
        )
        assertEquals(AiEditPolishResult.Success("原文", 0L), result)
        assertEquals(0, client.calls)
    }

    @Test
    fun noProviderIsUnavailableWithoutCallingClient() = runBlocking {
        val client = CapturingClient()
        val result = polisher(FakeSource(provider = null), client).polish(
            BUILTIN_POLISH_PRESETS.first(),
            "原文",
        )
        assertEquals(AiEditPolishResult.Unavailable("no_provider"), result)
        assertEquals(0, client.calls)
    }

    @Test
    fun noModelIsUnavailableWithoutCallingClient() = runBlocking {
        val client = CapturingClient()
        val result = polisher(FakeSource(provider, emptyList()), client).polish(
            BUILTIN_POLISH_PRESETS.first(),
            "原文",
        )
        assertEquals(AiEditPolishResult.Unavailable("no_model"), result)
        assertEquals(0, client.calls)
    }

    @Test
    fun errorEventBecomesFailed() = runBlocking {
        val client = CapturingClient(listOf(AiStreamEvent.Error(code = "http")))
        val result = polisher(client = client).polish(BUILTIN_POLISH_PRESETS.first(), "原文")
        assertEquals(AiEditPolishResult.Failed("http"), result)
    }

    @Test
    fun emptyPolishedTextBecomesFailed() = runBlocking {
        val client = CapturingClient(listOf(AiStreamEvent.Done))
        val result = polisher(client = client).polish(BUILTIN_POLISH_PRESETS.first(), "原文")
        assertEquals(AiEditPolishResult.Failed("empty_result"), result)
    }

    @Test
    fun blankInputFailsWithoutCallingClient() = runBlocking {
        val client = CapturingClient()
        val result = polisher(client = client).polish(BUILTIN_POLISH_PRESETS.first(), "  ")
        assertEquals(AiEditPolishResult.Failed("empty_input"), result)
        assertEquals(0, client.calls)
    }

    @Test
    fun polishInstructionSendsInstructionAndOriginal() = runBlocking {
        val client = CapturingClient()
        val result = polisher(client = client).polishInstruction("原文", "改正式一点")
        assertEquals(AiEditPolishResult.Success("润色后文本", (result as AiEditPolishResult.Success).elapsedMs), result)
        val user = client.lastMessages!!.first { it.role == "user" }
        assertTrue(user.content.contains("改正式一点"))
        assertTrue(user.content.contains("原文"))
    }

    @Test
    fun polishInstructionBlankInstructionFails() = runBlocking {
        val client = CapturingClient()
        val result = polisher(client = client).polishInstruction("原文", "  ")
        assertEquals(AiEditPolishResult.Failed("empty_instruction"), result)
        assertEquals(0, client.calls)
    }
}
