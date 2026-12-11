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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 历史缓存音频重跑单测（D06）：假识别器＋假客户端，不碰真网络与真识别。 */
class AiEditHistoryTest {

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

    private inner class FakeSource(val hasProvider: Boolean = true) : AiDataSource {
        override suspend fun getInstructionById(id: String): AIInstruction? = null
        override suspend fun getSystemPromptById(id: String): AISystemPrompt? = null
        override suspend fun getUserPromptById(id: String): AIUserPrompt? = null
        override suspend fun getDefaultProvider(): AIProvider? = if (hasProvider) provider else null
        override suspend fun getProviderById(id: String): AIProvider? = provider
        override suspend fun getModelById(id: String): AIProviderModel? = model
        override suspend fun getModelsByProviderId(providerId: String): List<AIProviderModel> =
            listOf(model)
    }

    private class StubClient : AiChatClient {
        override fun stream(
            provider: AIProvider,
            modelId: String,
            messages: List<AiChatMessage>,
        ): Flow<AiStreamEvent> =
            flowOf(AiStreamEvent.Delta("润色后"), AiStreamEvent.Done)
    }

    private fun coordinator(
        history: AiEditHistoryStore = InMemoryAiEditHistoryStore(),
        audioCache: AiEditAudioCache = InMemoryAiEditAudioCache(),
        recognizer: PcmRecognizer? = null,
        hasProvider: Boolean = true,
    ): AiEditRerunCoordinator = AiEditRerunCoordinator(
        history = history,
        audioCache = audioCache,
        polisher = AiEditPolisher(FakeSource(hasProvider), StubClient()),
        recognizer = recognizer,
    )

    @Test
    fun archiveAndRepolish() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val coordinator = coordinator(history = history)
        val record = coordinator.archive("你好世界", audio = ByteArray(1280) { 1 })
        assertTrue(record.hasAudio)
        assertEquals("你好世界", record.text)
        val result = coordinator.repolish(record.id)
        assertTrue(result is AiEditRerunResult.Success)
        val updated = (result as AiEditRerunResult.Success).record
        assertEquals("润色后", updated.text)
        assertTrue(updated.aiPolished)
        assertEquals("润色后", history.get(record.id)?.text)
    }

    @Test
    fun repolishMissingRecordFails() = runBlocking {
        val result = coordinator().repolish("no-such-id")
        assertEquals(AiEditRerunResult.Failed("record_missing"), result)
    }

    @Test
    fun repolishWithoutProviderFailsAndKeepsRecord() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val coordinator = coordinator(history = history, hasProvider = false)
        val record = coordinator.archive("原文")
        val result = coordinator.repolish(record.id)
        assertEquals(AiEditRerunResult.Failed("no_provider"), result)
        assertEquals("原文", history.get(record.id)?.text)
    }

    @Test
    fun reRecognizeWithFakeRecognizer() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val recognizer = PcmRecognizer { "重新识别文本" }
        val coordinator = coordinator(history = history, recognizer = recognizer)
        val record = coordinator.archive("旧识别", audio = ByteArray(1280) { 2 })
        val result = coordinator.reRecognize(record.id)
        assertTrue(result is AiEditRerunResult.Success)
        val updated = (result as AiEditRerunResult.Success).record
        assertEquals("重新识别文本", updated.rawText)
        assertEquals("润色后", updated.text)
    }

    @Test
    fun reRecognizeWithoutRecognizerReportsUnavailable() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val coordinator = coordinator(history = history, recognizer = null)
        val record = coordinator.archive("旧识别", audio = ByteArray(1280) { 2 })
        assertEquals(
            AiEditRerunResult.Failed("recognizer_unavailable"),
            coordinator.reRecognize(record.id),
        )
    }

    @Test
    fun reRecognizeWithoutAudioReportsUnavailable() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val recognizer = PcmRecognizer { "重新识别文本" }
        val coordinator = coordinator(history = history, recognizer = recognizer)
        val record = coordinator.archive("旧识别", audio = null)
        assertEquals(
            AiEditRerunResult.Failed("audio_unavailable"),
            coordinator.reRecognize(record.id),
        )
    }

    @Test
    fun reRecognizeFailureKeepsRecord() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val recognizer = PcmRecognizer { null }
        val coordinator = coordinator(history = history, recognizer = recognizer)
        val record = coordinator.archive("旧识别", audio = ByteArray(1280) { 2 })
        assertEquals(
            AiEditRerunResult.Failed("recognize_failed"),
            coordinator.reRecognize(record.id),
        )
        assertEquals("旧识别", history.get(record.id)?.rawText)
    }

    @Test
    fun reRecognizeCancellationPropagatesAndKeepsRecord() = runBlocking {
        val history = InMemoryAiEditHistoryStore()
        val recognizer = PcmRecognizer { throw CancellationException("cancelled") }
        val coordinator = coordinator(history = history, recognizer = recognizer)
        val record = coordinator.archive("旧识别", audio = ByteArray(1280) { 2 })
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { coordinator.reRecognize(record.id) }
        }
        assertEquals("旧识别", history.get(record.id)?.rawText)
    }

    @Test
    fun fileAudioCacheRoundTripAndOversizeRejected() {
        val dir = Files.createTempDirectory("ai-edit-audio").toFile()
        try {
            val cache = FileAiEditAudioCache(dir)
            assertTrue(cache.save("a", ByteArray(1280) { 7 }))
            assertEquals(1280, cache.read("a")?.size)
            assertNull(cache.read("missing"))
            assertTrue(!cache.save("big", ByteArray(MAX_HISTORY_AUDIO_BYTES + 1)))
            assertNull(cache.read("big"))
            cache.delete("a")
            assertNull(cache.read("a"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun jsonFileHistoryStoreRoundTripAndCap() {
        val dir = Files.createTempDirectory("ai-edit-history").toFile()
        try {
            val store = JsonFileAiEditHistoryStore(dir)
            assertEquals(emptyList<AiEditHistoryRecord>(), store.list())
            repeat(MAX_HISTORY_RECORDS + 5) { i ->
                store.save(
                    AiEditHistoryRecord(
                        id = "r$i",
                        createdMs = i.toLong(),
                        rawText = "原文$i",
                        text = "原文$i",
                    ),
                )
            }
            val listed = store.list()
            assertEquals(MAX_HISTORY_RECORDS, listed.size)
            assertEquals("r${MAX_HISTORY_RECORDS + 4}", listed.first().id)
            assertTrue(File(dir, "ai_edit_history.json").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }
}
