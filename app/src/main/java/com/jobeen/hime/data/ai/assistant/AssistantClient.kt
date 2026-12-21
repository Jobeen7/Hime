/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import com.jobeen.hime.base.net.BoundedRead
import com.jobeen.hime.base.net.BodyTooLargeException
import com.jobeen.hime.base.net.ByteBudget
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.net.LineTooLongException
import com.jobeen.hime.data.ai.SseParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 对话的一条消息（role：user／assistant；system 只在请求里拼）。 */
data class AssistantMessage(val role: String, val text: String)

/** 已关闭或被取代的请求永远不能再发布提案、也不能再应用它。 */
class AssistantRequestGate {
    private val serial = java.util.concurrent.atomic.AtomicLong()
    private val closed = java.util.concurrent.atomic.AtomicBoolean()
    fun begin(): Long {
        check(!closed.get())
        return serial.incrementAndGet()
    }
    fun current(ticket: Long) = !closed.get() && serial.get() == ticket
    fun invalidate() {
        serial.incrementAndGet()
    }
    fun close() {
        closed.set(true)
        invalidate()
    }
}

/** 助手请求失败：reason 是稳定码（面板据此映射文案），displayText 只放已完成的非结构化正文，绝不是可应用的回复或提案。 */
class AssistantFailure(
    val reason: String,
    val status: Int? = null,
    val displayText: String? = null,
) : Exception(reason)

/**
 * 助手流式客户端（来源：配置助手移植 S1）。
 *
 * 去重：传输只用 Hime 已有的 OkHttp（与 F12 的 OkHttpAiChatClient
 * 同一栈），不另起 HTTP 栈；协议解析在 [AssistantProtocol]／
 * [AssistantStreamDecoder]（与 AiChatClient 同一客户端层）。
 * 与 F12 客户端的分工：F12 的 AiChatClient 只走 OpenAI Chat、返回
 * 自由文本；这里走 chat／responses／anthropic 三协议、返回经严格
 * 校验的 JSON 回复（message／read／operations 三态），是另一份
 * 契约，不是同一件事的两套实现。
 *
 * 安全：请求前与每段增量后都复核 [authorized]——连接被换、密钥
 * 被清、主机授权被撤时立刻停；密钥只进 Authorization 头，不进
 * 提示词、不进日志。
 */
