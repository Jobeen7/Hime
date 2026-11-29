// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import kotlinx.serialization.json.contentOrNull
/** AI 联网客户端接口（纯函数）：请求校验、地址准入、预算、重试与回复解析；真实网络由调用方承载。 */
object AiHttp {
    const val MAX_BODY = 4000
    const val TIMEOUT_MS = 8000L
    const val MAX_RETRY = 2
    data class Request(
        val endpoint: String,
        val prompt: String,
        val maxTokens: Int,
        val model: String = "",
        val apiToken: String = "",
        val systemPrompt: String = "",
    )
    data class Response(val ok: Boolean, val text: String, val code: Int)
    interface Client { fun send(r: Request): Response }

    /**
     * 地址准入（与 JIME AiChatClient.isAllowedBaseUrl 同口径）：
     * https 一律放行；http 只放行局域网（localhost/127.0.0.1/::1、10.*、
     * 192.168.*、172.16-31.*），其余 scheme、公网 http、无 scheme 一律拒绝。
     * 输入是 baseURL（含 scheme 与 host，路径不参与准入判定）。
     */
    fun isAllowedBaseUrl(raw: String): Boolean {
        val uri = runCatching { java.net.URI(raw.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "https") return true
        if (scheme != "http") return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host == "127.0.0.1" || host == "::1") return true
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

    fun validate(r: Request): String? {
        if (!isAllowedBaseUrl(r.endpoint)) return "base url not allowed"
        if (r.prompt.isBlank() || r.prompt.length > MAX_BODY) return "prompt invalid"
        if (r.maxTokens < 32 || r.maxTokens > 4096) return "tokens invalid"
        return null
    }

    fun withRetry(client: Client, r: Request): Response {
        var last: Response? = null
        repeat(MAX_RETRY + 1) { attempt ->
            last = client.send(r)
            if (last!!.ok) return last!!
            // 4xx 是请求本身的问题（鉴权、参数、模型不存在等），重打不会成功，
            // 直接返回，避免重打浪费流量与拖慢回填。仅网络失败（code 0）与 5xx 才重试。
            val code = last!!.code
            if (code in 400..499) return last!!
            if (attempt < MAX_RETRY) {
                // 指数退避：200ms、400ms（在当前线程睡；单测仅多付几百 ms）。
                try {
                    Thread.sleep(200L * (1L shl attempt))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return last!!
                }
            }
        }
        return last!!
    }
    fun budget(tokens: Int): Int = tokens.coerceIn(32, 4096)

    /**
     * 回复解析：兼容 OpenAI 兼容的两种返回——流式 SSE（`data:` 行）与
     * 非流式整包 JSON（`choices[0].message.content`）。
     * 非 JSON 的纯文本（兼容旧网关）走 [Assistant.cleanReply] 清洗。
     */
    fun parseReply(raw: String): String {
        val t = raw.trim()
        if (t.isEmpty()) return ""
        if (t.startsWith("data:") || t.contains("\ndata:")) {
            val parts = StringBuilder()
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            for (line in raw.lines()) {
                val s = line.trim()
                if (!s.startsWith("data:")) continue
                val data = s.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                val el = runCatching {
                    json.parseToJsonElement(data) as? kotlinx.serialization.json.JsonObject
                }.getOrNull() ?: continue
                deltaText(el)?.let { parts.append(it) }
            }
            return Assistant.cleanReply(parts.toString())
        }
        if (t.startsWith("{")) {
            val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            val el = runCatching {
                json.parseToJsonElement(t) as? kotlinx.serialization.json.JsonObject
            }.getOrNull()
            if (el != null) {
                deltaText(el)?.let { return Assistant.cleanReply(it) }
            }
        }
        return Assistant.cleanReply(raw)
    }

    /** 从 `choices[0]` 取文本：优先 `delta.content`，其次 `message.content`。 */
    private fun deltaText(obj: kotlinx.serialization.json.JsonObject): String? {
        val choices = obj["choices"] as? kotlinx.serialization.json.JsonArray ?: return null
        val first = choices.firstOrNull() as? kotlinx.serialization.json.JsonObject ?: return null
        val delta = (first["delta"] as? kotlinx.serialization.json.JsonObject)?.get("content")?.let {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        }
        if (!delta.isNullOrEmpty()) return delta
        val msg = (first["message"] as? kotlinx.serialization.json.JsonObject)?.get("content")?.let {
            (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
        }
        return msg?.takeIf { it.isNotEmpty() }
    }
}
