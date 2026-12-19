package com.jobeen.hime.base.net

import com.jobeen.hime.R
import com.jobeen.hime.base.net.BodyTooLargeException
import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.base.util.appContext
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 通用 HTTP 工具，基于 OkHttp 封装。
 *
 * 约定服务端统一返回以下信封：
 * ```json
 * { "code": 0, "msg": "success", "data": { ... } }
 * ```
 * - [get] 为泛型方法，成功时直接返回 `data` 反序列化后的对象实例；
 * - 当 `code != 0` 时自动 Toast 提示 `msg` 并抛出 [ApiException]，调用方无需额外处理业务错误码。
 */
object HttpUtil {
    // 这些客户端只访问写死的 HTTPS 地址：禁止 https↔http 重定向，
    // 避免全局放开明文后被降级（明文仅供 WebDAV 在用户显式开启后使用）
    // 总时长上限（B-L10）：readTimeout 只约束两次读之间的间隔，慢速
    // 涓流能让小 JSON 请求无限拖长；120 秒封顶足够覆盖正常响应。
    private val client = HttpClientFactory.noSslDowngrade()
        .connectTimeout(ApiConfig.CONNECT_TIMEOUT, TimeUnit.MILLISECONDS)
        .readTimeout(ApiConfig.READ_TIMEOUT, TimeUnit.MILLISECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()

    /** 供单测断言总时长上限存在（B-L10 回归守门）。 */
    internal val clientCallTimeoutMs: Long get() = client.callTimeoutMillis.toLong()

    private val json = JsonUtil.lenient

    class ApiException(val code: Int, message: String) : Exception(message)

    internal suspend inline fun <reified T> get(path: String): T {
        val raw = rawRequest(Request.Builder().url(ApiConfig.BASE_URL + appendVersion(path)).build())
        return unwrap(raw)
    }

    private inline fun <reified T> unwrap(raw: String): T {
        val root = JSONObject(raw)
        val code = root.optInt("code", -1)
        val msg = root.optString("msg", "")
        if (code != 0) {
            Timber.w("API returned error: code=%d msg=%s", code, msg)
            // 服务端文案不直接原样上屏：压缩空白并截断（完整原文已进日志），
            // 防止异常服务端用长文案/伪造提示误导用户
            showToast(
                sanitizeServerMessage(msg).ifEmpty { appContext.getString(R.string.http_request_failed_business, code) },
            )
            throw ApiException(code, msg)
        }
        val dataStr = root.opt("data")?.toString().orEmpty()
        return json.decodeFromString<T>(dataStr)
    }

    internal fun showToast(msg: String) {
        ToastUtil.showToast(msg)
    }

    private fun appendVersion(path: String): String {
        val separator = if (path.contains('?')) '&' else '?'
        return "$path${separator}version=${appVersion()}"
    }

    private fun appVersion(): String {
        return runCatching {
            @Suppress("DEPRECATION")
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
                ?: "0"
        }.getOrDefault("0")
    }

    /** 响应体上限：本通道只传小 JSON 信封，8MB 已是数量级冗余 */
    private const val MAX_RESPONSE_BYTES = 8L * 1024 * 1024

    /**
     * 异步执行请求：协程取消时同步取消底层 OkHttp Call（旧实现是阻塞
     * execute()，取消只丢弃结果、请求仍在后台跑完）。响应体带上限
     * 流式读取，超限即失败，不整包无界入内存。
     */
    private suspend fun rawRequest(request: Request, silent: Boolean = false): String =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val raw = response.use {
                            if (!it.isSuccessful) {
                                Timber.w("HTTP %d for %s", it.code, redactUrlUserInfo(request.url.toString()))
                                if (!silent) showToast(appContext.getString(R.string.http_request_failed_http, it.code))
                                throw ApiException(it.code, "HTTP ${it.code}")
                            }
                            readBoundedBody(it)
                        }
                        if (cont.isActive) cont.resume(raw)
                    } catch (e: Exception) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            })
        }

    private fun readBoundedBody(response: Response): String =
        // B-C1：有界读收敛到 BoundedRead.bodyStringAtMost（8MB 上限不变）；
        // 超限的 BodyTooLargeException 在此翻译回本通道的旧口径
        // ApiException（-1＋本地化文案），调用方收到的异常类型与文案不变。
        // 旧实现另有 contentLength 预检（声明超大直接拒）：bodyStringAtMost
        // 流式读到超限即抛，结果相同，只多读上限＋1 字节即停。
        try {
            response.bodyStringAtMost(MAX_RESPONSE_BYTES)
        } catch (e: BodyTooLargeException) {
            throw ApiException(-1, appContext.getString(R.string.http_response_too_large))
        }

    /**
     * 绝对 URL 的原始 GET，不经过服务端信封解析（用于 GitHub API 等第三方接口）。
     * 失败时静默抛异常，由调用方处理 UI 提示。
     */
    internal suspend fun getRawText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .build()
        return rawRequest(request, silent = true)
    }
}

/**
 * 服务端业务错误文案上屏前的收口：折叠所有空白（含换行）为单个空格
 * 并截断到 60 字。服务端可控文案原样弹 Toast 可被用来伪造系统提示，
 * 收口后仍保留正常错误信息的可读性（完整原文由调用处写日志）。
 */
internal fun sanitizeServerMessage(raw: String): String =
    raw.replace(Regex("\\s+"), " ").trim().take(60)

/**
 * URL authority 解析（[redactUrlUserInfo] 用：scheme 定位、
 * authority 边界（到 `/`／`?`／`#` 为止）、userinfo 的 `@`
 * 位置）。无 `://` 返回 null。
 */
internal data class UrlAuthorityParts(
    val authorityStart: Int,
    val authorityEnd: Int,
    val atIndex: Int,
)

internal fun parseUrlAuthority(url: String): UrlAuthorityParts? {
    val schemeEnd = url.indexOf("://")
    if (schemeEnd < 0) return null
    val authorityStart = schemeEnd + 3
    val authorityEnd = url.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
        .takeIf { it >= 0 } ?: url.length
    // userinfo 分隔符是 authority 内最后一个 '@'：口令本身可含 '@'，
    // 取第一个会把口令后半段留在日志里。
    val at = url.lastIndexOf('@', authorityEnd - 1)
        .takeIf { it >= authorityStart } ?: -1
    return UrlAuthorityParts(authorityStart, authorityEnd, at)
}

/**
 * 日志／异常文案里的 URL 脱敏：去掉 userinfo（`user:pass@`）部分，
 * 只留 scheme + host（+端口）+ path。用户自配的地址可能把口令嵌
 * 在 URL 里（如 WebDAV 地址），完整 URL 进日志即把口令写进诊断
 * 日志；无 userinfo 或解析不出的原样返回。
 */
internal fun redactUrlUserInfo(url: String): String {
    val parts = parseUrlAuthority(url) ?: return url
    // query/fragment 可能带 token 等凭据，一并去掉，只留 path。
    val pathEnd = url.indexOfAny(charArrayOf('?', '#'), parts.authorityEnd)
        .takeIf { it >= 0 } ?: url.length
    val withoutQuery = url.substring(0, pathEnd)
    if (parts.atIndex < 0 || parts.atIndex >= parts.authorityEnd) return withoutQuery
    return withoutQuery.substring(0, parts.authorityStart) +
        withoutQuery.substring(parts.atIndex + 1)
}
