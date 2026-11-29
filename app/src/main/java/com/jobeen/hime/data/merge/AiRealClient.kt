// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.net.HttpURLConnection
import java.net.URL
/** AI 联网客户端：HttpURLConnection 实现，带超时与 https 强制校验（真实网络代码）。 */
object AiRealClient {
    class UrlClient(var timeoutMs: Int = AiHttp.TIMEOUT_MS.toInt()) : AiHttp.Client {
        override fun send(r: AiHttp.Request): AiHttp.Response {
            val err = AiHttp.validate(r)
            if (err != null) return AiHttp.Response(false, err, 0)
            return try {
                val conn = (URL(r.endpoint) as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                val body = buildBody(r.prompt, r.maxTokens)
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

    /** 构造 {"prompt":"...","maxTokens":N} 请求体。 */
    fun buildBody(prompt: String, maxTokens: Int): String =
        "{\"prompt\":\"" + jsonEscape(prompt) + "\",\"maxTokens\":" + maxTokens + "}"

    fun budgetMs(tokens: Int, timeoutMs: Long): Long = timeoutMs + tokens.toLong()
}
