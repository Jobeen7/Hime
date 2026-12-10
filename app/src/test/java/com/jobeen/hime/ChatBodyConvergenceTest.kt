// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.ai.AiChatMessage
import com.jobeen.hime.data.ai.buildChatRequest
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.merge.AiRealClient
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 守门测试（D 批 VA-M3）：两套 Chat Completions 请求体共用
 * [com.jobeen.hime.data.ai.buildChatCompletionsBody] 后，同一逻辑
 * 请求在两路解析出的 JSON 必须相等；自定义参数改不了关键字段；
 * 非流式分支形状不变。任一路悄悄改字段即红。
 */
class ChatBodyConvergenceTest {

    private val json = JsonUtil.lenient

    private fun parse(body: String): JsonObject = json.parseToJsonElement(body).jsonObject

    private fun provider(
        maxOutputTokens: Int = 128,
        temperature: Double? = null,
        customParametersJSON: String? = null,
    ) = AIProvider(
        id = "p1",
        name = "DeepSeek",
        baseURL = "https://api.deepseek.com",
        apiPath = "v1",
        apiToken = "sk-test",
        requestTimeout = 5.0,
        contextWindow = 64000,
        maxOutputTokens = maxOutputTokens,
        temperature = temperature,
        customParametersJSON = customParametersJSON,
    )

    @Test
    fun sameLogicalRequest_parsedBodiesEqual() {
        val realBody = AiRealClient.buildChatBody("hello", 128, model = "m1", systemPrompt = "sys")
        val chatBody = buildChatRequest(
            provider(),
            "m1",
            listOf(AiChatMessage("system", "sys"), AiChatMessage("user", "hello")),
        ).bodyJson
        assertEquals(parse(realBody), parse(chatBody))
    }

    @Test
    fun nonStreaming_shapeUnchanged() {
        val body = parse(AiRealClient.buildNonStreamingChatBody("hello", 1800, model = "m1"))
        assertEquals(false, body["stream"]!!.jsonPrimitive.boolean)
        assertEquals(0.2, body["temperature"]!!.jsonPrimitive.double, 0.0)
        assertEquals(1800, body["max_tokens"]!!.jsonPrimitive.int)
        assertFalse(body.containsKey("stream_options"))
    }

    @Test
    fun customParameters_cannotOverrideReservedKeys() {
        val built = buildChatRequest(
            provider(customParametersJSON = """{"top_p":0.9,"model":"forged","stream":false}"""),
            "m1",
            listOf(AiChatMessage("user", "hi")),
        )
        val body = parse(built.bodyJson)
        assertEquals(0.9, body["top_p"]!!.jsonPrimitive.double, 0.0)
        assertEquals("m1", body["model"]!!.jsonPrimitive.content)
        assertEquals(true, body["stream"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun chatRequest_omitsMaxTokensWhenZero() {
        val built = buildChatRequest(provider(maxOutputTokens = 0), "m1", emptyList())
        assertFalse(parse(built.bodyJson).containsKey("max_tokens"))
    }
}
