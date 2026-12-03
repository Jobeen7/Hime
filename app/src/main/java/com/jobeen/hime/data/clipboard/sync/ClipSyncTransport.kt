// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeCrypto
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeEncryptedPayload
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadePayload
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeSessionValidationResponse
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeUserInfoResponse
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.OneClipEventData
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.OneClipUploadImageRequest
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.OneClipUploadResponse
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.OneClipUploadTextRequest
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.SyncClipboardHistoryRecord
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.SyncClipboardItem
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

/**
 * F13 同步传输（OkHttp 原生实现，无新增依赖）：
 * [SyncClipboardClient]、[OneClipClient]、[ClipCascadeClient]。
 *
 * 全部调用均为显式触发的一次性请求（拉取/推送/连通性测试），不在后台常驻、
 * 不注册监听器；ClipCascade 的 WebSocket 只在一次同步会话内持有，
 * 会话结束即关闭。HTTPS 起源绝不静默降级为 HTTP（[NoDowngradeInterceptor]）。
 * 响应正文一律有界读取，超限即抛错，不让失控服务端撑爆输入法进程。
 */
object ClipSyncTransport {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /** HTTPS 请求被重定向到 HTTP 时拒绝（防中间人降级）。 */
    object NoDowngradeInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            if (chain.call().request().url.isHttps && !chain.request().url.isHttps) {
                throw IOException("Refusing an HTTPS to HTTP redirect")
            }
            return chain.proceed(chain.request())
        }
    }

    fun newClient(): OkHttpClient = OkHttpClient.Builder()
        .addNetworkInterceptor(NoDowngradeInterceptor)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    fun newStreamingClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .readTimeout(0, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    /** 有界读正文：超 [ClipSyncWire.MAX_TRANSFER_BYTES] 即抛错。 */
    fun Response.bodyStringAtMost(maxBytes: Long = ClipSyncWire.MAX_TRANSFER_BYTES): String {
        val bytes = body?.bytes() ?: ByteArray(0)
        if (bytes.size > maxBytes) throw IOException("Response body exceeds limit: ${bytes.size}")
        return String(bytes, Charsets.UTF_8)
    }

    /** 有界读小文档正文（登录/会话校验类，1 MiB）。 */
    fun Response.bodyStringSmall(): String =
        bodyStringAtMost(ClipSyncWire.MAX_HTTP_BODY_BYTES)

    // ── SyncClipboard（REST：SyncClipboard.json＋history/query） ──

    class SyncClipboardClient(
        private val config: ClipSyncServerConfig,
        private val client: OkHttpClient = newClient(),
    ) {
        data class FetchResult(val item: SyncClipboardItem?, val revision: String?)

        private val jsonUrl: String get() = ClipSyncWire.syncClipboardJsonUrl(config.serverAddress)
        private val baseUrl: String get() = ClipSyncWire.syncClipboardBaseUrl(config.serverAddress)
        private val credential: String get() = Credentials.basic(config.username, config.password)

        suspend fun fetchCurrent(lastRevision: String?): FetchResult = withContext(Dispatchers.IO) {
            val previousEtag = lastRevision
                ?.takeIf { it.startsWith(REVISION_ETAG_PREFIX) }
                ?.removePrefix(REVISION_ETAG_PREFIX)
            val builder = Request.Builder()
                .url(jsonUrl)
                .header("Authorization", credential)
                .get()
            if (!previousEtag.isNullOrEmpty()) builder.header("If-None-Match", previousEtag)
            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 304) {
                    return@withContext FetchResult(null, response.header("ETag")?.let { REVISION_ETAG_PREFIX + it } ?: lastRevision)
                }
                if (!response.isSuccessful) throw IOException("SyncClipboard fetch failed: ${response.code}")
                val etag = response.header("ETag")
                var body = response.bodyStringAtMost()
                if (body.startsWith("\uFEFF")) body = body.substring(1)
                val item = ClipSyncWire.json.decodeFromString<SyncClipboardItem>(body)
                FetchResult(item, etag?.let { REVISION_ETAG_PREFIX + it } ?: buildRevision(item))
            }
        }

        suspend fun putCurrent(item: SyncClipboardItem) = withContext(Dispatchers.IO) {
            val body = ClipSyncWire.json.encodeToString(item).toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url(jsonUrl)
                .header("Authorization", credential)
                .put(body)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("SyncClipboard upload failed: ${response.code}")
            }
        }

        /**
         * B5(a) 附件本体上传：先尽力 MKCOL 建 `file/` 目录（已存在会失败，
         * 忽略），再单次 PUT 文件字节（File 直供 RequestBody，流式读盘、
         * 不整读进内存），调用方随后 PUT JSON 档案（type Image/File、
         * hasData=true、SHA-256 内容哈希）。
         */
        suspend fun uploadFile(fileName: String, file: File, contentType: String) =
            withContext(Dispatchers.IO) {
                val dirUrl = "${baseUrl}file/"
                runCatching {
                    val mkcol = Request.Builder()
                        .url(dirUrl)
                        .header("Authorization", credential)
                        .method("MKCOL", null)
                        .build()
                    client.newCall(mkcol).execute().use { }
                }
                val request = Request.Builder()
                    .url("${dirUrl}${fileName}")
                    .header("Authorization", credential)
                    .put(file.asRequestBody(contentType.toMediaType()))
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("SyncClipboard file upload failed: ${response.code}")
                    }
                }
            }

        /**
         * B5(a) 附件本体下载：先按声明 size 拒（超 32 MiB 或声明不符），
         * 再流式落盘到 [destFile]；任一步失败删残文件并抛错——
         * 下不到本体的远端图片行不展示（调用方直接丢弃该条）。
         */
        suspend fun downloadFile(dataName: String, destFile: File, declaredSize: Long) =
            withContext(Dispatchers.IO) {
                if (declaredSize > ClipSyncWire.MAX_TRANSFER_BYTES) {
                    throw IOException("SyncClipboard file too large: $declaredSize")
                }
                val safeName = dataName.substringAfterLast('/').substringAfterLast('\\')
                val request = Request.Builder()
                    .url("${baseUrl}file/$safeName")
                    .header("Authorization", credential)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("SyncClipboard file download failed: ${response.code}")
                    }
                    val contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                    if (contentLength > ClipSyncWire.MAX_TRANSFER_BYTES ||
                        (declaredSize > 0 && contentLength > 0 && contentLength != declaredSize)
                    ) {
                        throw IOException("SyncClipboard file size mismatch: $contentLength")
                    }
                    val body = response.body ?: throw IOException("SyncClipboard file empty body")
                    try {
                        body.byteStream().use { input ->
                            destFile.outputStream().use { output ->
                                ClipAttachmentTransfer.copyBounded(
                                    input, output, ClipSyncWire.MAX_TRANSFER_BYTES,
                                )
                            }
                        }
                    } catch (e: Exception) {
                        destFile.delete()
                        throw e
                    }
                    if (declaredSize > 0 && destFile.length() != declaredSize) {
                        destFile.delete()
                        throw IOException("SyncClipboard file size mismatch after download")
                    }
                }
            }

        /** 历史分页：404/405＝服务端无此接口，返回 null 由调用方回落到 current。 */
        suspend fun queryHistoryPage(
            page: Int,
            modifiedAfter: String? = null,
        ): List<SyncClipboardHistoryRecord>? = withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("page", page.toString())
                .apply { if (!modifiedAfter.isNullOrBlank()) add("modifiedAfter", modifiedAfter) }
                .build()
            val request = Request.Builder()
                .url("${baseUrl}api/history/query")
                .header("Authorization", credential)
                .post(form)
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404 || response.code == 405) return@withContext null
                if (!response.isSuccessful) throw IOException("SyncClipboard history query failed: ${response.code}")
                ClipSyncWire.json.decodeFromString(response.bodyStringAtMost())
            }
        }

        suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url(jsonUrl)
                    .header("Authorization", credential)
                    .get()
                    .build()
                client.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

        /** 无 ETag 时的修订令牌：内容哈希，避免每次全量比对都当新版本。 */
        fun buildRevision(item: SyncClipboardItem): String =
            REVISION_HASH_PREFIX + ClipSyncWire.fnv1aHex(
                (item.hash.ifEmpty { item.text }).toByteArray(Charsets.UTF_8),
            )

        companion object {
            const val REVISION_ETAG_PREFIX = "etag:"
            const val REVISION_HASH_PREFIX = "hash:"
        }
    }

    // ── OneClip（REST＋SSE 事件流） ──

    class OneClipClient(
        private val config: ClipSyncServerConfig,
        private val client: OkHttpClient = newClient(),
    ) {
        @Volatile
        private var activeEventsCall: Call? = null

        private fun url(path: String): String = ClipSyncWire.oneClipUrl(config.serverAddress, path)

        suspend fun fetchCurrent(): SyncClipboardItem? = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url("/api/current")).get().build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext null
                if (!response.isSuccessful) throw IOException("OneClip fetch failed: ${response.code}")
                val body = response.bodyStringAtMost()
                if (body.isBlank()) return@withContext null
                ClipSyncWire.json.decodeFromString<SyncClipboardItem>(body)
            }
        }

        suspend fun uploadText(text: String) = withContext(Dispatchers.IO) {
            val body = ClipSyncWire.json.encodeToString(OneClipUploadTextRequest(text))
                .toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder().url(url("/api/upload")).post(body).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("OneClip upload failed: ${response.code}")
                runCatching {
                    ClipSyncWire.json.decodeFromString<OneClipUploadResponse>(response.bodyStringSmall())
                }
            }
        }

        suspend fun uploadImage(base64Image: String) = withContext(Dispatchers.IO) {
            val body = ClipSyncWire.json.encodeToString(OneClipUploadImageRequest(base64Image))
                .toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder().url(url("/api/upload-image")).post(body).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("OneClip image upload failed: ${response.code}")
            }
        }

        suspend fun downloadImage(id: String): ByteArray? = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url("/api/image/$id")).get().build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext null
                if (!response.isSuccessful) throw IOException("OneClip image download failed: ${response.code}")
                // 有界流式读：超 32 MiB 即抛错，不整读进内存（不抄无界 readBytes）。
                val body = response.body ?: return@withContext ByteArray(0)
                val out = ByteArrayOutputStream()
                body.byteStream().use { input ->
                    ClipAttachmentTransfer.copyBounded(
                        input, out, ClipSyncWire.MAX_TRANSFER_BYTES,
                    )
                }
                out.toByteArray()
            }
        }

        suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(url("/api/current")).get().build()
                client.newCall(request).execute().use { it.isSuccessful }
            }.getOrDefault(false)
        }

        /**
         * SSE 事件流：`GET /api/events`，`data:` 行载 JSON；空行分隔事件。
         * 阻塞直到服务端断开或调用方取消；[stopEvents] 可从另一线程中断。
         */
        suspend fun watchEvents(onEvent: (OneClipEventData) -> Unit) {
            val streaming = newStreamingClient(client)
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(url("/api/events"))
                    .header("Accept", "text/event-stream")
                    .get()
                    .build()
                val call = streaming.newCall(request)
                activeEventsCall = call
                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) throw IOException("OneClip events failed: ${response.code}")
                        val reader = response.body?.charStream()?.buffered()
                            ?: return@withContext
                        val data = StringBuilder()
                        while (true) {
                            coroutineContext.ensureActive()
                            val line = reader.readLine() ?: break
                            when {
                                line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
                                line.isBlank() -> {
                                    if (data.isNotEmpty()) {
                                        runCatching {
                                            ClipSyncWire.json.decodeFromString<OneClipEventData>(data.toString())
                                        }.onSuccess { onEvent(it) }
                                        data.clear()
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    activeEventsCall = null
                }
            }
        }

        fun stopEvents() {
            activeEventsCall?.cancel()
        }
    }

    // ── ClipCascade（HTTP 登录＋STOMP over WebSocket，AES-256-GCM） ──

    class ClipCascadeClient(
        private val config: ClipSyncServerConfig,
        baseClient: OkHttpClient = newClient(),
    ) {
        private val cookieJar = MemoryCookieJar()
        private val httpClient: OkHttpClient = baseClient.newBuilder()
            .cookieJar(cookieJar)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        private val wsClient: OkHttpClient = baseClient.newBuilder()
            .cookieJar(cookieJar)
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(30, TimeUnit.SECONDS)
            .build()

        @Volatile
        private var webSocket: WebSocket? = null
        @Volatile
        private var key: SecretKeySpec? = null
        private val connected = AtomicBoolean(false)
        private val closeRequested = AtomicBoolean(false)
        private val connectSignal = CompletableDeferred<Unit>()
        private val closeSignal = CompletableDeferred<Throwable?>()

        private fun url(path: String): String =
            ClipSyncWire.normalizeServerAddress(config.serverAddress) + path

        suspend fun login(): Boolean = withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("username", config.username)
                .add("password", config.password)
                .build()
            val request = Request.Builder().url(url("/login")).post(form).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                // 服务端以 Set-Cookie 会话为准；正文只作辅助判定，不依赖固定字段。
                true
            }
        }

        suspend fun validateSession(): Boolean = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url("/api/validate-session")).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                runCatching {
                    ClipSyncWire.json.decodeFromString<ClipCascadeSessionValidationResponse>(
                        response.bodyStringSmall(),
                    ).valid
                }.getOrDefault(true)
            }
        }

        suspend fun fetchUserInfo(): ClipCascadeUserInfoResponse = withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url("/api/user-info")).get().build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("ClipCascade user-info failed: ${response.code}")
                ClipSyncWire.json.decodeFromString(response.bodyStringSmall())
            }
        }

        /**
         * 建连：登录 → 取 PBKDF2 参数 → 派生密钥 → 开 WebSocket →
         * STOMP CONNECT → 等 CONNECTED（15s 超时）→ SUBSCRIBE。
         * 之后服务端推送的 MESSAGE 帧解密后经 [onMessage] 回调。
         */
        suspend fun connect(onMessage: (ClipCascadePayload) -> Unit) {
            check(connectSignal.isCompleted.not()) { "ClipCascade connection already started" }
            if (!login()) throw IOException("ClipCascade login failed")
            val info = fetchUserInfo()
            val rounds = info.hashRounds.coerceIn(
                ClipCascadeCrypto.MIN_HASH_ROUNDS,
                ClipCascadeCrypto.MAX_HASH_ROUNDS,
            )
            key = ClipCascadeCrypto.deriveKey(config.password, info.salt, rounds)
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(ClipSyncWire.clipCascadeWsUrl(config.serverAddress))
                    .build()
                webSocket = wsClient.newWebSocket(request, object : WebSocketListener() {
                    override fun onOpen(socket: WebSocket, response: Response) {
                        val frame = ClipSyncWire.encodeStompFrame(
                            "CONNECT",
                            mapOf("accept-version" to "1.2", "host" to url("")),
                        )
                        if (!socket.send(frame)) {
                            fail(IOException("Failed to send ClipCascade CONNECT frame"))
                        }
                    }

                    override fun onMessage(socket: WebSocket, text: String) {
                        val frame = ClipSyncWire.parseStompFrame(text) ?: return
                        when (frame.command) {
                            "CONNECTED" -> {
                                val subscribe = ClipSyncWire.encodeStompFrame(
                                    "SUBSCRIBE",
                                    mapOf(
                                        "id" to SUBSCRIPTION_ID,
                                        "destination" to SUBSCRIPTION_DESTINATION,
                                    ),
                                )
                                if (socket.send(subscribe)) {
                                    connected.set(true)
                                    connectSignal.complete(Unit)
                                } else {
                                    fail(IOException("Failed to send ClipCascade SUBSCRIBE frame"))
                                }
                            }
                            "MESSAGE" -> {
                                val payload = runCatching {
                                    val encrypted = ClipSyncWire.json
                                        .decodeFromString<ClipCascadeEncryptedPayload>(frame.body)
                                    val plain = ClipCascadeCrypto.decrypt(key!!, encrypted)
                                    ClipSyncWire.json.decodeFromString<ClipCascadePayload>(plain)
                                }.getOrNull() ?: return
                                onMessage(payload)
                            }
                            "ERROR" -> fail(
                                IOException("ClipCascade STOMP error: ${frame.headers["message"].orEmpty()}"),
                            )
                        }
                    }

                    override fun onClosing(socket: WebSocket, code: Int, reason: String) {
                        socket.close(1000, null)
                    }

                    override fun onClosed(socket: WebSocket, code: Int, reason: String) {
                        if (!closeSignal.isCompleted) {
                            closeSignal.complete(
                                if (closeRequested.get()) null
                                else IOException("ClipCascade websocket closed: $code $reason"),
                            )
                        }
                    }

                    override fun onFailure(socket: WebSocket, t: Throwable, response: Response?) {
                        fail(IOException("ClipCascade websocket failure", t))
                    }
                })
                try {
                    withTimeout(HANDSHAKE_TIMEOUT_MS) { connectSignal.await() }
                } catch (e: Exception) {
                    close()
                    throw IOException("ClipCascade STOMP handshake timed out", e)
                }
            }
        }

        /** 推送一条剪贴板内容：明文 JSON → AES-256-GCM 加密 → STOMP SEND。 */
        fun sendClip(payload: ClipCascadePayload) {
            val socket = webSocket ?: throw IOException("ClipCascade websocket is not connected")
            if (!connected.get()) throw IOException("ClipCascade STOMP handshake is not complete")
            val secret = key ?: throw IOException("ClipCascade key is not derived")
            val plain = ClipSyncWire.json.encodeToString(payload)
            val encrypted = ClipCascadeCrypto.encrypt(secret, plain)
            val body = ClipSyncWire.json.encodeToString(encrypted)
            val frame = ClipSyncWire.encodeStompFrame(
                "SEND",
                mapOf(
                    "destination" to SEND_DESTINATION,
                    "content-length" to body.toByteArray(Charsets.UTF_8).size.toString(),
                ),
                body,
            )
            if (!socket.send(frame)) throw IOException("ClipCascade SEND failed")
        }

        fun close() {
            closeRequested.set(true)
            try {
                webSocket?.send(ClipSyncWire.encodeStompFrame("DISCONNECT"))
            } catch (_: Exception) {
            }
            try {
                webSocket?.close(1000, "close")
            } catch (_: Exception) {
            }
            webSocket = null
            connected.set(false)
        }

        private fun fail(t: Throwable) {
            if (!connectSignal.isCompleted) connectSignal.completeExceptionally(t)
            if (!closeSignal.isCompleted) closeSignal.complete(t)
            close()
        }

        companion object {
            private const val SUBSCRIPTION_ID = "android-clipboard-sync"
            private const val SUBSCRIPTION_DESTINATION = "/user/queue/cliptext"
            private const val SEND_DESTINATION = "/app/cliptext"
            private const val HANDSHAKE_TIMEOUT_MS = 15_000L
        }
    }

    /** 内存 CookieJar：会话 Cookie 只留进程内，不落盘。 */
    class MemoryCookieJar : CookieJar {
        private val store = mutableListOf<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(store) {
                for (cookie in cookies) {
                    store.removeAll { it.name == cookie.name }
                    store.add(cookie)
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(store) {
            val now = System.currentTimeMillis()
            store.filter { it.expiresAt > now && it.matches(url) }
        }
    }
}
