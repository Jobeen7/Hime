// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

import java.io.File
import okhttp3.Call
import okhttp3.OkHttpClient

/**
 * 六处薄封装的共核（D1）：暂存根取不到返回 false；否则清过期暂存、
 * 建暂存区、走 [ResumableDownload.run]、按 [finalize] 落盘、清暂存，
 * 成功返回 true。
 *
 * 各调用方只留自家口径：client / 上限 / 资产大小 / 登记摘要 /
 * 自定义头 / onCall / 错误映射与返回类型。失败抛异常（调用方按
 * 自家口径映射），取消以 CancellationException 穿透；[finalize]
 * 返回 false 时返回 false、暂存保留供下次续传。默认落盘即
 * content.part 改名到目标（与暂存同目录，原子落位）。
 * [publishByCopy] 为 true 时 [ResumableDownload.run] 按 copyTo
 * 兜底预留等体积发布量（仅落盘可能走 copyTo 的调用方用）。
 */
object DownloadToFile {

    suspend fun download(
        client: OkHttpClient,
        url: String,
        target: File,
        maxBytes: Long = ResumableDownload.MAX_BYTES,
        assetSize: Long = 0L,
        expectedSha256: String? = null,
        headers: List<Pair<String, String>> = emptyList(),
        onCall: (Call) -> Unit = {},
        publishByCopy: Boolean = false,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        finalize: (part: File, target: File) -> Boolean = { part, file -> part.renameTo(file) },
    ): Boolean {
        val stagingRoot = target.parentFile ?: return false
        ResumableDownload.pruneStaleStaging(stagingRoot)
        val files = ResumableDownload.ResumableFiles(
            stagingRoot,
            "${ResumableDownload.stableIdFor(target)}.resume",
        )
        ResumableDownload.run(
            client,
            url,
            ResumableAsset(target.name, assetSize, expectedSha256),
            files,
            maxBytes,
            headers = headers,
            onCall = onCall,
            publishByCopy = publishByCopy,
        ) { progress -> onProgress(progress.bytes, progress.total) }
        if (!finalize(files.part, target)) return false
        files.removeStaging()
        return true
    }
}
