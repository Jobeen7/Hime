// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import com.jobeen.hime.base.util.DigestUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.UUID

/**
 * 断点续传下载（C14）：方案包与语法模型的大文件下载。
 *
 * 断点续传下载（强 ETag 校验 + 检查点 + Range 续传 + SHA-256 验全），
 * Hime 原生命名；调用形态用与万象更新管理器一致的同步 OkHttp
 * execute（本管理器其余下载路径全是阻塞式 execute，不另起一套异步形态）。
 *
 * 续传规则：
 * - 只有强 ETag（双引号包裹的可打印 ASCII）才允许在已有半成品后
 *   追加；弱 ETag / 无 ETag 一律从头下；
 * - 206 的 Content-Range 起点/终点/总量任一对不上即拒，不拼错位数据；
 * - 416 或版本变化（ETag 变了）时删半成品、同一调用内从头重试一次，
 *   第二次仍遇此两类才抛错，不静默拼旧数据；
 * - 完成时全量 SHA-256 校验（有登记摘要时），对不上即拒；
 * - 检查点经 tmp + fsync + rename 原子落盘，半成品与检查点同在
 *   `<目标名>.resume/` 暂存目录内，成功后由调用方把 content.part
 *   改名到目标位置、再清暂存目录；失败时暂存目录保留，下次
 *   同一目标复用同一 id 继续续传。
 */
open class InvalidDownload(message: String) : IOException(message)

/** run() 的 HTTP 失败：带状态码（消息沿用 "Download HTTP <码>"，既有按消息取码的调用方不受影响）。 */
class DownloadHttpException(val code: Int) : IOException("Download HTTP $code")

/** run() 的超限失败：声明或实际体积超过 maxBytes。 */
class DownloadTooLargeException(message: String) : InvalidDownload(message)

/** run() 的不完整失败：流提前结束、空包，或服务端送出超过声明总量的字节。 */
class DownloadIncompleteException(message: String) : IOException(message)

data class ResumableAsset(
    val name: String,
    val sizeBytes: Long,
    val sha256: String?,
)

data class ResumeProgress(val bytes: Long, val total: Long)

@Serializable
data class ResumeCheckpoint(
    val etag: String? = null,
    val total: Long? = null,
    val verified: Boolean = false,
    val actualSha256: String? = null,
    /** 来源绑定：URL+资产名/大小/期望摘要的哈希，换来源即作废暂存。 */
    val sourceKey: String? = null,
)

object ResumableDownload {

    const val MAX_BYTES = 512L * 1024 * 1024

    /** 检查点“最近写过”的窗口：1 小时内写过检查点的暂存目录不被清扫。 */
    const val CHECKPOINT_RECENT_MILLIS: Long = 60L * 60 * 1000

    /** 暂存目录名的稳定 id：同一目标文件跨次运行复用同一目录才能续传。 */
    fun stableIdFor(target: File): String =
        UUID.nameUUIDFromBytes(target.absolutePath.toByteArray(Charsets.UTF_8)).toString()

    /** 来源绑定键：URL+资产名/大小/期望摘要的哈希（run 与暂存送回共用同一口径）。 */
    fun sourceKeyFor(url: String, asset: ResumableAsset): String =
        DigestUtil.sha256Hex(
            "$url\n${asset.name}\n${asset.sizeBytes}\n${asset.sha256?.lowercase().orEmpty()}"
                .toByteArray(Charsets.UTF_8),
        )

    /**
     * 一次下载的暂存区：`<root>/<id>/` 下的 content.part + checkpoint.json。
     * 只认本目录内的两个固定文件名，不递归、不跟随链接。
     */
    class ResumableFiles(root: File, id: String) {
        val directory = File(root, id)
        val part: File get() = File(directory, "content.part")
        private val checkpoint: File get() = File(directory, "checkpoint.json")

        fun prepare() {
            if (!directory.isDirectory && !directory.mkdirs()) {
                throw IOException("Cannot prepare download staging")
            }
        }

        fun read(): ResumeCheckpoint {
            val file = checkpoint
            if (!file.isFile) return ResumeCheckpoint()
            return try {
                if (file.length() > 32 * 1024) throw IOException("Download checkpoint exceeds limit")
                Json.decodeFromString(file.readText())
            } catch (e: Exception) {
                // 检查点损坏（磁盘损坏/降级后的未知字段/超限）：按空检查点
                // 从头重下，不让一次损坏的检查点把之后每次续传都钉死在
                // 同一次失败上；原子写只降概率，不兜底这条路径。
                Timber.w(e, "Download checkpoint unreadable, restarting from scratch")
                ResumeCheckpoint()
            }
        }

