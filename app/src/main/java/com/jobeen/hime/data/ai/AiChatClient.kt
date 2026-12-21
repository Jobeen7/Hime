// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.base.net.BoundedRead
import com.jobeen.hime.base.net.CleartextPrefs
import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost
import com.jobeen.hime.base.net.BodyTooLargeException
import com.jobeen.hime.base.net.ByteBudget
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.net.LineTooLongException
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.database.AIProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Chat Completions 的一条消息（role：system／user／assistant）。 */
data class AiChatMessage(val role: String, val content: String)

/** 流式事件。`Error.code` 供 UI 映射文案：`missing_token`／`http`／`network`；`messageRes` 非空时 UI 优先用它解析文案（L-44）。 */
sealed interface AiStreamEvent {
    data class Delta(val text: String) : AiStreamEvent
    data class Usage(val promptTokens: Int, val completionTokens: Int, val totalTokens: Int) : AiStreamEvent
    data object Done : AiStreamEvent
    data class Error(
        val message: String = "",
        val code: String = "network",
        @androidx.annotation.StringRes val messageRes: Int? = null,
    ) : AiStreamEvent
}

/**
 * OpenAI 兼容 Chat Completions 流式客户端（WO52 9.1）。
 *
 * 请求（单子原文）：`baseURL`＋`apiPath` 追加 `chat`／`completions`；
 * 请求头 `Content-Type: application/json` 与 `Authorization: Bearer <apiToken>`；
 * body：`model`、`messages: [{role, content}]`、`stream: true`、
 * `stream_options: {include_usage: true}`，另有 maxOutputTokens／温度
 * 等可选字段（只在 provider 设了值时发）。
 *
 * 走现有 OkHttp 4.12.1，不新增网络库。`buildRequest` 与 [SseParser] 是
 * 纯函数，可主机单测；只有 [OkHttpAiChatClient] 碰网络。
 */
interface AiChatClient {
    fun stream(provider: AIProvider, modelId: String, messages: List<AiChatMessage>): Flow<AiStreamEvent>
}

/** [AiChatClient.stream] 的纯请求构造结果（不发请求，可单测）。 */
data class BuiltChatRequest(val url: String, val authorization: String, val bodyJson: String)

/**
 * C-L-15：baseURL 准入——https 一律放行；http 只放行局域网
 * （A-29 口径：localhost／127.0.0.1／::1、10.*、192.168.*、
 * 172.16–31.*），其余 scheme／无 scheme／公网 http 一律拒绝。
 * 保存时（AiSettingsScreen）与拼 URL 前（[buildChatRequest]）
 * 各校验一次。
 */
fun isAllowedBaseUrl(raw: String, cleartextAllowed: Boolean = false): Boolean {
    val uri = runCatching { java.net.URI(raw.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme == "https") return true
    if (scheme != "http") return false
    val host = uri.host?.lowercase() ?: return false
    // 回环不离开本机，不受明文总开关约束；局域网 http 带 Bearer
    // 明文，必须走 CleartextPrefs 总开关 opt-in（C-2，复测）。
    if (host == "localhost" || host == "127.0.0.1" || host == "::1") return true
    if (!cleartextAllowed) return false
    val parts = host.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it < 0 || it > 255 }) return false
    return when {
        octets[0] == 10 -> true
        octets[0] == 192 && octets[1] == 168 -> true
        octets[0] == 172 && octets[1] in 16..31 -> true
        else -> false
    }
}

/**
 * Chat Completions 请求体共用构造器（D 批 VA-M3）：[AiRealClient] 的
 * 手拼 StringBuilder 与 [buildChatRequest] 的 JsonObject 两套拼法收
 * 敛到这一份，另一份只转调。字段与旧两路逐字段一致：
 * customParameters 先合入、其余关键字段后写（自定义参数改不了
 * model／messages／stream 等）；model 空白时不发；非流式发
 * `stream: false` + `temperature: 0.2`、无 `stream_options`；流式发
 * `stream: true` + `stream_options.include_usage: true`；
 * max_tokens 只在非空时发；reasoning_effort 只在白名单内发；
 * enable_thinking 非空即发。键序沿用旧 AiRealClient 顺序
 * （model → messages → stream → max_tokens → 其余可选字段），
 * 解析后语义与旧两路完全相同；字节层面旧 AiRealClient 的精确断言
 * （AiPayloadEscapeTest）继续守护。
 */
