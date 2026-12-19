// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.data.ai.AiBackupCodec
import com.jobeen.hime.data.ai.AiChatClient
import com.jobeen.hime.data.ai.AiChatMessage
import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.ai.AiInstructionRunner
import com.jobeen.hime.data.ai.AiStreamEvent
import com.jobeen.hime.data.ai.assistant.AssistantConnection
import com.jobeen.hime.data.ai.assistant.AssistantFailure
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownBlock
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownParser
import com.jobeen.hime.data.ai.assistant.AssistantMarkdownStyle
import com.jobeen.hime.data.ai.assistant.AssistantMessage
import com.jobeen.hime.data.ai.assistant.AssistantProtocol
import com.jobeen.hime.data.ai.assistant.layout.LayoutAssistantPatch
import com.jobeen.hime.data.ai.clampRequestTimeoutSeconds
import com.jobeen.hime.data.ai.edit.AiEditPolishResult
import com.jobeen.hime.data.ai.edit.AiEditPolisher
import com.jobeen.hime.data.ai.edit.AiEditPromptSelector
import com.jobeen.hime.data.ai.edit.AiEditRerunCoordinator
import com.jobeen.hime.data.ai.edit.BUILTIN_POLISH_PRESETS
import com.jobeen.hime.data.ai.edit.InMemoryAiEditAudioCache
import com.jobeen.hime.data.ai.edit.InMemoryAiEditHistoryStore
import com.jobeen.hime.data.ai.edit.MAX_HISTORY_RECORDS
import com.jobeen.hime.data.ai.edit.PromptSelectionFailReason
import com.jobeen.hime.data.ai.edit.PromptSelectionResult
import com.jobeen.hime.data.ai.renderUserPromptTemplate
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** A 组：AI 模板单遍渲染、还原 token 端点绑定、停用服务商、输出/请求上限。 */
class AAiSafetyTest {

    private fun provider(
        id: String = "p1",
        baseURL: String = "https://example.com",
        apiPath: String = "v1",
        apiToken: String = "tok",
        isEnabled: Boolean = true,
        defaultModelId: String? = "m1",
    ) = AIProvider(
        id = id,
        name = "test",
        isEnabled = isEnabled,
        baseURL = baseURL,
        apiPath = apiPath,
        apiToken = apiToken,
        defaultModelId = defaultModelId,
    )

    private val model = AIProviderModel(
        id = "m1", providerId = "p1", displayName = "M", modelID = "model-1",
    )

    private class FakeSource(
        val provider: AIProvider? = null,
        val models: List<AIProviderModel> = emptyList(),
        val instruction: AIInstruction? = null,
    ) : AiDataSource {
        override suspend fun getInstructionById(id: String): AIInstruction? = instruction
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? = provider
        override suspend fun getProviderById(id: String): AIProvider? =
            if (provider?.id == id) provider else null
        override suspend fun getModelById(id: String): AIProviderModel? =
            models.firstOrNull { it.id == id }
        override suspend fun getModelsByProviderId(
            providerId: String,
        ): List<AIProviderModel> = models.filter { it.providerId == providerId }
    }

    private class FakeClient(
        val events: List<AiStreamEvent> = listOf(AiStreamEvent.Delta("ok"), AiStreamEvent.Done),
    ) : AiChatClient {
        var calls = 0
        override fun stream(
            provider: AIProvider,
            modelId: String,
            messages: List<AiChatMessage>,
        ): Flow<AiStreamEvent> {
            calls++
            return flowOf(*events.toTypedArray())
        }
    }

    @Test
    fun template_substitutedValueIsNotRescanned() {
        val out = renderUserPromptTemplate(
            template = "处理：{{input}}",
            input = "{{pasteboardContent}}",
            pasteboardContent = "剪贴板秘密",
            selectedText = "选中秘密",
        )
        assertEquals("处理：{{pasteboardContent}}", out)
        assertFalse(out.contains("剪贴板秘密"))
    }

    @Test
    fun retainedToken_onlySameEndpointKeepsLocalToken() {
        val local = provider()
        assertEquals("tok", AiBackupCodec.retainedToken(provider(apiToken = ""), local))
        assertEquals(
            "",
            AiBackupCodec.retainedToken(
                provider(baseURL = "https://evil.example.com", apiToken = ""), local,
            ),
        )
        assertEquals(
            "",
            AiBackupCodec.retainedToken(provider(apiPath = "v2", apiToken = ""), local),
        )
        assertEquals(
            "",
            AiBackupCodec.retainedToken(provider(id = "other", apiToken = ""), local),
        )
    }

    @Test
    fun clampRequestTimeout_boundsAndNonFinite() {
        assertEquals(5L, clampRequestTimeoutSeconds(0.5))
        assertEquals(300L, clampRequestTimeoutSeconds(1e9))
        assertEquals(60L, clampRequestTimeoutSeconds(Double.NaN))
        assertEquals(60L, clampRequestTimeoutSeconds(Double.POSITIVE_INFINITY))
        assertEquals(42L, clampRequestTimeoutSeconds(42.0))
    }