        fun write(state: ResumeCheckpoint) {
            prepare()
            val tmp = File(directory, "checkpoint.json.tmp")
            java.io.FileOutputStream(tmp).use { out ->
                out.write(Json.encodeToString(state).toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (!tmp.renameTo(checkpoint)) throw IOException("Cannot persist download checkpoint")
        }

        /** 最近一次检查点写入时间（0＝无检查点），供 pruneStaleStaging 判活跃度。 */
        fun checkpointLastModified(): Long =
            checkpoint.takeIf { it.isFile }?.lastModified() ?: 0L

        fun requireSpace(additional: Long, available: Long = directory.usableSpace) {
            if (additional < 0 || available - additional < 32L * 1024 * 1024) {
                throw InvalidDownload("Insufficient storage for download and publication")
            }
        }

        fun removeStaging() {
            part.delete()
            checkpoint.delete()
            File(directory, "checkpoint.json.tmp").delete()
            directory.delete()
        }
    }

    /** 删除 [root] 下超过 [maxAgeMillis] 未动的 `*.resume` 暂存目录（下载入口处调用）。 */
    fun pruneStaleStaging(root: File, maxAgeMillis: Long = 7L * 24 * 60 * 60 * 1000) {
        val now = System.currentTimeMillis()
        root.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name.endsWith(".resume")) {
                // 活跃度按内容／检查点文件的 mtime 判，不按目录 mtime：目录 mtime
                // 不随文件写入更新，超长下载进行中也可能被另一路入口误删。
                // 1 小时内写过检查点的目录一律跳过（不管 maxAge 多小）。
                val files = ResumableFiles(root, dir.name)
                if (now - files.checkpointLastModified() < CHECKPOINT_RECENT_MILLIS) return@forEach
                val lastActivity = maxOf(
                    files.part.lastModified(),
                    files.checkpointLastModified(),
                    dir.lastModified(),
                )
                if (now - lastActivity > maxAgeMillis) {
                    files.removeStaging()
                }
            }
        }
    }

    fun digest(file: File, max: Long = MAX_BYTES): String =
        file.inputStream().use { digest(it, max) }

    fun digest(input: java.io.InputStream, max: Long): String =
        // B-C6：流式循环收敛到 DigestUtil.sha256HexBounded；超限异常
        // 的类型与文案保持旧口径（DownloadTooLargeException）。
        DigestUtil.sha256HexBounded(input, max) {
            throw DownloadTooLargeException("Download exceeds limit")
        }

    private fun strongEtag(value: String?) = value?.takeIf {
        it.length in 2..1024 && it.first() == '"' && it.last() == '"' &&
            it.substring(1, it.lastIndex).all { c -> c.code in 0x21..0x7e && c != '"' }
    }

    /**
     * 下载 [url] 到 [files] 的 content.part，成功返回（调用方自行
     * 改名落盘）；失败抛 [IOException]/[InvalidDownload]，
     * 半成品与检查点保留供下次续传；取消以 [CancellationException]
     * 穿透，不吞成失败。[onCall] 在请求发出前交出在途调用，
     * 供调用方从外部取消（如应用更新的取消按钮）。[headers] 为
     * 调用方自定义请求头（如方案下载的鉴权头），在默认头之后、
     * 续传头之前写入。进度在开始/每 256KB/完成时回调。
     * [publishByCopy]：落盘走 copyTo 兜底（如应用更新 rename
     * 失败后复制）时为 true，预留须含等体积发布量；只改名落盘
     * 时为 false，只预留待下体积——改名不占额外空间，等体积
     * 预留会在近满存储上误拒续传（P2-8）。
     */
    /**
     * 跨 host 重定向时剥掉调用方自定义头（如鉴权头）：OkHttp 只剥
     * Authorization，任意自定义头会原样发给重定向目标。网络拦截器
     * 对每一跳请求都生效，host 与原始 URL 不同即剥。
     */
    internal fun stripCrossHostHeaders(
        request: Request,
        originalHost: String,
        headerNames: List<String>,
    ): Request {
        if (request.url.host == originalHost || headerNames.isEmpty()) return request
        val builder = request.newBuilder()
        headerNames.forEach { builder.removeHeader(it) }
        return builder.build()
    }

    private fun clientWithHeaderGuard(
        client: OkHttpClient,
        request: Request,
        headers: List<Pair<String, String>>,
    ): OkHttpClient {
        if (headers.isEmpty()) return client
        val names = headers.map { it.first }
        val originalHost = request.url.host
        return client.newBuilder().addNetworkInterceptor { chain ->
            chain.proceed(stripCrossHostHeaders(chain.request(), originalHost, names))
        }.build()
    }