fun buildChatCompletionsBody(
    model: String,
    messages: List<AiChatMessage>,
    streaming: Boolean,
    maxTokens: Int?,
    nonStreamingTemperature: Double? = null,
    temperature: Double? = null,
    presencePenalty: Double? = null,
    frequencyPenalty: Double? = null,
    reasoningEffort: String = "",
    validReasoningEfforts: Set<String> = emptySet(),
    enableThinking: Boolean? = null,
    customParameters: JsonObject? = null,
): String {
    val body = buildJsonObject {
        customParameters?.forEach { (k, v) -> put(k, v) }
        if (model.isNotBlank()) put("model", model)
        putJsonArray("messages") {
            for (m in messages) {
                add(buildJsonObject { put("role", m.role); put("content", m.content) })
            }
        }
        if (streaming) {
            put("stream", true)
            putJsonObject("stream_options") { put("include_usage", true) }
        } else {
            put("stream", false)
            nonStreamingTemperature?.let { put("temperature", it) }
        }
        maxTokens?.let { put("max_tokens", it) }
        temperature?.let { put("temperature", it) }
        presencePenalty?.let { put("presence_penalty", it) }
        frequencyPenalty?.let { put("frequency_penalty", it) }
        if (reasoningEffort in validReasoningEfforts) put("reasoning_effort", reasoningEffort)
        enableThinking?.let { put("enable_thinking", it) }
    }
    return Json.encodeToString(JsonObject.serializer(), body)
}

/** 拼 Chat Completions 请求：URL、Bearer 头、body JSON。 */
fun buildChatRequest(provider: AIProvider, modelId: String, messages: List<AiChatMessage>): BuiltChatRequest {
    // C-L-15：拼 URL 前同样校验（备份还原的老配置也可能带公网 http）。
    // 纯构造只查形态；明文总开关在发送点（OkHttpAiChatClient /
    // AiHttp.validateTransport）执行，构造本身不发请求。
    require(isAllowedBaseUrl(provider.baseURL, cleartextAllowed = true)) {
        "仅支持 https 或局域网 http"
    }
    val base = provider.baseURL.trimEnd('/')
    val path = provider.apiPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
    val url = "$base$path/chat/completions"
    // customParametersJSON 先合入，再写死 model/messages/stream 等
    // 关键字段——自定义参数改不了这几个（防把 stream 关掉）。
    val customParameters = provider.customParametersJSON?.takeIf { it.isNotBlank() }?.let { raw ->
        runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
    }
    val bodyJson = buildChatCompletionsBody(
        model = modelId,
        messages = messages,
        streaming = true,
        maxTokens = provider.maxOutputTokens.takeIf { it > 0 },
        temperature = provider.temperature,
        presencePenalty = provider.presencePenalty,
        frequencyPenalty = provider.frequencyPenalty,
        customParameters = customParameters,
    )
    return BuiltChatRequest(
        url = url,
        authorization = "Bearer ${provider.apiToken}",
        bodyJson = bodyJson,
    )
}

/**
 * SSE 行解析器（纯函数，可单测）：每次喂一行，返回事件或 null。
 * 处理 `data: {...}`（choices[0].delta.content → Delta；
 * usage → Usage）、`data: [DONE]` → Done；其余行忽略；
 * 解析失败的 chunk 跳过不中断流（服务端偶发脏行不应断掉整段回复）。
 */
/**
 * 请求超时钳制（秒）：备份还原等外来值可为小数/极大/非有限。
 * 小于 1 秒截断成 0 会让 OkHttp 把超时关掉（无限等），极大值
 * 超出 OkHttp 上限直接抛错。统一钳到 [5, 300]，非有限取默认 60。
 */
fun clampRequestTimeoutSeconds(requestTimeout: Double): Long {
    if (!requestTimeout.isFinite()) return 60L
    return requestTimeout.toLong().coerceIn(5L, 300L)
}

class SseParser {
    private val json = JsonUtil.lenient

    companion object {
        /** `data:` 行去前缀（非 data 行返回 null；行首空白容忍）。三处 SSE 解析共用（w5-http G2-C11）。 */
        fun sseData(line: String): String? {
            val trimmed = line.trimStart()
            if (!trimmed.startsWith("data:")) return null
            return trimmed.removePrefix("data:").trimStart()
        }

        /** `choices[0].delta.content`，空串按无内容计。 */
        fun deltaContent(obj: JsonObject): String? {
            val first = firstChoice(obj) ?: return null
            return (first["delta"] as? JsonObject)?.get("content")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.takeIf { it.isNotEmpty() }
        }

        /** `choices[0].message.content`，空串按无内容计。 */
        fun messageContent(obj: JsonObject): String? {
            val first = firstChoice(obj) ?: return null
            return (first["message"] as? JsonObject)?.get("content")
                ?.let { (it as? JsonPrimitive)?.contentOrNull }
                ?.takeIf { it.isNotEmpty() }
        }

        private fun firstChoice(obj: JsonObject): JsonObject? =
            (obj["choices"] as? kotlinx.serialization.json.JsonArray)
                ?.firstOrNull() as? JsonObject
    }

