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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 语音指令编辑用例＋面板润色流程单测（D06）：假客户端，不碰真网络。 */
class AiEditUseCaseTest {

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

    private inner class FakeSource : AiDataSource {
        override suspend fun getInstructionById(id: String): AIInstruction? = null
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? = provider
        override suspend fun getProviderById(id: String): AIProvider? = provider
        override suspend fun getModelById(id: String): AIProviderModel? = model
        override suspend fun getModelsByProviderId(providerId: String): List<AIProviderModel> =
            listOf(model)
    }

    private class StubClient(val events: List<AiStreamEvent>) : AiChatClient {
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

    private val okEvents = listOf(AiStreamEvent.Delta("编辑后"), AiStreamEvent.Done)

    @Test
    fun editWithInstructionSelectionWins() = runBlocking {
        val useCase = AiEditUseCase(AiEditPolisher(FakeSource(), StubClient(okEvents)))
        val outcome = useCase.editWithInstruction("选区", "上次语音", "全文", "改正式一点")
        assertTrue(outcome is AiEditOutcome.Edited)
        assertEquals("编辑后", (outcome as AiEditOutcome.Edited).text)
        assertEquals(EditTarget.Selection("选区"), outcome.target)
    }

    @Test
    fun editWithInstructionFallsBackToLastAsr() = runBlocking {
        val useCase = AiEditUseCase(AiEditPolisher(FakeSource(), StubClient(okEvents)))
        val outcome = useCase.editWithInstruction(null, "上次语音", "全文", "改短")
        assertEquals(EditTarget.LastAsr("上次语音"), (outcome as AiEditOutcome.Edited).target)
    }

    @Test
    fun editWithInstructionNoTarget() = runBlocking {
        val useCase = AiEditUseCase(AiEditPolisher(FakeSource(), StubClient(okEvents)))
        assertEquals(
            AiEditOutcome.NoTarget,
            useCase.editWithInstruction(null, null, "", "改短"),
        )
    }

    @Test
    fun editWithInstructionFailureKeepsOriginal() = runBlocking {
        val client = StubClient(listOf(AiStreamEvent.Error(code = "http")))
        val useCase = AiEditUseCase(AiEditPolisher(FakeSource(), client))
        val outcome = useCase.editWithInstruction("选区", null, null, "改短")
        assertEquals(AiEditOutcome.Failed("http"), outcome)
    }

    @Test
    fun panelFlowPolishSuccessWaitsForCommit() = runBlocking {
        val flow = AiEditPanelFlow(AiEditPolisher(FakeSource(), StubClient(okEvents)))
        val session = AiEditSession.forRecognized("原文")
            .selectPreset(DEFAULT_POLISH_PRESET_ID)
        val next = flow.polishSelected(session, BUILTIN_POLISH_PRESETS)
        assertEquals(AiEditPhase.Polishing, next.phase)
        assertEquals("编辑后", next.polishedText)
        assertEquals("编辑后", next.textToCommit())
        assertEquals(AiEditPhase.Done, next.applied().phase)
    }

    @Test
    fun panelFlowSkipPolishDoesNotCallClient() = runBlocking {
        val client = StubClient(okEvents)
        val flow = AiEditPanelFlow(AiEditPolisher(FakeSource(), client))
        val session = AiEditSession.forRecognized("原文").selectPreset(SKIP_POLISH_ID)
        val next = flow.polishSelected(session, BUILTIN_POLISH_PRESETS)
        assertEquals(AiEditPhase.Polishing, next.phase)
        assertEquals("原文", next.textToCommit())
        assertEquals(0, client.calls)
    }

    @Test
    fun panelFlowFailureMarksFailed() = runBlocking {
        val flow = AiEditPanelFlow(
            AiEditPolisher(FakeSource(), StubClient(listOf(AiStreamEvent.Error(code = "http")))),
        )
        val session = AiEditSession.forRecognized("原文")
            .selectPreset(DEFAULT_POLISH_PRESET_ID)
        val next = flow.polishSelected(session, BUILTIN_POLISH_PRESETS)
        assertEquals(AiEditPhase.Failed, next.phase)
        assertEquals("http", next.errorCode)
        assertEquals("原文", next.textToCommit())
    }

    @Test
    fun panelFlowIgnoresNonEditingSession() = runBlocking {
        val client = StubClient(okEvents)
        val flow = AiEditPanelFlow(AiEditPolisher(FakeSource(), client))
        val idle = AiEditSession("原文")
        assertEquals(idle, flow.polishSelected(idle, BUILTIN_POLISH_PRESETS))
        assertEquals(0, client.calls)
    }
}
