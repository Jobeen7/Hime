// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.util.JsonStringEscape
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
/** AI 联网客户端：OkHttp 实现，Chat Completions 兼容（真实网络代码）。 */
object AiRealClient {
    /** §4-F4：OpenAI `reasoning_effort` 文档值；非法值在 buildChatBody 直接丢弃。 */
    private val REASONING_EFFORTS = setOf("none", "minimal", "low", "medium", "high", "xhigh", "max")

    class UrlClient(var timeoutMs: Int = AiHttp.TIMEOUT_MS.toInt()) : AiHttp.Client {
        override fun send(r: AiHttp.Request): AiHttp.Response {
            // §3.2-2：带完整请求体时只校验传输准入（地址 + token 数），
            // 不按 prompt 长度拦；请求体用调用方拼好的非流式体。
            val err = if (r.requestBodyOverride != null) AiHttp.validateTransport(r)
            else AiHttp.validate(r)
            if (err != null) return AiHttp.Response(false, err, 0)
            return try {
                // w5-http G2-D9：第二套 HttpURLConnection 栈并入 OkHttp 工厂；
                // 不跟随重定向：避免 Bearer 头被带去他站、https 被降级为 http。
                // G2-N-P3-B：共享客户端经 newBuilder() 派生定超时，共享同一连接池。
                val client = HttpClientFactory.noRedirectsClient.newBuilder()
                    .connectTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .writeTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
                    .build()
                val request = Request.Builder()
                    .url(chatUrl(r.endpoint))
                    .header("Content-Type", "application/json")
                    .apply {
                        if (r.apiToken.isNotBlank()) {
                            header("Authorization", "Bearer " + r.apiToken.trim())
                        }
                    }
                    .post(
                        (r.requestBodyOverride ?: buildChatBody(
                            r.prompt, r.maxTokens, r.model.trim(), r.systemPrompt.trim(),
                            reasoningEffort = r.reasoningEffort, enableThinking = r.enableThinking,
                        )).toRequestBody("application/json".toMediaType()),
                    )
                    .build()
                client.newCall(request).execute().use { resp ->
                    // w5-http G4-P2-1：正文有界读（1 MiB），超限按失败计。
                    val text = resp.bodyStringAtMost()
                    AiHttp.Response(resp.code in 200..299, AiHttp.parseReply(text), resp.code)
                }
            } catch (e: Exception) { AiHttp.Response(false, "", 0) }
        }
    }

    /**
     * 将字符串转义为 JSON 字符串内容（不含外层引号）。
     * 薄委托：正典实现在 [JsonStringEscape]，此处保留公开签名只因
     * AiPayloadEscapeTest 直接钉它（既有 seam）。
     */
    fun jsonEscape(s: String): String = JsonStringEscape.escape(s)

    /**
     * 拼 Chat Completions 请求地址：endpoint 是 baseURL，统一补 `/chat/completions`
     * 后缀（与 JIME `baseURL + apiPath + chat/completions` 拼法同形）；
     * 若已以 `/chat/completions` 结尾则原样使用，不重复追加。
     */
    fun chatUrl(endpoint: String): String {
        val b = endpoint.trim().trimEnd('/')
        return if (b.endsWith("/chat/completions")) b else b + "/chat/completions"
    }

    /**
     * 构造 Chat Completions 请求体（与 JIME `AiChatClient` 的 `buildChatRequest` 同形）：
     * `model`（空则省略）、`messages: [{role, content}]`、`stream: true`、
     * `stream_options.include_usage: true`、`max_tokens`。
     * `prompt` 放在单个 `user` 消息里（调用方已把指令与上下文拼好）。
     * §4-F4 推理参数分支（两类 OpenAI 兼容写法，默认全不发，请求体与旧版等价）：
     * `reasoningEffort` 仅取 OpenAI `reasoning_effort` 文档值
     * （none/minimal/low/medium/high/xhigh/max）时发出，其余值丢弃——
     * 非法值发给服务端只会得 400（AiHttp.withRetry 不重试 4xx），不如本地丢弃；
     * `enableThinking` 非空时发出 `enable_thinking` 布尔值（Qwen/GLM 等兼容端点
     * 的开关写法；与翻译路径硬编码的 `enable_thinking:false` 无关，那条不动）。
     */
    fun buildChatBody(
        prompt: String,
        maxTokens: Int,
        model: String = "",
        systemPrompt: String = "",
        reasoningEffort: String = "",
        enableThinking: Boolean? = null,
    ): String =
        buildChatBodyInternal(prompt, maxTokens, model, systemPrompt, reasoningEffort, enableThinking, streaming = true)

    /**
     * §3.2-2 非流式请求体（主题助手窄链）：`stream: false`、
     * `temperature: 0.2`、`max_tokens: 1800`，无 `stream_options`；
     * 其余字段与 [buildChatBody] 同形。
     */
    fun buildNonStreamingChatBody(
        prompt: String,
        maxTokens: Int,
        model: String = "",
        systemPrompt: String = "",
        reasoningEffort: String = "",
        enableThinking: Boolean? = null,
    ): String =
        buildChatBodyInternal(prompt, maxTokens, model, systemPrompt, reasoningEffort, enableThinking, streaming = false)

    private fun buildChatBodyInternal(
        prompt: String,
        maxTokens: Int,
        model: String,
        systemPrompt: String,
        reasoningEffort: String,
        enableThinking: Boolean?,
        streaming: Boolean,
    ): String {
        val out = StringBuilder()
        out.append("{")
        var first = true
        if (model.isNotBlank()) {
            out.append("\"model\":\"").append(jsonEscape(model)).append("\"")
            first = false
        }
        if (!first) out.append(",")
        out.append("\"messages\":[")
        var msgFirst = true
        if (systemPrompt.isNotBlank()) {
            out.append("{\"role\":\"system\",\"content\":\"").append(jsonEscape(systemPrompt)).append("\"}")
            msgFirst = false
        }
        if (!msgFirst) out.append(",")
        out.append("{\"role\":\"user\",\"content\":\"").append(jsonEscape(prompt)).append("\"}")
        out.append("]")
        if (streaming) {
            out.append(",\"stream\":true")
            out.append(",\"stream_options\":{\"include_usage\":true}")
        } else {
            out.append(",\"stream\":false")
            out.append(",\"temperature\":0.2")
        }
        out.append(",\"max_tokens\":").append(maxTokens)
        if (reasoningEffort in REASONING_EFFORTS) {
            out.append(",\"reasoning_effort\":\"").append(reasoningEffort).append("\"")
        }
        if (enableThinking != null) {
            out.append(",\"enable_thinking\":").append(enableThinking)
        }
        out.append("}")
        return out.toString()
    }

    /** 兼容旧签名：转发到 Chat Completions 请求体。 */
    fun buildBody(prompt: String, maxTokens: Int): String = buildChatBody(prompt, maxTokens)

    /**
     * 单次尝试的等待预算：固定超时，不再把 token 数当毫秒相加
     * （token 数与耗时没有 1:1 对应；重试的墙钟上界为
     * `timeoutMs * (AiHttp.MAX_RETRY + 1)`）。
     */
    fun budgetMs(tokens: Int, timeoutMs: Long): Long = timeoutMs
}
