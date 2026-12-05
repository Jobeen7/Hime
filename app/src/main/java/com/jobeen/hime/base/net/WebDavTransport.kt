// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import timber.log.Timber
import java.io.File
import java.io.IOException

/** 携带 HTTP 状态码的 WebDAV 错误，便于调用方按状态码分支处理。 */
class WebDavHttpException(val httpCode: Int, message: String) : IOException(message)

/**
 * WebDAV 传输层：两处 WebDAV 调用方（用户词典同步、剪贴板同步）共用。
 * 只做协议动词 + 认证 + 错误映射；各调用方的协议语义（合并、复读
 * 重试、节流、下载三态）保留在调用方，不并入。
 * [credential] 每次调用现取，配置改后即生效；[client] 由调用方
 * 持有（两处超时配置不同，不强制共用同一份）。
 */
class WebDavTransport(
    private val client: OkHttpClient,
    private val credential: () -> String,
) {
    /** 带 Authorization 头的请求构造器。 */
    fun request(url: String): Request.Builder =
        Request.Builder().url(url).header("Authorization", credential())

    /** 原样执行一次请求（不包 use、不判状态，调用方自行管理响应与状态分支）。 */
    fun execute(request: Request): Response = client.newCall(request).execute()

    /**
     * 错误正文只读前 16KB、去空白、截断到 400 字（词典同步原口径）：
     * 服务器常在正文里写明 403 的具体原因，只看状态码定位不到。
     */
    fun errorDetail(response: Response): String {
        val body = runCatching {
            val responseBody = response.body ?: return@runCatching ""
            val charset = responseBody.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            responseBody.source().use { source ->
                source.request(MAX_ERROR_BODY_BYTES)
                val bytes = source.buffer.readByteArray(
                    minOf(source.buffer.size, MAX_ERROR_BODY_BYTES),
                )
                String(bytes, charset)
            }
        }.getOrDefault("")
        if (body.isEmpty()) return ""
        return body.trim().replace(Regex("\\s+"), " ").take(MAX_ERROR_DETAIL_CHARS)
    }

    /** 按动作名把一次失败响应建成 [WebDavHttpException]（带状态码与错误正文，另附 URL 时一并带上）。 */
    fun httpException(response: Response, action: String, url: String = ""): WebDavHttpException {
        val detail = errorDetail(response)
        val base = if (detail.isEmpty()) "${action}失败：HTTP ${response.code}"
        else "${action}失败：HTTP ${response.code}（$detail）"
        val msg = if (url.isEmpty()) base else "$base：${redactUrlUserInfo(url)}"
        return WebDavHttpException(response.code, msg)
    }

    /**
     * 非 2xx 按动作名抛 [WebDavHttpException]；2xx 原样返回响应。
     * 调用方对 404/304 等需特殊分支的状态码先自行判断，再调本函数。
     */
    fun requireSuccess(response: Response, action: String, url: String = ""): Response {
        if (response.isSuccessful) return response
        throw httpException(response, action, url)
    }

    /**
     * MKCOL 建目录：2xx 或 405（已存在）都算成功；其余失败与异常
     * 只记日志、不抛错（后续 PUT 会报出真实原因），返回是否成功。
     */
    fun mkcolQuiet(url: String): Boolean {
        return runCatching {
            execute(
                request(url).method("MKCOL", "".toRequestBody(null)).build(),
            ).use { response ->
                if (!response.isSuccessful && response.code != 405) {
                    Timber.w("MKCOL ${redactUrlUserInfo(url)} -> HTTP ${response.code}")
                    false
                } else {
                    true
                }
            }
        }.onFailure { Timber.w(it, "MKCOL failed: ${redactUrlUserInfo(url)}") }.getOrDefault(false)
    }

    /** PUT 文件本体：非 2xx 按 [action] 抛 [WebDavHttpException]。 */
    fun putFile(url: String, file: File, contentType: MediaType, action: String = "上传") {
        execute(
            request(url).put(file.asRequestBody(contentType)).build(),
        ).use { response ->
            requireSuccess(response, action, url)
        }
    }

    private companion object {
        const val MAX_ERROR_BODY_BYTES = 16L * 1024
        const val MAX_ERROR_DETAIL_CHARS = 400
    }
}
