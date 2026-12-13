// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNames
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.merge.KdfUtil
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * F13 同步线缆格式（纯函数＋线缆模型）：三后端各自的 JSON 结构、地址规范化、
 * STOMP 帧编解码、ClipCascade 的 PBKDF2＋AES-256-GCM 加解密。
 *
 * 协议口径（与参考实现对照过的公开服务端行为）：
 * - SyncClipboard：`{base}SyncClipboard.json`（GET 取、PUT 推，Basic 认证，
 *   ETag/If-None-Match 做增量）；历史 `POST {base}api/history/query`
 *  （表单 page/modifiedAfter）；
 * - OneClip：`GET /api/current`、`POST /api/upload` `{text}`、
 *   `POST /api/upload-image` `{image: base64}`、`GET /api/events`（SSE，
 *   `data:` 行载 JSON `{update, id}`）；
 * - ClipCascade：`POST /login`（表单）→ Cookie 会话，`GET /api/user-info`
 *   取 `{salt, hash_rounds}`，WebSocket `{base}/clipsocket` 上 STOMP，
 *   `SEND /app/cliptext`，订阅 `/user/queue/cliptext`，负载为
 *   `{nonce, ciphertext, tag}`（Base64，AES-256-GCM，密钥由口令＋salt
 *   经 PBKDF2-HmacSHA256 派生）。
 *
 * 本文件不含任何网络调用（见 [ClipSyncTransport]），全部函数均为纯函数，
 * 可在 JVM 单测中直接验证。
 */
object ClipSyncWire {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    /** 传输总上限：任一方向单次经过内存的内容不得超过 32 MiB（防恶意服务端 OOM）。 */
    const val MAX_TRANSFER_BYTES: Long = 32L * 1024 * 1024

    /** HTTP 小文档（登录/会话校验/用户信息）正文上限 1 MiB。 */
    const val MAX_HTTP_BODY_BYTES: Long = 1L * 1024 * 1024

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class SyncClipboardItem(
        @JsonNames("id")
        val id: String = "",
        @SerialName("Type")
        @JsonNames("type")
        val type: String = "Text",
        @SerialName("Text")
        @JsonNames("text", "Clipboard", "value")
        val text: String = "",
        @SerialName("Hash")
        @JsonNames("hash")
        val hash: String = "",
        @SerialName("HasData")
        @JsonNames("hasData")
        val hasData: Boolean = false,
        @SerialName("DataName")
        @JsonNames("dataName", "File")
        val dataName: String = "",
        @SerialName("Size")
        @JsonNames("size")
        val size: Long = 0,
    )

    @OptIn(ExperimentalSerializationApi::class)
    @Serializable
    data class SyncClipboardHistoryRecord(
        @JsonNames("hash", "Hash")
        val hash: String = "",
        @JsonNames("text", "Text")
        val text: String = "",
        @JsonNames("type", "Type")
        val type: String = "Text",
        @JsonNames("createTime", "CreateTime")
        val createTime: String = "",
        @JsonNames("lastModified", "LastModified")
        val lastModified: String = "",
        @JsonNames("version", "Version")
        val version: Int = 0,
        @JsonNames("isDeleted", "IsDeleted")
        val isDeleted: Boolean = false,
    )

    @Serializable
    data class OneClipUploadTextRequest(val text: String)

    @Serializable
    data class OneClipUploadImageRequest(val image: String)

    @Serializable
    data class OneClipUploadResponse(
        val status: String = "",
        val message: String = "",
    )

    @Serializable
    data class OneClipEventData(
        val update: Boolean = false,
        val id: String = "",
    )

    @Serializable
    data class ClipCascadePayload(
        val payload: String = "",
        val type: String = "text",
        val filename: String? = null,
    )

    @Serializable
    data class ClipCascadeEncryptedPayload(
        val nonce: String = "",
        val ciphertext: String = "",
        val tag: String = "",
    )

    @Serializable
    data class ClipCascadeUserInfoResponse(
        val salt: String = "",
        @SerialName("hash_rounds")
        val hashRounds: Int = DEFAULT_HASH_ROUNDS,
    ) {
        companion object {
            const val DEFAULT_HASH_ROUNDS = 664937
        }
    }

