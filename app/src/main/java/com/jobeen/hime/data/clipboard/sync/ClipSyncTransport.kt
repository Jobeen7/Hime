// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import com.jobeen.hime.base.net.BoundedRead
import com.jobeen.hime.base.net.BoundedRead.bodyStringAtMost as sharedBodyStringAtMost
import com.jobeen.hime.base.net.HttpClientFactory
import com.jobeen.hime.base.net.WebDavTransport
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeCrypto
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeEncryptedPayload
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadePayload
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeSessionValidationResponse
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.ClipCascadeUserInfoResponse
import com.jobeen.hime.data.clipboard.sync.ClipSyncWire.OneClipEventData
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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import com.jobeen.hime.base.util.DigestUtil
import java.io.BufferedReader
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
 * 会话结束即关闭。HTTPS 起源绝不静默降级为 HTTP、重定向只跟随同站
 * （[RedirectGuardInterceptor]）。
 * 响应正文一律有界读取，超限即抛错，不让失控服务端撑爆输入法进程。
 */
object ClipSyncTransport {

    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    /**
     * 重定向守卫：HTTPS 请求被重定向到 HTTP 时拒绝（防中间人降级）；
     * 跨站重定向一律拒绝（只跟随同站跳转——307/308 下上传正文会跟随
     * 至重定向目标站，剪贴板内容不得被转交第三方站）。同站同 scheme
     * 跳转与 http→https 升级照常放行。网络拦截器位置：每次跟随跳转
     * 都会再过此处，原始请求取自 [Interceptor.Chain.call]。
     */
    object RedirectGuardInterceptor : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            checkRedirect(chain.call().request().url, chain.request().url)
            return chain.proceed(chain.request())
        }

        /** 纯函数：同站跳转与 http→https 升级放行，其余抛错；供单测直接钉。 */
        internal fun checkRedirect(original: HttpUrl, current: HttpUrl) {
            if (original.isHttps && !current.isHttps) {
                throw IOException("Refusing an HTTPS to HTTP redirect")
            }
            if (original.host != current.host) {
                throw IOException("Refusing a cross-host redirect")
            }
        }
    }

    fun newClient(): OkHttpClient = HttpClientFactory.builder()
        .addNetworkInterceptor(RedirectGuardInterceptor)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS)
        .build()

    fun newStreamingClient(base: OkHttpClient): OkHttpClient = base.newBuilder()
        .readTimeout(0, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .build()

    /** 有界读正文：实现见共享 [BoundedRead]，此处只留 32 MiB 默认上限口径（调用方可显式传参）。 */
    fun Response.bodyStringAtMost(maxBytes: Long = ClipSyncWire.MAX_TRANSFER_BYTES): String =
        sharedBodyStringAtMost(maxBytes)

    /** 有界读小文档正文（登录/会话校验类，1 MiB）。 */
    fun Response.bodyStringSmall(): String =
        bodyStringAtMost(ClipSyncWire.MAX_HTTP_BODY_BYTES)

    // ── SyncClipboard（REST：SyncClipboard.json＋history/query） ──

    class SyncClipboardClient(
        private val config: ClipSyncServerConfig,
        private val client: OkHttpClient = newClient(),
    ) {
        data class FetchResult(val item: SyncClipboardItem?, val revision: String?)

        private val jsonUrl: String get() = ClipSyncWire.syncClipboardJsonUrl(config.serverAddress, config.allowPlaintext)
        private val baseUrl: String get() = ClipSyncWire.syncClipboardBaseUrl(config.serverAddress, config.allowPlaintext)
        private val credential: String get() = Credentials.basic(config.username, config.password)

        /** WebDAV 传输层（PUT/GET/MKCOL/认证，与用户词典同步共用同一份实现；其余协议语义保留在本类）。 */
        private val transport = WebDavTransport(client) { credential }

        suspend fun fetchCurrent(lastRevision: String?): FetchResult = withContext(Dispatchers.IO) {
            val previousEtag = lastRevision
                ?.takeIf { it.startsWith(REVISION_ETAG_PREFIX) }
                ?.removePrefix(REVISION_ETAG_PREFIX)
            val builder = transport.request(jsonUrl)
                .get()
            if (!previousEtag.isNullOrEmpty()) builder.header("If-None-Match", previousEtag)
            transport.execute(builder.build()).use { response ->
                // 404＝服务端确无 current（已确认为空），与网络/鉴权/解析
                // 失败（抛错）区分：调用方据此决定可否无 If-Match 推送。
                if (response.code == 404) {
                    return@withContext FetchResult(null, null)
                }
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

        /**
         * P2-4：推送带 If-Match（取自 [fetchCurrent] 的 ETag revision）：
         * 远端在拉取后又被另一设备改过时服务端回 412，本函数抛
         * [PreconditionFailedException]，调用方重拉再定、绝不盲目覆盖。
         * revision 不是 `etag:` 前缀时（无 ETag 的合成 revision）不发
         * If-Match——服务端无法匹配合成值，发了只会误 412。
         */
        class PreconditionFailedException :
            IOException("SyncClipboard upload precondition failed: 412")

        suspend fun putCurrent(item: SyncClipboardItem, ifMatchRevision: String? = null) =
            withContext(Dispatchers.IO) {
                val body = ClipSyncWire.json.encodeToString(item).toRequestBody(JSON_MEDIA_TYPE)
                val builder = transport.request(jsonUrl).put(body)
                ifMatchRevision
                    ?.takeIf { it.startsWith(REVISION_ETAG_PREFIX) }
                    ?.removePrefix(REVISION_ETAG_PREFIX)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { builder.header("If-Match", it) }
                transport.execute(builder.build()).use { response ->
                    if (response.code == 412) throw PreconditionFailedException()
                    if (!response.isSuccessful) {
                        throw IOException("SyncClipboard upload failed: ${response.code}")
                    }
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
                transport.mkcolQuiet(dirUrl)
                val request = transport.request(fileUrl(baseUrl, fileName))
                    .put(file.asRequestBody(contentType.toMediaType()))
                    .build()
                transport.execute(request).use { response ->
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
                val request = transport.request(fileUrl(baseUrl, dataName)).get().build()
                transport.execute(request).use { response ->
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
            val request = transport.request("${baseUrl}api/history/query")
                .post(form)
                .build()
            transport.execute(request).use { response ->
                if (response.code == 404 || response.code == 405) return@withContext null
                if (!response.isSuccessful) throw IOException("SyncClipboard history query failed: ${response.code}")
                // 历史页正文封顶 8 MiB（每页约 50 条）：20 页全量保留
                // 时总内存有界，不按单次传输上限 32 MiB/页累积。
                ClipSyncWire.json.decodeFromString(
                    response.bodyStringAtMost(8L * 1024 * 1024),
                )
            }
        }

        /**
         * 附件文件 URL：文件名只取 basename 并按路径段编码，
         * 服务端 dataName 含 `?#空格` 不得改写 URL 结构（与 OneClip
         * downloadImage 同口径）；空名/`.`/`..` 直接拒绝。
         */
        internal fun fileUrl(base: String, fileName: String): String {
            val safeName = fileName.substringAfterLast('/').substringAfterLast('\\')
            if (safeName.isEmpty() || safeName == "." || safeName == "..") {
                throw IOException("SyncClipboard file name invalid")
            }
            return (base + "file/").toHttpUrl().newBuilder()
                .addPathSegment(safeName).build().toString()
        }

        suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
            runCatching {
                val request = transport.request(jsonUrl).get().build()
                transport.execute(request).use { it.isSuccessful }
            }.getOrDefault(false)
        }

        /** 无 ETag 时的修订令牌：内容 SHA-256 前 16 字符，避免 32 位 FNV-1a 碰撞漏判远端变化。 */
        fun buildRevision(item: SyncClipboardItem): String =
            REVISION_HASH_PREFIX + DigestUtil.sha256Hex(
                item.hash.ifEmpty { item.text }.toByteArray(Charsets.UTF_8),
            ).take(16)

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

        private fun url(path: String): String =
            ClipSyncWire.oneClipUrl(config.serverAddress, path, config.allowPlaintext)

        companion object {
            /** uploadImageFile 的 JSON 信封两半（纯 ASCII，字符数即字节数）。 */
            private const val IMAGE_JSON_PREFIX = "{\"image\":\""
            private const val IMAGE_JSON_SUFFIX = "\"}"

            /** SSE 单行上限 1 MiB 字符；单事件 data 累积上限见 [ClipSyncWire.MAX_TRANSFER_BYTES]（32 MiB）。 */
            const val MAX_SSE_LINE_CHARS = 1 * 1024 * 1024
        }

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

        /**
         * B5(a) 附件本体上传：流式 Base64 分块编码后以 JSON 发出——文件按
         * 57 KiB（3 的倍数）读满再编码，不整读进内存、不拼 43 MiB 大串；
         * Base64 长度可算，Content-Length 精确给出，不走 chunked。
         * 与 [OneClipUploadImageRequest] 的 kotlinx 序列化口径一致
         * （`{"image":"..."}`，无空格）。
         */
        suspend fun uploadImageFile(file: File) = withContext(Dispatchers.IO) {
            val body = object : okhttp3.RequestBody() {
                override fun contentType() = JSON_MEDIA_TYPE
                override fun contentLength(): Long {
                    val base64Len = (file.length() + 2) / 3 * 4
                    return IMAGE_JSON_PREFIX.length + base64Len + IMAGE_JSON_SUFFIX.length
                }

                override fun writeTo(sink: okio.BufferedSink) {
                    sink.writeUtf8(IMAGE_JSON_PREFIX)
                    ClipAttachmentTransfer.encodeBase64Chunked(file) { chunk ->
                        sink.writeUtf8(chunk)
                    }
                    sink.writeUtf8(IMAGE_JSON_SUFFIX)
                }
            }
            val request = Request.Builder().url(url("/api/upload-image")).post(body).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("OneClip image upload failed: ${response.code}")
            }
        }

        /** 图片本体流式落盘（不整读进内存）；404 返回 false。 */
        suspend fun downloadImageToFile(id: String, destFile: File): Boolean =
            withContext(Dispatchers.IO) {
                // 服务端 dataName 原样拼 path 会改写路径（../、?、#）：与 downloadFile
                // 同口径先取 basename，再按路径段编码；空名／"."／".." 直接拒，
                // 不让服务端字符串改写 URL 结构。
                val safeId = id.substringAfterLast('/').substringAfterLast('\\')
                if (safeId.isEmpty() || safeId == "." || safeId == "..") {
                    throw IOException("OneClip image name invalid")
                }
                val imageUrl = url("/api/image").toHttpUrl().newBuilder()
                    .addPathSegment(safeId).build()
                val request = Request.Builder().url(imageUrl).get().build()
                client.newCall(request).execute().use { response ->
                    if (response.code == 404) return@withContext false
                    if (!response.isSuccessful) {
                        throw IOException("OneClip image download failed: ${response.code}")
                    }
                    val body = response.body ?: return@withContext false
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
                    true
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
                        readSseEvents(reader, onEvent)
                    }
                } finally {
                    activeEventsCall = null
                }
            }
        }

        fun stopEvents() {
            activeEventsCall?.cancel()
        }

        /**
         * SSE 事件循环（供单测直接喂行）：单行超 [maxLineChars] 或单事件
         * data 累积超 [maxEventBytes] 即抛错断开，由调用方按同步失败计。
         */
        internal suspend fun readSseEvents(
            reader: BufferedReader,
            onEvent: (OneClipEventData) -> Unit,
            maxLineChars: Int = MAX_SSE_LINE_CHARS,
            maxEventBytes: Long = ClipSyncWire.MAX_TRANSFER_BYTES,
        ) {
            val data = StringBuilder()
            while (true) {
                coroutineContext.ensureActive()
                val line = BoundedRead.readBoundedLine(reader, maxLineChars) ?: break
                when {
                    line.startsWith("data:") -> {
                        val chunk = line.removePrefix("data:").trimStart()
                        if (data.length.toLong() + chunk.toByteArray(Charsets.UTF_8).size > maxEventBytes) {
                            throw IOException("OneClip SSE event exceeds limit: $maxEventBytes")
                        }
                        data.append(chunk)
                    }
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

    }

    // ── ClipCascade（HTTP 登录＋STOMP over WebSocket，AES-256-GCM） ──

    class ClipCascadeClient(
        private val config: ClipSyncServerConfig,
        baseClient: OkHttpClient = newClient(),
        private val cookieJar: CookieJar = MemoryCookieJar(),
    ) {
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
            ClipSyncWire.normalizeServerAddress(
                config.serverAddress,
                allowPlaintext = config.allowPlaintext,
            ) + path

        suspend fun login(): Boolean = withContext(Dispatchers.IO) {
            val form = FormBody.Builder()
                .add("username", config.username)
                .add("password", config.password)
                .build()
            val request = Request.Builder().url(url("/login")).post(form).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                // 服务端以 Set-Cookie 会话为准：任意 2xx 即判成功会把非目标
                // 服务的 200 垃圾正文也当登录成功，失败延后到取用户信息才暴露。
                // 登录成功须确认 CookieJar 里已种下会话 Cookie。
                cookieJar.loadForRequest(request.url).isNotEmpty()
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
                }.getOrDefault(false)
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
                    .url(ClipSyncWire.clipCascadeWsUrl(config.serverAddress, config.allowPlaintext))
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
                        // 先按字符数粗拦再解析：超限帧直接丢弃，不进 parseStompFrame
                        // 做头解析与体复制（WebSocket 已整帧到货，解析前不再多分配）。
                        if (text.length > ClipSyncWire.MAX_TRANSFER_BYTES + 8192) {
                            // 超限帧已整帧到货（OkHttp 无帧长上限配置）：
                            // 立即断开，防服务端连发超大帧反复撑内存。
                            socket.close(1009, "message too big")
                            return
                        }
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
                            // 服务端可控的 message 文本绝不进异常／日志，只记固定码。
                            "ERROR" -> fail(
                                IOException("ClipCascade STOMP error: stomp_error"),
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