class AssistantClient(
    // w5-http G2-D8：走工厂 noRedirects 预设（密钥只发初始端点，不跟随重定向）。
    private val okHttp: OkHttpClient = HttpClientFactory.noRedirects().build(),
    private val secret: () -> String?,
    private val authorized: (AssistantConnection) -> Boolean,
) {
    /**
     * 一次助手请求：流式读完，返回经严格校验的 JSON 回复
     * （message／read／operations 三态，见 [AssistantProtocol.reply]）。
     * 每解出一段新文本即调一次 [onDelta]（面板用它推流式预览），
     * 授权在每段后复核——连接被换、密钥被清、主机授权被撤时立刻停。
     */
    suspend fun complete(
        connection: AssistantConnection,
        system: String,
        messages: List<AssistantMessage>,
        onDelta: suspend (String) -> Unit,
    ): JsonObject = try {
        withTimeout(180_000) {
            val destination = AssistantProtocol.endpoint(connection)
            if (!authorized(connection)) throw AssistantFailure("connection_changed")
            val key = secret()?.takeIf { it.isNotBlank() } ?: throw AssistantFailure("key")
            // 读密钥后复核授权：保存新连接时先吊销 revision 再
            // 写新密钥，若密钥轮换恰插在上面两步之间，这里读到
            // 的是新密钥而 destination 还是旧端点——复核不过即
            // 停，绝不把新密钥发给旧端点。复核通过后密钥与
            // 端点都已固定，后续保存改不了本请求。
            if (!authorized(connection)) throw AssistantFailure("connection_changed")
            val body = AssistantProtocol.request(connection, system, messages).toString()
            val request = Request.Builder()
                .url(destination)
                .header("Accept", "text/event-stream")
                .header("Content-Type", "application/json")
                .header(
                    if (connection.protocol == "anthropic") "x-api-key" else "Authorization",
                    if (connection.protocol == "anthropic") key else "Bearer $key",
                )
                .apply {
                    if (connection.protocol == "anthropic") header("anthropic-version", "2023-06-01")
                }
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            val client = okHttp.newBuilder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
            val call = client.newCall(request)
            currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            val decoder = AssistantStreamDecoder(connection.protocol)
            try {
                val response = call.execute()
                response.use { resp ->
                    if (!resp.isSuccessful) throw AssistantFailure("http", resp.code)
                    // w5-http G4-P2-1：有界行读（单行 1 MiB）＋总量记账（32 MiB）；
                    // 解码器另有 MAX_RESPONSE 512 KiB 封顶，这里补它上游的原始流无界部分。
                    val reader = resp.body?.charStream()?.buffered()
                        ?: throw AssistantFailure("response_incomplete")
                    val total = ByteBudget(BoundedRead.MAX_SSE_TOTAL_BYTES)
                    fun nextLine(): String? {
                        val line = try {
                            BoundedRead.readBoundedLine(reader) ?: return null
                        } catch (e: LineTooLongException) {
                            throw AssistantFailure("response_limit")
                        }
                        try {
                            total.add(line)
                            total.addBytes(1)
                        } catch (_: BodyTooLargeException) {
                            throw AssistantFailure("response_limit")
                        }
                        return line
                    }
                    val streaming = resp.header("Content-Type")?.contains("text/event-stream") == true
                    if (!streaming) {
                        // 非流式 JSON 整包：逐行喂给解码器的 body 缓冲。
                        while (currentCoroutineContext().isActive) {
                            val line = nextLine() ?: break
                            decoder.accept("line", line)
                        }
                        currentCoroutineContext().ensureActive()
                        return@withTimeout AssistantProtocol.reply(decoder.finish())
                    }
                    var event = "message"
                    val data = StringBuilder()
                    var hasData = false
                    val eventBudget = ByteBudget(BoundedRead.MAX_SSE_EVENT_BYTES)
                    suspend fun dispatch() {
                        if (!hasData) return
                        decoder.accept(event, data.toString())
                        if (!authorized(connection)) throw AssistantFailure("connection_changed")
                        onDelta(AssistantProtocol.messagePreview(decoder.text))
                        if (!authorized(connection)) throw AssistantFailure("connection_changed")
                        event = "message"
                        data.setLength(0)
                        hasData = false
                        eventBudget.reset()
                    }
                    while (currentCoroutineContext().isActive) {
                        val line = try {
                            nextLine() ?: break
                        } catch (e: IOException) {
                            throw AssistantFailure("network")
                        }
                        if (line.isEmpty()) {
                            dispatch()
                            if (decoder.completed) {
                                return@withTimeout AssistantProtocol.reply(decoder.text)
                            }
                            continue
                        }
                        val dataLine = SseParser.sseData(line)
                        when {
                            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                            dataLine != null -> {
                                // 单事件 data 跨行累积上限 32 MiB，超限即 response_limit。
                                try {
                                    if (hasData) eventBudget.addBytes(1)
                                    eventBudget.add(dataLine)
                                } catch (_: BodyTooLargeException) {
                                    throw AssistantFailure("response_limit")
                                }
                                if (hasData) data.append('\n')
                                data.append(dataLine)
                                hasData = true
                            }
                            // 其余 SSE 行（id:／retry:／注释）忽略。
                        }
                    }
                    // 流在完成事件前断了：按未完成处理，不把半截当回复。
                    currentCoroutineContext().ensureActive()
                    dispatch()
                    if (!decoder.completed) throw AssistantFailure("response_incomplete")
                    AssistantProtocol.reply(decoder.text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AssistantFailure) {
                throw e
            } catch (e: IOException) {
                if (currentCoroutineContext().isActive) throw AssistantFailure("network") else throw e
            }
        }
    } catch (timeout: TimeoutCancellationException) {
        throw AssistantFailure("timeout")
    }
}
