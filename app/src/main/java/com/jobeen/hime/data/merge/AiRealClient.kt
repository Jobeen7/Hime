// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.net.HttpURLConnection
import java.net.URL
/** AI 联网客户端：HttpURLConnection 实现，Chat Completions 兼容（真实网络代码）。 */
object AiRealClient {
    class UrlClient(var timeoutMs: Int = AiHttp.TIMEOUT_MS.toInt()) : AiHttp.Client {
        override fun send(r: AiHttp.Request): AiHttp.Response {
            val err = AiHttp.validate(r)
            if (err != null) return AiHttp.Response(false, err, 0)
            return try {
                val conn = (URL(chatUrl(r.endpoint)) as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    // 不跟随重定向：避免 Bearer 头被带去他站、https 被降级为 http。
                    setInstanceFollowRedirects(false)
                    if (r.apiToken.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer " + r.apiToken.trim())
                    }
                }
                val body = buildChatBody(r.prompt, r.maxTokens, r.model.trim(), r.systemPrompt.trim())
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val text = (stream ?: return AiHttp.Response(false, "", code)).bufferedReader(Charsets.UTF_8).use { it.readText() }
                AiHttp.Response(code in 200..299, AiHttp.parseReply(text), code)
            } catch (e: Exception) { AiHttp.Response(false, "", 0) }
        }
    }

    /** 将字符串转义为 JSON 字符串内容（不含外层引号）。 */
    fun jsonEscape(s: String): String {
        val out = StringBuilder(s.length + 16)
        for (c in s) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> {
                    if (c < ' ') {
                        out.append("\\u")
                        out.append(c.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(c)
                    }
                }
            }
        }
        return out.toString()
    }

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
     */
    fun buildChatBody(prompt: String, maxTokens: Int, model: String = "", systemPrompt: String = ""): String {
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
        out.append(",\"stream\":true")
        out.append(",\"stream_options\":{\"include_usage\":true}")
        out.append(",\"max_tokens\":").append(maxTokens)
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