    suspend fun run(
        client: OkHttpClient,
        url: String,
        asset: ResumableAsset,
        files: ResumableFiles,
        maxBytes: Long = MAX_BYTES,
        headers: List<Pair<String, String>> = emptyList(),
        onCall: (okhttp3.Call) -> Unit = {},
        publishByCopy: Boolean = false,
        // onProgress 必须在最后：调用方多用尾随 lambda 传进度；
        // publishByCopy 在它之后时尾随 lambda 会绑到 Boolean 参数上编译失败
        //（#218 CI：compileFullDebugKotlin，5 处调用点同错）。
        onProgress: (ResumeProgress) -> Unit = {},
    ) {
        require(asset.sizeBytes in 0..maxBytes) { "Asset exceeds download limit" }
        val expectedHash = asset.sha256?.lowercase()?.also {
            require(it.matches(Regex("[0-9a-f]{64}"))) { "Invalid asset checksum" }
        }
        files.prepare()
        var state = files.read()
        // 检查点绑定来源：同一目标改下别的 URL/资产时，旧暂存不得
        // 被当作新下载结果。无 sourceKey 的旧检查点只认期望摘要
        // 钉住的快速路径，续传则在本次写入时补绑来源。
        val sourceKey = sourceKeyFor(url, asset)
        val sourceTrusted = state.sourceKey == sourceKey
        if (state.sourceKey != null && !sourceTrusted) {
            files.part.delete()
            state = ResumeCheckpoint(sourceKey = sourceKey)
            files.write(state)
        }
        if (state.verified && files.part.isFile && files.part.length() == state.total &&
            (asset.sizeBytes == 0L || files.part.length() == asset.sizeBytes) &&
            digest(files.part, maxBytes) == state.actualSha256 &&
            (expectedHash == null || state.actualSha256 == expectedHash) &&
            (sourceTrusted || expectedHash != null)
        ) {
            return
        }
        if (files.part.isFile && expectedHash != null && files.part.length() == asset.sizeBytes &&
            digest(files.part, maxBytes) == expectedHash
        ) {
            files.write(
                state.copy(
                    verified = true,
                    total = files.part.length(),
                    actualSha256 = expectedHash,
                    sourceKey = sourceKey,
                ),
            )
            return
        }
        if (state.sourceKey == null) state = state.copy(sourceKey = sourceKey)
        // 416 / 版本变化（206 回的 ETag 与检查点不符）：清暂存后同一调用内
        // 从 offset 0 重试一次；第二次仍遇此两类才抛错——用户不须手动再点一次，
        // 镜像 fallback 主备 ETag 不同时同样不再直接失败。
        var restarted = false
        var restartRequested: Boolean
        do {
            restartRequested = false
            val validator = strongEtag(state.etag)
            val offset = if (validator != null && files.part.isFile && files.part.length() <= maxBytes) {
                files.part.length()
            } else {
                0L
            }
            val request = Request.Builder().url(url)
                .header("User-Agent", "hime-update")
                .header("Accept-Encoding", "identity").apply {
                    // 调用方自定义头（如方案下载的鉴权头）后加，可覆盖上面两项
                    // 默认头；续传的 Range/If-Range 在其后写，始终优先。
                    headers.forEach { (name, value) -> header(name, value) }
                    if (offset > 0) {
                        header("Range", "bytes=$offset-")
                        header("If-Range", validator!!)
                    }
                }.build()
            val call = clientWithHeaderGuard(client, request, headers).newCall(request)
            onCall(call)
            call.execute().use { reply ->
                if (reply.code == 416) {
                    files.part.delete()
                    state = state.copy(etag = null, verified = false, actualSha256 = null)
                    files.write(state)
                    if (restarted) throw IOException("Server rejected the saved download range; restarting")
                    restarted = true
                    restartRequested = true
                    return@use
                }
                if (!reply.isSuccessful) {
                    throw DownloadHttpException(reply.code)
                }
                if (reply.header("Content-Encoding")?.let { !it.equals("identity", true) } == true) {
                    throw InvalidDownload("Unexpected content encoding")
                }
                val body = reply.body ?: throw IOException("Empty download response")
                val rawEtag = reply.header("ETag")
                val etag = strongEtag(rawEtag)
                val start: Long
                val total: Long
                if (reply.code == 206) {
                    val range = Regex("bytes (\\d+)-(\\d+)/(\\d+)")
                        .matchEntire(reply.header("Content-Range").orEmpty())
                        ?: throw InvalidDownload("Invalid Content-Range")
                    val first = range.groupValues[1].toLongOrNull()
                        ?: throw InvalidDownload("Invalid range start")
                    val last = range.groupValues[2].toLongOrNull()
                        ?: throw InvalidDownload("Invalid range end")
                    total = range.groupValues[3].toLongOrNull()
                        ?: throw InvalidDownload("Invalid range total")
                    if (offset == 0L || first != offset || last < first || last != total - 1 ||
                        (body.contentLength() >= 0 && body.contentLength() != last - first + 1)
                    ) {
                        throw InvalidDownload("Unexpected download range")
                    }
                    if (rawEtag != null && rawEtag != validator) {
                        files.part.delete()
                        state = state.copy(etag = null, verified = false, actualSha256 = null)
                        files.write(state)
                        if (restarted) throw IOException("Download version changed; restarting")
                        restarted = true
                        restartRequested = true
                        return@use
                    }
                    start = offset
                } else {
                    if (reply.code != 200) throw InvalidDownload("Unexpected download response")
                    start = 0L
                    total = body.contentLength().takeIf { it >= 0 } ?: asset.sizeBytes
                }
                if (total > maxBytes) {
                    throw DownloadTooLargeException("Download size differs from release metadata")
                }
                if (total < start ||
                    (asset.sizeBytes > 0 && total > 0 && total != asset.sizeBytes)
                ) {
                    throw InvalidDownload("Download size differs from release metadata")
                }
                // 改名落盘不占额外空间，只预留待下体积；仅 copyTo
                // 兜底的调用方另需等体积发布量（见 publishByCopy）。
                files.requireSpace(
                    (total - start).coerceAtLeast(0) + if (publishByCopy) total else 0L,
                )
                state = state.copy(
                    etag = etag ?: if (start > 0) validator else null,
                    total = total.takeIf { it > 0 },
                    verified = false,
                    actualSha256 = null,
                )
                files.write(state)
                var downloaded = start
                var reported = start
                var sampledAt = System.nanoTime()
                var spaceCheckedAt = start
                onProgress(ResumeProgress(start, total))
                RandomAccessFile(files.part, "rw").use { destination ->
                    if (start == 0L) destination.setLength(0)
                    destination.seek(start)
                    body.byteStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            downloaded += n
                            if (downloaded > maxBytes) {
                                throw DownloadTooLargeException("Download exceeds declared size")
                            }
                            if (total > 0 && downloaded > total) {
                                throw DownloadIncompleteException("Download exceeds declared size")
                            }
                            destination.write(buffer, 0, n)
                            // 流式进度：256KB 一报（与直下旧口径同阈值），完成时另有一报。
                            if (downloaded - reported >= 256 * 1024) {
                                onProgress(ResumeProgress(downloaded, total))
                                reported = downloaded
                            }
                            if (downloaded - spaceCheckedAt >= 1024 * 1024) {
                                files.requireSpace(
                                    if (total > 0) {
                                        total - downloaded + if (publishByCopy) total else 0L
                                    } else {
                                        downloaded
                                    },
                                )
                                spaceCheckedAt = downloaded
                            }
                            val now = System.nanoTime()
                            if (now - sampledAt >= 1_000_000_000L) {
                                destination.fd.sync()
                                sampledAt = now
                            }
                        }
                    }
                    currentCoroutineContext().ensureActive()
                    destination.fd.sync()
                }
                if (downloaded == 0L || (total > 0 && downloaded != total) ||
                    (asset.sizeBytes > 0 && downloaded != asset.sizeBytes)
                ) {
                    throw DownloadIncompleteException("Incomplete download")
                }
                // 落盘前的最后一次余量检查：只为 copyTo 兜底预留等体积；
                // 改名落盘不占额外空间，不再以此误拒近满存储上的下载。
                if (publishByCopy) files.requireSpace(downloaded)
                val actualDigest = digest(files.part, maxBytes)
                if (expectedHash != null && actualDigest != expectedHash) {
                    // 摘要对不上说明半成品内容已坏（非续传可修复）：清掉，
                    // 下次从头下；否则每次续传都会在同一位置再次校验失败。
                    files.part.delete()
                    files.write(state.copy(etag = null, verified = false, actualSha256 = null))
                    throw InvalidDownload("Download checksum mismatch")
                }
                files.write(state.copy(total = downloaded, verified = true, actualSha256 = actualDigest))
                onProgress(ResumeProgress(downloaded, downloaded))
            }
        } while (restartRequested)
    }
}
