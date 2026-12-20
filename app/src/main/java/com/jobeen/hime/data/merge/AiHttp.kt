// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.ai.SseParser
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
        /** §4-F4：OpenAI `reasoning_effort`（none/minimal/low/medium/high/xhigh/max），空 = 不发。 */
        val reasoningEffort: String = "",
        /** §4-F4：兼容端点 `enable_thinking` 开关，null = 不发。 */
        val enableThinking: Boolean? = null,
        /**
         * §3.2-2：调用方已拼好的完整请求体（非流式主题助手用）。
         * 非空时发送方用它代替 [AiRealClient.buildChatBody] 拼出的
         * 流式请求体；只校验传输准入，不按 prompt 长度拦（快照可超
         * [MAX_BODY]，实际请求体由调用方限长）。
         */
        val requestBodyOverride: String? = null,
        /** 幂等键：同一逻辑请求的重试共用，服务端据此去重计费。 */
        val idempotencyKey: String = "",
    )
    data class Response(val ok: Boolean, val text: String, val code: Int)
    interface Client { fun send(r: Request): Response }

    /**
     * 地址准入（与既有 AiChatClient.isAllowedBaseUrl 同口径）：
     * https 一律放行；http 只放行局域网（localhost/127.0.0.1/::1、10.*、
     * 192.168.*、172.16-31.*），其余 scheme、公网 http、无 scheme 一律拒绝。
     * 输入是 baseURL（含 scheme 与 host，路径不参与准入判定）。
     *
     * w5-http G2-D7：唯一实现在 data.ai，这里只委托，不再留第二份逐字相同的体。
     */
    fun isAllowedBaseUrl(raw: String, cleartextAllowed: Boolean = false): Boolean =
        com.jobeen.hime.data.ai.isAllowedBaseUrl(raw, cleartextAllowed)

    fun validate(
        r: Request,
        cleartextAllowed: Boolean = false,
    ): String? {
        validateTransport(r, cleartextAllowed)?.let { return it }
        if (r.prompt.isBlank() || r.prompt.length > MAX_BODY) return "prompt invalid"
        return null
    }

    /** 传输准入：只校验地址与 token 数（非流式窄链用，prompt 长度另由调用方限）。 */
    fun validateTransport(
        r: Request,
        cleartextAllowed: Boolean = false,
    ): String? {
        if (!isAllowedBaseUrl(r.endpoint, cleartextAllowed)) return "base url not allowed"
        // 结构校验：host 必须存在，userinfo/query/fragment 一律拒绝——
        // 否则 Bearer 会发到与表面不同的 host（trusted@evil 形）。
        val uri = runCatching { java.net.URI(r.endpoint.trim()) }.getOrNull()
            ?: return "base url not allowed"
        if (uri.host.isNullOrEmpty() || uri.userInfo != null ||
            uri.rawQuery != null || uri.rawFragment != null
        ) return "base url not allowed"
        if (r.maxTokens < 32 || r.maxTokens > 4096) return "tokens invalid"
        return null
    }

    fun withRetry(client: Client, r: Request): Response {
        // 非幂等 POST 重试必须带同一幂等键，避免 5xx/丢响应时重复计费。
        val request = if (r.idempotencyKey.isBlank()) {
            r.copy(idempotencyKey = java.util.UUID.randomUUID().toString())
        } else r
        var last: Response? = null
        repeat(MAX_RETRY + 1) { attempt ->
            val response = client.send(request)
            last = response
            if (response.ok) return response
            // 4xx 是请求本身的问题（鉴权、参数、模型不存在等），重打不会成功，
            // 直接返回，避免重打浪费流量与拖慢回填。仅网络失败（code 0）与 5xx 才重试。
            val code = response.code
            if (code in 400..499) return response
            if (attempt < MAX_RETRY) {
                // 指数退避：200ms、400ms（在当前线程睡；单测仅多付几百 ms）。
                try {
                    Thread.sleep(200L * (1L shl attempt))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return response
                }
            }
        }
        // repeat 至少跑一次，last 已赋值；兜底仅防 MAX_RETRY 被改成负数。
        return last ?: Response(ok = false, text = "", code = 0)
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
            val json = JsonUtil.lenient
            for (line in raw.lines()) {
                val data = SseParser.sseData(line) ?: continue
                if (data.isEmpty() || data == "[DONE]") continue
                val el = runCatching {
                    json.parseToJsonElement(data) as? kotlinx.serialization.json.JsonObject
                }.getOrNull() ?: continue
                deltaText(el)?.let { parts.append(it) }
            }
            return Assistant.cleanReply(parts.toString())
        }
        if (t.startsWith("{")) {
            val json = JsonUtil.lenient
            val el = runCatching {
                json.parseToJsonElement(t) as? kotlinx.serialization.json.JsonObject
            }.getOrNull()
            if (el != null) {
                deltaText(el)?.let { return Assistant.cleanReply(it) }
            }
        }
        return Assistant.cleanReply(raw)
    }

    /** 从 `choices[0]` 取文本：优先 `delta.content`，其次 `message.content`（共享抽取见 [SseParser]）。 */
    private fun deltaText(obj: kotlinx.serialization.json.JsonObject): String? =
        SseParser.deltaContent(obj) ?: SseParser.messageContent(obj)
}