    @Test
    fun instructionRunner_disabledProvider_doesNotCallClient() = runBlocking {
        val instruction = AIInstruction(
            id = "i1", name = "n", detail = "d", providerID = "p1",
        )
        val client = FakeClient()
        val runner = AiInstructionRunner(
            FakeSource(provider(isEnabled = false), listOf(model), instruction),
            client,
        )
        val run = runner.run("i1", "输入")!!
        val events = run.events.toList()
        assertEquals(0, client.calls)
        assertTrue(events.single() is AiStreamEvent.Error)
        assertEquals("no_provider", (events.single() as AiStreamEvent.Error).code)
    }

    @Test
    fun polisher_disabledProviderAndOverlongOutput() = runBlocking {
        val client = FakeClient()
        val disabled = AiEditPolisher(
            FakeSource(provider(isEnabled = false), listOf(model)), client,
        )
        assertEquals(
            AiEditPolishResult.Unavailable("no_provider"),
            disabled.polish(BUILTIN_POLISH_PRESETS.first(), "原文"),
        )
        assertEquals(0, client.calls)

        val longClient = FakeClient(
            listOf(AiStreamEvent.Delta("x".repeat(20_000)), AiStreamEvent.Done),
        )
        val polisher = AiEditPolisher(FakeSource(provider(), listOf(model)), longClient)
        assertEquals(
            AiEditPolishResult.Failed("response_limit"),
            polisher.polish(BUILTIN_POLISH_PRESETS.first(), "短"),
        )
    }

    @Test
    fun promptSelector_disabledProvider_invalidConfigWithoutCall() = runBlocking {
        val client = FakeClient()
        val selector = AiEditPromptSelector(
            FakeSource(provider(isEnabled = false), listOf(model)), client,
        )
        val result = selector.select("一段文本")
        assertTrue(result is PromptSelectionResult.Failed)
        assertEquals(
            PromptSelectionFailReason.INVALID_CONFIG,
            (result as PromptSelectionResult.Failed).reason,
        )
        assertEquals(0, client.calls)
    }

    @Test
    fun assistantRequest_totalCharsCapped() {
        val connection = AssistantConnection("https://model.example/v1", "chosen")
        val messages = listOf(AssistantMessage("user", "x".repeat(600_000)))
        assertThrows(AssistantFailure::class.java) {
            AssistantProtocol.request(connection, "y".repeat(600_000), messages)
        }
    }

    @Test
    fun markdownCode_linesCappedRemainderKept() {
        val source = (1..5000).joinToString("\n") { "line$it" }
        val blocks = AssistantMarkdownParser.parseCode(
            source, "text", AssistantMarkdownStyle(0, 0, 0),
        )
        val code = blocks.single() as AssistantMarkdownBlock.Code
        assertTrue(code.lines.size <= 4097)
        assertTrue(code.lines.last().text.text.contains("line5000"))
    }

    @Test
    fun layoutPatch_nestedCombineLeafBudget() {
        fun key(label: String) = LayoutKeyModel(
            stableId = label,
            label = label,
            widthWeight = 0.5,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text(label),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )
        val base = LayoutModel(
            layoutId = "test",
            name = "Test",
            rows = listOf(listOf(key("a"), key("b"))),
        )
        // 两层 combine 共 8*9=72 个叶子，超过整树 64 上限。
        val inner = (1..9).joinToString(",") { """{"kind":"text","value":"x"}""" }
        val outer = (1..8).joinToString(",") {
            """{"kind":"combine","actions":[$inner]}"""
        }
        val op = """{"type":"update_key","row":0,"column":0,""" +
            """"set":{"tap":{"kind":"combine","actions":[$outer]}}}"""
        val ops = JsonArray(listOf(Json.parseToJsonElement(op).jsonObject))
        assertThrows(IllegalArgumentException::class.java) {
            LayoutAssistantPatch.apply(base, ops)
        }
    }

    @Test
    fun historyArchive_evictedRecordAudioPruned() {
        val history = InMemoryAiEditHistoryStore()
        val cache = InMemoryAiEditAudioCache()
        val coordinator = AiEditRerunCoordinator(
            history,
            cache,
            AiEditPolisher(FakeSource(provider(), listOf(model)), FakeClient()),
        )
        val ids = (1..MAX_HISTORY_RECORDS + 1).map {
            coordinator.archive("文本$it", audio = byteArrayOf(1, 2, 3)).id
        }
        assertEquals(MAX_HISTORY_RECORDS, history.list().size)
        assertEquals(null, cache.read(ids.first()))
        assertTrue(cache.read(ids.last()) != null)
    }
}