    @Serializable
    data class ClipCascadeSessionValidationResponse(val valid: Boolean = false)

    /**
     * 历史游标时间比较：lastModified 在服务端可能是 ISO-8601、epoch 秒／毫秒
     * 或别的文本格式混用，字符串比较会误排游标致漏拉／重拉。能解析成时间戳
     * 的按时间戳比，解析失败回落字符串比（与旧口径一致）。
     * 不用 java.time：minSdk 24 且项目未启用 desugaring，旧设备会缺类崩溃。
     */
    fun parseModifiedMillis(value: String): Long? {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return null
        trimmed.toLongOrNull()?.let { epoch ->
            return when {
                epoch < 0 -> null
                epoch >= 1_000_000_000_000L -> epoch
                epoch >= 1_000_000_000L -> epoch * 1000L
                else -> null
            }
        }
        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                val format = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                format.isLenient = false
                format.timeZone = java.util.TimeZone.getTimeZone("UTC")
                format.parse(trimmed)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    /** 游标比较：两边都能解析成时间戳时按时间戳，否则回落字符串比较。 */
    fun compareModified(a: String, b: String): Int {
        val am = parseModifiedMillis(a)
        val bm = parseModifiedMillis(b)
        if (am != null && bm != null) return am.compareTo(bm)
        return a.compareTo(b)
    }

    /**
     * SyncClipboard 历史分页合并（纯函数）：跳过已删条目、按条目 id 去重、
     * 取最大的 lastModified 作下一轮 modifiedAfter 游标。
     * 去重键与拉取侧的条目 id 口径一致（hash 为空时回退内容哈希）。
     */
    data class MergedHistory(
        val records: List<SyncClipboardHistoryRecord>,
        val maxLastModified: String?,
    )

    fun mergeHistoryRecords(records: List<SyncClipboardHistoryRecord>): MergedHistory {
        val seen = LinkedHashSet<String>()
        val kept = ArrayList<SyncClipboardHistoryRecord>()
        var maxModified: String? = null
        for (record in records) {
            if (record.isDeleted) continue
            // 游标取全部未删条目的最大 lastModified（含去重掉的重复条）：
            // 重复条的新时间戳若不进游标，下一轮 modifiedAfter 会倒回去重拉。
            // 混合时间格式时字符串比较会误排（见 compareModified）。
            val modified = record.lastModified.ifEmpty { record.createTime }
            if (modified.isNotEmpty() && (maxModified == null || compareModified(modified, maxModified) > 0)) {
                maxModified = modified
            }
            val key = record.hash.ifEmpty {
                "h" + sha256Hex16(record.text.toByteArray(Charsets.UTF_8))
            }
            if (!seen.add(key)) continue
            kept.add(record)
        }
        return MergedHistory(kept, maxModified)
    }

    // ── 地址规范化 ──

    /**
     * 明文地址判定：显式 http:// 与 ws://（ws:// 折成 http:// 后同按明文计）；
     * 裸 host 默认 https，不算明文；wss:// / https:// 不算明文。
     */
    fun isPlaintextServerAddress(value: String): Boolean {
        val raw = value.trim()
        return raw.startsWith("ws://", ignoreCase = true) ||
            raw.startsWith("http://", ignoreCase = true)
    }

    /**
     * 与参考实现同口径：裸 host 默认 https；ws(s):// 先折成 http(s):// 再拼路径。
     * 默认拒绝明文：显式 http:// / ws:// 须用户在设置页开启明文开关并确认风险
     * 后才放行（与 WebDAV 的 allowHttp 同口径，见 UserDictPrefs/WebDavSync）；
     * 开关关闭时直接抛错，不发起任何网络调用。
     */
    fun normalizeServerAddress(
        value: String,
        defaultScheme: String = "https",
        allowPlaintext: Boolean = false,
    ): String {
        val raw = value.trim()
        if (raw.isEmpty()) throw IOException("Server address is empty")
        // 地址内嵌 Tab/换行/空格：底层 URL 解析会剥掉控制字符，
        // 内嵌 Tab 的 http 地址能绕过明文判定——含空白/控制字符一律拒。
        if (raw.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            throw IOException("Invalid HTTP(S) server address")
        }
        if (!allowPlaintext && isPlaintextServerAddress(raw)) {
            throw IOException(
                "Plaintext clipboard sync requires explicit opt-in: " +
                    "enable plaintext sync in settings and confirm the risk first",
            )
        }
        val withScheme = when {
            raw.startsWith("wss://", ignoreCase = true) -> "https://" + raw.substring(6)
            raw.startsWith("ws://", ignoreCase = true) -> "http://" + raw.substring(5)
            raw.contains("://") -> raw
            else -> "$defaultScheme://$raw"
        }
        val url = withScheme.toHttpUrlOrNull()
            ?: throw IOException("Invalid HTTP(S) server address")
        // 解析后再验 scheme：不靠前缀判定放行明文。
        if (!allowPlaintext && !url.isHttps) {
            throw IOException(
                "Plaintext clipboard sync requires explicit opt-in: " +
                    "enable plaintext sync in settings and confirm the risk first",
            )
        }
        return url.newBuilder().fragment(null).build().toString().trimEnd('/')
    }

    /** SyncClipboard 的 JSON 文档地址：已含文件名时原样用，否则补 `SyncClipboard.json`。 */
    fun syncClipboardJsonUrl(serverUrl: String, allowPlaintext: Boolean = false): String {
        val url = normalizeServerAddress(serverUrl, allowPlaintext = allowPlaintext)
        if (url.endsWith("SyncClipboard.json", ignoreCase = true)) return url
        return "$url/SyncClipboard.json"
    }

    fun syncClipboardBaseUrl(serverUrl: String, allowPlaintext: Boolean = false): String {
        val jsonUrl = syncClipboardJsonUrl(serverUrl, allowPlaintext)
        return jsonUrl.substringBeforeLast("SyncClipboard.json")
    }

    fun oneClipUrl(serverUrl: String, path: String, allowPlaintext: Boolean = false): String {
        val base = normalizeServerAddress(serverUrl, allowPlaintext = allowPlaintext)
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return base + normalizedPath
    }

    fun clipCascadeWsUrl(serverUrl: String, allowPlaintext: Boolean = false): String {
        val http = normalizeServerAddress(serverUrl, allowPlaintext = allowPlaintext)
        return (if (http.startsWith("https://")) "wss://" + http.substring(8)
        else "ws://" + http.substring(7)) + "/clipsocket"
    }

    /** FNV-1a 32 位十六进制（与本地差分 id 回退口径一致）。 */
    fun fnv1aHex(bytes: ByteArray): String {
        var h = 2166136261u
        for (b in bytes) {
            h = h xor (b.toInt() and 0xFF).toUInt()
            h *= 16777619u
        }
        return "%08x".format(h.toInt())
    }

    /** 本地 id/去重键：内容 SHA-256 前 16 字符（与修订令牌 buildRevision 同口径，32 位 FNV-1a 碰撞会合错条目）。 */
    fun sha256Hex16(bytes: ByteArray): String =
        DigestUtil.sha256Hex(bytes).take(16)

    // ── STOMP 帧（ClipCascade WebSocket） ──

    data class StompFrame(
        val command: String,
        val headers: Map<String, String> = emptyMap(),
        val body: String = "",
    )

    /** 编码：`COMMAND\nheader:value\n\nbody\0`；body 含 NUL 时调用方须先处理（本实现只发文本负载）。 */
    fun encodeStompFrame(command: String, headers: Map<String, String> = emptyMap(), body: String = ""): String {
        val sb = StringBuilder()
        sb.append(command).append('\n')
        for ((k, v) in headers) sb.append(k).append(':').append(v).append('\n')
        sb.append('\n')
        sb.append(body)
        sb.append('\u0000')
        return sb.toString()
    }

    /**
     * 解码：超大帧直接拒绝（防服务端撑爆内存）；头超 64 行、头超 8 KiB、
     * content-length 与实际体长不一致均拒绝。
     */
    fun parseStompFrame(raw: String, maxBodyBytes: Long = MAX_TRANSFER_BYTES): StompFrame? {
        // 先按字符数粗拦：UTF-8 每字符至少 1 字节，字符数已超上限时字节数必超，
        // 直接拒，不先整转字节数组再查（转数组本身就是一次全帧分配）。
        if (raw.length > maxBodyBytes + 8192) return null
        if (raw.toByteArray(Charsets.UTF_8).size > maxBodyBytes + 8192) return null
        val stripped = raw.trimEnd('\u0000')
        val headEnd = stripped.indexOf("\n\n")
        if (headEnd < 0) return null
        val headLines = stripped.substring(0, headEnd).split('\n')
        if (headLines.isEmpty() || headLines.size > 65) return null
        if (headLines.joinToString("\n").toByteArray(Charsets.UTF_8).size > 8192) return null
        val command = headLines[0].trim()
        if (command.isEmpty()) return null
        val headers = LinkedHashMap<String, String>()
        for (line in headLines.drop(1)) {
            val idx = line.indexOf(':')
            if (idx <= 0) return null
            headers[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
        }
        val body = stripped.substring(headEnd + 2)
        val declared = headers["content-length"]?.toLongOrNull()
        if (declared != null) {
            if (declared < 0 || declared > maxBodyBytes) return null
            if (declared != body.toByteArray(Charsets.UTF_8).size.toLong()) return null
        }
        return StompFrame(command, headers, body)
    }

    // ── ClipCascade 加密（PBKDF2-HmacSHA256 → AES-256-GCM） ──

    object ClipCascadeCrypto {
        const val GCM_NONCE_SIZE_BYTES = 16
        const val GCM_TAG_SIZE_BYTES = 16
        const val MIN_HASH_ROUNDS = 100_000
        const val MAX_HASH_ROUNDS = 2_000_000

        // 派生走唯一的 KdfUtil；轮数钳进 [MIN_HASH_ROUNDS, MAX_HASH_ROUNDS]
        //（调用侧 ClipSyncTransport 同样先钳制，见其 connect）。
        fun deriveKey(password: String, salt: String, rounds: Int): SecretKeySpec =
            requireNotNull(
                KdfUtil.deriveKey(
                    password.toCharArray(),
                    salt.toByteArray(Charsets.UTF_8),
                    rounds,
                    KdfUtil.KDF_SHA256,
                    MIN_HASH_ROUNDS,
                    MAX_HASH_ROUNDS,
                ),
            ) { "key derivation failed" }

        /** 加密：随机 16 字节 nonce；返回 nonce/ciphertext/tag（各 Base64，tag 为 GCM 末 16 字节）。
         * Base64 经 [Base64Codec] 注入（生产 Android 实现；JVM 单测注入 JDK 实现，
         * android.util.Base64 在 JVM 单测里只是桩，见 base/speech/cloud/Base64Codec.kt）。 */
        fun encrypt(
            key: SecretKeySpec,
            plaintext: String,
            codec: Base64Codec = AndroidBase64Codec,
        ): ClipCascadeEncryptedPayload {
            val nonce = ByteArray(GCM_NONCE_SIZE_BYTES).also {
                java.security.SecureRandom().nextBytes(it)
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_SIZE_BYTES * 8, nonce))
            val out = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val tag = out.takeLast(GCM_TAG_SIZE_BYTES).toByteArray()
            val ciphertext = out.dropLast(GCM_TAG_SIZE_BYTES).toByteArray()
            return ClipCascadeEncryptedPayload(
                nonce = codec.encodeToString(nonce),
                ciphertext = codec.encodeToString(ciphertext),
                tag = codec.encodeToString(tag),
            )
        }

        /** 解密：密文＋tag 拼回后一次 doFinal，失败抛异常（调用方按同步失败计）。 */
        fun decrypt(
            key: SecretKeySpec,
            payload: ClipCascadeEncryptedPayload,
            codec: Base64Codec = AndroidBase64Codec,
        ): String {
            val nonce = codec.decode(payload.nonce)
            val ciphertext = codec.decode(payload.ciphertext)
            val tag = codec.decode(payload.tag)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_SIZE_BYTES * 8, nonce))
            val plain = cipher.doFinal(ciphertext + tag)
            return String(plain, Charsets.UTF_8)
        }
    }
}
