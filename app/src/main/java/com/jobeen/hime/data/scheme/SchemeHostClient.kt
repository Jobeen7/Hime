// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.base.util.JsonUtil
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import kotlinx.serialization.Serializable
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * GitHub 拉取客户端（OkHttp，同步调用，调用方在 IO 线程执行）。
 *
 * v1 只做 GitHub 公开仓库：token 默认空串，不存 token、不设 token 入口；
 * 私有仓库/限流时的 token 策略见设计文档 §5 未决点。
 * Gitee、镜像开关不在 v1：镜像复用 Hime 现有更新 infra，待设置页接线时再接。
 * 失败统一抛 [SchemeHostException]，message 直接展示给用户。
 */
class SchemeHostClient(
    private val client: OkHttpClient,
    private val token: String = "",
    private val maxDownloadBytes: Long = MAX_DOWNLOAD_BYTES,
    private val maxResponseBytes: Long = MAX_RESPONSE_BYTES,
) {

    class SchemeHostException(message: String) : Exception(message)

    /** 远端文件（tree API 的 blob 条目）。 */
    data class RemoteEntry(val path: String, val size: Long, val sha: String)

    data class ReleaseAssetInfo(val name: String, val downloadUrl: String, val size: Long)

    data class ReleaseInfo(val tag: String, val assets: List<ReleaseAssetInfo>)

    /** probe 候选根：含 *.schema.yaml 的目录，附是否含 default.yaml。 */
    data class ProbeCandidate(val root: String, val hasDefaultYaml: Boolean)

    fun fetchTree(repo: String, branch: String, root: String): List<RemoteEntry> {
        val body = get(treeUrl(repo, branch))
        return parseTree(body, root)
    }

    fun listReleases(repo: String): List<ReleaseInfo> {
        val body = get(releasesUrl(repo))
        return parseReleases(body)
    }

    /** 探测仓库：默认分支 + 全 tree，找含 *.schema.yaml 的目录作候选。 */
    fun probeRepo(repo: String, branch: String = "main"): List<ProbeCandidate> {
        val body = get(treeUrl(repo, branch))
        return parseProbe(body)
    }

    /**
     * raw 直链下载到目标文件（不占 API 限额）：流式写 `.part` 暂存，
     * 完成改名；取消或失败时清理未下完的文件。
     */
    fun downloadRawToFile(
        repo: String,
        branch: String,
        path: String,
        dest: File,
        onProgress: ((Long, Long) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ) {
        val request = buildRequest(rawUrl(repo, branch, path))
        val part = File(dest.parentFile, dest.name + ".part")
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SchemeHostException("下载失败：HTTP ${response.code}（$path）")
                }
                val body = response.body ?: throw SchemeHostException("下载失败：空响应（$path）")
                val total = body.contentLength()
                if (total > maxDownloadBytes) {
                    throw SchemeHostException(
                        "下载失败：文件过大（$total 字节，超过上限 $maxDownloadBytes 字节，$path）",
                    )
                }
                var done = 0L
                FileOutputStream(part).use { out ->
                    val buf = ByteArray(8192)
                    body.byteStream().use { input ->
                        var n: Int
                        while (input.read(buf).also { n = it } >= 0) {
                            if (isCancelled()) throw CancelledException()
                            if (done + n > maxDownloadBytes) {
                                throw SchemeHostException(
                                    "下载失败：文件过大（超过上限 $maxDownloadBytes 字节，$path）",
                                )
                            }
                            out.write(buf, 0, n)
                            done += n
                            onProgress?.invoke(done, total)
                        }
                    }
                }
            }
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
        } catch (e: CancelledException) {
            runCatching { part.delete() }
            runCatching { dest.delete() }
            throw e
        } catch (e: SchemeHostException) {
            runCatching { part.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { part.delete() }
            throw SchemeHostException("下载失败：${e.message}（$path）")
        }
    }

    class CancelledException : Exception("已取消")

    private fun get(url: String): String {
        val request = buildRequest(url)
        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw SchemeHostException("请求失败：HTTP ${response.code}（$url）")
                }
                val body = response.body
                    ?: throw SchemeHostException("请求失败：空响应（$url）")
                return readBodyCapped(body, url)
            }
        } catch (e: SchemeHostException) {
            throw e
        } catch (e: Exception) {
            throw SchemeHostException("请求失败：${e.message}（$url）")
        }
    }

    /** 响应体限长读入内存：超限抛错，不整段无界 string()（G4-M2）。 */
    private fun readBodyCapped(body: okhttp3.ResponseBody, url: String): String {
        val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
        val out = java.io.ByteArrayOutputStream()
        body.byteStream().use { input ->
            val buf = ByteArray(8192)
            var total = 0L
            var n: Int
            while (input.read(buf).also { n = it } >= 0) {
                total += n
                if (total > maxResponseBytes) {
                    throw SchemeHostException(
                        "请求失败：响应过大（超过上限 $maxResponseBytes 字节，$url）",
                    )
                }
                out.write(buf, 0, n)
            }
        }
        return out.toString(charset.name())
    }

    private fun buildRequest(url: String): Request {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }

    companion object {
        /** 单文件下载上限：与词典文件同档 64MiB（G4-M2）。 */
        const val MAX_DOWNLOAD_BYTES = 64L * 1024 * 1024

        /** tree/releases JSON 响应上限（tree API 本身约 7MB 截断，取 16MiB 余量）。 */
        const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024

        private val json = JsonUtil.lenient

        fun treeUrl(repo: String, branch: String): String =
            "https://api.github.com/repos/$repo/git/trees/$branch?recursive=1"

        fun rawUrl(repo: String, branch: String, path: String): String {
            val encoded = path.split('/').joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
            return "https://raw.githubusercontent.com/$repo/$branch/$encoded"
        }

        fun releasesUrl(repo: String): String =
            "https://api.github.com/repos/$repo/releases?per_page=30"

        @Serializable
        private data class TreeNode(
            val path: String = "",
            val type: String = "",
            val size: Long? = null,
            val sha: String? = null,
        )

        @Serializable
        private data class TreeResponse(
            val truncated: Boolean = false,
            val tree: List<TreeNode> = emptyList(),
        )

        /** tree API 解析：root 前缀剥离，只留 blob；truncated 直接报错；size 缺失记 -1。 */
        fun parseTree(text: String, root: String): List<RemoteEntry> {
            val parsed = json.decodeFromString<TreeResponse>(text)
            if (parsed.truncated) throw SchemeHostException("远端文件树被截断，请改用 Release 包拉取")
            val prefix = if (root.isEmpty()) "" else root.trimEnd('/') + "/"
            return parsed.tree
                .filter { it.type == "blob" }
                .filter { prefix.isEmpty() || it.path.startsWith(prefix) }
                .map {
                    RemoteEntry(
                        path = it.path.removePrefix(prefix),
                        size = it.size ?: -1,
                        sha = it.sha ?: "",
                    )
                }
        }

        @Serializable
        private data class ReleaseAssetJson(
            val name: String = "",
            val browser_download_url: String = "",
            val size: Long = 0,
        )

        @Serializable
        private data class ReleaseJson(
            val tag_name: String = "",
            val assets: List<ReleaseAssetJson> = emptyList(),
        )

        /** Release 列表解析：只列 .zip 资产。 */
        fun parseReleases(text: String): List<ReleaseInfo> {
            val parsed = json.decodeFromString<List<ReleaseJson>>(text)
            return parsed.map { release ->
                ReleaseInfo(
                    tag = release.tag_name,
                    assets = release.assets
                        .filter { it.name.endsWith(".zip") }
                        .map { ReleaseAssetInfo(it.name, it.browser_download_url, it.size) },
                )
            }.filter { it.assets.isNotEmpty() }
        }

        /** probe 解析：按 *.schema.yaml 所在目录分组，附是否含 default.yaml。 */
        fun parseProbe(text: String): List<ProbeCandidate> {
            val parsed = json.decodeFromString<TreeResponse>(text)
            if (parsed.truncated) throw SchemeHostException("远端文件树被截断，无法探测")
            val paths = parsed.tree.filter { it.type == "blob" }.map { it.path }.toSet()
            val roots = parsed.tree
                .filter { it.type == "blob" && it.path.endsWith(".schema.yaml") }
                .map { it.path.substringBeforeLast('/', "") }
                .toSet()
            return roots.sortedWith(compareBy({ it.count { c -> c == '/' } }, { it }))
                .map { root ->
                    val defaultPath = if (root.isEmpty()) "default.yaml" else "$root/default.yaml"
                    ProbeCandidate(root, defaultPath in paths)
                }
        }
    }
}