    fun feed(line: String): AiStreamEvent? {
        val data = sseData(line) ?: return null
        if (data == "[DONE]") return AiStreamEvent.Done
        if (data.isEmpty()) return null
        val element = runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return null
        element["usage"]?.takeIf { it !is JsonNull }?.jsonObject?.let { usage ->
            val prompt = usage["prompt_tokens"]?.jsonPrimitive?.intOrNull ?: 0
            val completion = usage["completion_tokens"]?.jsonPrimitive?.intOrNull ?: 0
            val total = usage["total_tokens"]?.jsonPrimitive?.intOrNull ?: prompt + completion
            return AiStreamEvent.Usage(prompt, completion, total)
        }
        val delta = deltaContent(element)
        return delta?.let { AiStreamEvent.Delta(it) }
    }
}

/** OkHttp 实现：流式读 body，行行喂 [SseParser]；取消时关 call。 */
class OkHttpAiChatClient(
    // w5-http G2-D8：走工厂 noRedirects 预设——C-L-16：不跟随重定向，
    // 重定向会把 Bearer 头带去别站，且能把 https 请求降级到 http；
    // 要换站由用户改 baseURL。
    private val okHttp: OkHttpClient = HttpClientFactory.noRedirects().build(),
) : AiChatClient {

    override fun stream(provider: AIProvider, modelId: String, messages: List<AiChatMessage>): Flow<AiStreamEvent> = flow {
        // C-L-15：地址不合规则不发请求（与保存时校验同口径）。
        if (!isAllowedBaseUrl(provider.baseURL, CleartextPrefs.allowCleartext)) {
            emit(AiStreamEvent.Error("", "bad_base_url", com.jobeen.hime.R.string.ai_base_url_scheme_error))
            return@flow
        }
        if (provider.apiToken.isBlank()) {
            // 未填 token：不发请求。message 是兜底文案，UI 按 code
            // `missing_token` 映射 strings.xml 的正式文案。
            emit(AiStreamEvent.Error("请先在服务商设置里填写 API Token", "missing_token"))
            return@flow
        }
        val built = buildChatRequest(provider, modelId, messages)
        val timeoutSeconds = clampRequestTimeoutSeconds(provider.requestTimeout)
        val client = okHttp.newBuilder()
            .connectTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(timeoutSeconds, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url(built.url)
            .header("Content-Type", "application/json")
            .header("Authorization", built.authorization)
            .post(built.bodyJson.toRequestBody("application/json".toMediaType()))
            .build()
        val call = client.newCall(request)
        currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
        try {
            val response = call.execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    // w5-http G4-P2-1：错误体有界读（1 MiB），超限按响应超限计。
                    val body = try {
                        resp.bodyStringAtMost()
                    } catch (_: BodyTooLargeException) {
                        emit(AiStreamEvent.Error("响应超过上限", "response_limit"))
                        return@flow
                    }
                    val detail = runCatching {
                        Json.parseToJsonElement(body).jsonObject["error"]
                            ?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                    }.getOrNull() ?: body.take(200)
                    emit(AiStreamEvent.Error(detail?.ifBlank { null } ?: "HTTP ${resp.code}", "http"))
                    return@flow
                }
                val parser = SseParser()
                // w5-http G4-P2-1：有界行读（单行 1 MiB）＋总量记账（32 MiB），
                // 超限即 Error("response_limit") 断流，不让恶意端点无界撑爆进程。
                val reader = resp.body?.charStream()?.buffered() ?: return@flow
                val total = ByteBudget(BoundedRead.MAX_SSE_TOTAL_BYTES)
                while (currentCoroutineContext().isActive) {
                    val line = try {
                        BoundedRead.readBoundedLine(reader) ?: break
                    } catch (e: LineTooLongException) {
                        emit(AiStreamEvent.Error("响应超过上限", "response_limit"))
                        return@flow
                    } catch (e: IOException) {
                        emit(AiStreamEvent.Error(e.message ?: "network error", "network"))
                        return@flow
                    }
                    try {
                        total.add(line)
                        total.addBytes(1)
                    } catch (_: BodyTooLargeException) {
                        emit(AiStreamEvent.Error("响应超过上限", "response_limit"))
                        return@flow
                    }
                    parser.feed(line)?.let { emit(it) }
                }
                emit(AiStreamEvent.Done)
            }
        } catch (e: IOException) {
            if (currentCoroutineContext().isActive) {
                emit(AiStreamEvent.Error(e.message ?: "network error", "network"))
            }
        }
    }.flowOn(Dispatchers.IO)
}
