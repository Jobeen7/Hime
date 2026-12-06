/* SPDX-License-Identifier: LGPL-2.1-or-later */
package com.jobeen.hime.data.ai.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

/**
 * 助手流式客户端测试（来源：配置助手移植 S1）。
 *
 * Hime 适配：来源用 MockWebServer＋TLS；Hime 不新增依赖，故用
 * OkHttp 自带的拦截器返回写死的 SSE／JSON 响应（同一 OkHttp
 * 栈，不碰真实网络）。端点仍是 https——拦截器在 TLS 之前短路，
 * 不需要真证书。
 */
class AssistantClientTest {
    private fun sse(protocol: String, text: String, finish: Boolean = true): String {
        val event = when (protocol) {
            "chat" -> buildJsonObject {
                put("choices", buildJsonArray {
                    add(buildJsonObject { put("delta", buildJsonObject { put("content", text) }) })
                })
            }
            "responses" -> buildJsonObject { put("type", "response.output_text.delta"); put("delta", text) }
            else -> buildJsonObject {
                put("type", "content_block_delta")
                put("delta", buildJsonObject { put("type", "text_delta"); put("text", text) })
            }
        }
        val end = when (protocol) {
            "chat" -> "[DONE]"
            "responses" -> "{\"type\":\"response.completed\",\"response\":{\"status\":\"completed\"}}"
            else -> "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"end_turn\"}}\n\ndata: {\"type\":\"message_stop\"}"
        }
        return "data: " + event + "\n\n" + if (finish) "data: " + end + "\n\n" else ""
    }

    /** 拦截器假服务端：按队列返回响应体，并记下请求头。 */
    private class FakeServer(vararg bodies: Triple<Int, String, String>) {
        private val queue = ArrayDeque(bodies.toList())
        val seenAuthorization = mutableListOf<String?>()
        val seenApiKey = mutableListOf<String?>()
        val seenAnthropicVersion = mutableListOf<String?>()
        val client: OkHttpClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val request = chain.request()
                seenAuthorization += request.header("Authorization")
                seenApiKey += request.header("x-api-key")
                seenAnthropicVersion += request.header("anthropic-version")
                val (code, contentType, body) = queue.removeFirst()
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Error")
                    .header("Content-Type", contentType)
                    .body(body.toResponseBody(contentType.toMediaType()))
                    .build()
            }
            .build()
    }

    private fun sseBody(body: String) = Triple(200, "text/event-stream", body)
    private fun jsonBody(body: String) = Triple(200, "application/json", body)

    @Test fun threeProtocolsStreamAndInjectOnlyTheNativeCredential() = runBlocking {
        for (protocol in AssistantProtocol.protocols) {
            val server = FakeServer(sseBody(sse(protocol, "{\"message\":\"hello\",\"operations\":[]}")))
            val partial = mutableListOf<String>()
            val response = withTimeout(10_000) {
                AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
                    AssistantConnection("https://model.example/v1", "fixture-model", protocol),
                    "contract", listOf(AssistantMessage("user", "request")),
                ) { partial += it }
            }
            assertEquals("hello", response.getValue("message").jsonPrimitive.content)
            assertTrue(partial.isNotEmpty())
            if (protocol == "anthropic") {
                assertEquals(listOf("fixture-secret"), server.seenApiKey)
                assertEquals(listOf("2023-06-01"), server.seenAnthropicVersion)
                assertEquals(listOf(null), server.seenAuthorization)
            } else {
                assertEquals(listOf("Bearer fixture-secret"), server.seenAuthorization)
                assertEquals(listOf(null), server.seenApiKey)
            }
        }
    }

    @Test fun httpErrorsMapToAssistantFailuresAndMissingKeyNeverSends() = runBlocking {
        val server = FakeServer(Triple(401, "text/event-stream", "unauthorized"))
        val error = runCatching {
            AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(error is AssistantFailure)
        assertEquals("http", (error as AssistantFailure).reason)
        assertEquals(401, error.status)

        val noKey = runCatching {
            AssistantClient(server.client, { null }, { true }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(noKey is AssistantFailure)
        assertEquals("key", (noKey as AssistantFailure).reason)
        // 密钥缺失时不发请求：拦截器只见到上面那一次 401。
        assertEquals(1, server.seenAuthorization.size)
    }

    @Test fun unauthorizedConnectionIsRefusedBeforeSending() = runBlocking {
        val server = FakeServer(sseBody(sse("chat", "{\"message\":\"hello\"}")))
        val error = runCatching {
            AssistantClient(server.client, { "fixture-secret" }, { false }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(error is AssistantFailure)
        assertEquals("connection_changed", (error as AssistantFailure).reason)
        assertTrue(server.seenAuthorization.isEmpty())
    }

    @Test fun nonStreamingJsonBodyIsAcceptedOnlyWhenComplete() = runBlocking {
        val body = "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"{\\\"message\\\":\\\"hello\\\"}\"}}]}"
        val server = FakeServer(jsonBody(body))
        val response = AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
            AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
            "contract", listOf(AssistantMessage("user", "request")),
        ) {}
        assertEquals("hello", response.getValue("message").jsonPrimitive.content)
    }

    @Test fun interruptedStreamIsRejectedNotTreatedAsReply() = runBlocking {
        val server = FakeServer(sseBody(sse("chat", "{\"message\":\"hello\"}", finish = false)))
        val error = runCatching {
            AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(error is AssistantFailure)
        assertEquals("response_incomplete", (error as AssistantFailure).reason)
    }

    @Test fun overlongSseLineFailsWithResponseLimit() = runBlocking {
        val body = "data: " + "x".repeat(2 * 1024 * 1024) + "\n\n"
        val server = FakeServer(sseBody(body))
        val error = runCatching {
            AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(error is AssistantFailure)
        assertEquals("response_limit", (error as AssistantFailure).reason)
    }

    @Test fun overlongNonStreamingLineFailsWithResponseLimit() = runBlocking {
        val body = "{\"choices\":[{\"message\":{\"content\":\"" + "x".repeat(2 * 1024 * 1024) + "\"}}]}"
        val server = FakeServer(jsonBody(body))
        val error = runCatching {
            AssistantClient(server.client, { "fixture-secret" }, { true }).complete(
                AssistantConnection("https://model.example/v1", "fixture-model", "chat"),
                "contract", listOf(AssistantMessage("user", "request")),
            ) {}
        }.exceptionOrNull()
        assertTrue(error is AssistantFailure)
        assertEquals("response_limit", (error as AssistantFailure).reason)
    }
}
