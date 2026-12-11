// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.base.speech.VoiceAiCaller
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * E10 F12 接线单测：默认模式取 F12 注册表（码 ai;、默认问答），
 * 当前模式恒 null（F12 无驻留模式态）；调用器走引擎选择结果，
 * 超时、失败口径、无引擎均有覆盖。
 */
class VoiceAiEngineChainTest {

    private class FakeEngine(
        private val result: EngineResult,
        private val delayMs: Long = 0,
    ) : AssistantEngine {
        override val kind: EngineKind = EngineKind.BYOK_CLOUD
        var calls = 0
        var lastSystemPrompt: String? = null
        var lastUserText: String? = null
        override suspend fun availability(): EngineAvailability =
            EngineAvailability.Available
        override suspend fun complete(systemPrompt: String, userText: String): EngineResult {
            calls++
            lastSystemPrompt = systemPrompt
            lastUserText = userText
            if (delayMs > 0) delay(delayMs)
            return result
        }
    }

    private fun callerFor(engine: AssistantEngine?): VoiceAiCaller =
        VoiceAiEngineChain.VoiceAiEngineCaller(selectEngine = { engine })

    // ---- 模式源 ----

    @Test
    fun defaultMode_isF12DefaultMode() {
        val f12 = AssistantModes.byId(AssistantModes.DEFAULT_MODE_ID)!!
        val mode = VoiceAiEngineChain.defaultMode()
        assertEquals("ai;", mode.code)
        assertEquals(f12.displayName, mode.name)
        assertEquals(f12.systemPrompt, mode.systemPrompt)
    }

    @Test
    fun modes_currentIsAlwaysNull() {
        // F12 无驻留模式态：默认档恒只上屏，始终发档落到默认模式。
        assertNull(VoiceAiEngineChain.modes().currentMode())
    }

    @Test
    fun modes_defaultIsF12DefaultMode() {
        assertEquals(
            VoiceAiEngineChain.defaultMode(),
            VoiceAiEngineChain.modes().defaultMode(),
        )
    }

    @Test
    fun allModes_eleven() {
        assertEquals(11, AssistantModes.ALL.size)
    }

    // ---- 调用器 ----

    @Test
    fun caller_success_passesPromptAndTextThrough() = runBlocking {
        val engine = FakeEngine(EngineResult.Ok("处理结果"))
        val caller = callerFor(engine)
        val result = caller.chat("先纠错。\n\n提示词", "你好世界", 20_000)
        assertEquals(Result.success("处理结果"), result)
        assertEquals(1, engine.calls)
        assertEquals("先纠错。\n\n提示词", engine.lastSystemPrompt)
        assertEquals("你好世界", engine.lastUserText)
    }

    @Test
    fun caller_success_emptyResult_passesThrough() = runBlocking {
        val engine = FakeEngine(EngineResult.Ok(""))
        val result = callerFor(engine).chat("提示词", "你好", 20_000)
        assertEquals(Result.success(""), result)
    }

    @Test
    fun caller_engineFail_reportsCodeAndMessage() = runBlocking {
        val engine = FakeEngine(EngineResult.Fail("http", "接口返回 500"))
        val result = callerFor(engine).chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(message.contains("http"))
        assertTrue(message.contains("接口返回 500"))
    }

    @Test
    fun caller_engineFailWithoutMessage_reportsCodeOnly() = runBlocking {
        val engine = FakeEngine(EngineResult.Fail("no_provider"))
        val result = callerFor(engine).chat("提示词", "你好", 20_000)
        assertEquals("AI 请求失败（no_provider）", result.exceptionOrNull()?.message)
    }

    @Test
    fun caller_noEngine_returnsNotConfigured() = runBlocking {
        var selected = false
        val caller = VoiceAiEngineChain.VoiceAiEngineCaller(selectEngine = {
            selected = true
            null
        })
        val result = caller.chat("提示词", "你好", 20_000)
        assertTrue(selected)
        assertEquals("AI 未配置", result.exceptionOrNull()?.message)
    }

    @Test
    fun caller_engineThrows_returnsFailure() = runBlocking {
        val throwing = object : AssistantEngine {
            override val kind: EngineKind = EngineKind.BYOK_CLOUD
            override suspend fun availability(): EngineAvailability =
                EngineAvailability.Available
            override suspend fun complete(systemPrompt: String, userText: String): EngineResult =
                throw IllegalStateException("socket closed")
        }
        val result = callerFor(throwing).chat("提示词", "你好", 20_000)
        assertTrue(result.isFailure)
        assertEquals("socket closed", result.exceptionOrNull()?.message)
    }

    @Test
    fun caller_engineCancellation_propagatesInsteadOfFailure() = runBlocking {
        val engine = object : AssistantEngine {
            override val kind: EngineKind = EngineKind.BYOK_CLOUD
            override suspend fun availability(): EngineAvailability =
                EngineAvailability.Available
            override suspend fun complete(
                systemPrompt: String, userText: String,
            ): EngineResult = throw CancellationException("cancelled")
        }
        assertThrows(CancellationException::class.java) {
            kotlinx.coroutines.runBlocking { callerFor(engine).chat("提示", "你好", 20_000) }
        }
        Unit
    }

    @Test
    fun caller_slowEngine_timesOut() = runBlocking {
        val engine = FakeEngine(EngineResult.Ok("太晚了"), delayMs = 2_000)
        val result = callerFor(engine).chat("提示词", "你好", 50)
        assertTrue(result.isFailure)
        assertEquals("AI 请求超时", result.exceptionOrNull()?.message)
    }
}
