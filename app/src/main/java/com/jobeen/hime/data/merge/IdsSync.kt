// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.base.net.HttpClientFactory
import java.io.File
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * IDS 数据同步（下载 → 读回校验 → 推广 / 回滚）。
 *
 * 流程：取回字节 → [IdsDataManager.verifyBytes]（大小 + SHA-256 + 逐行 IDS
 * 解析 + 条目数下限）→ 写临时文件 → [IdsDataManager.installTemp]
 * （旧 live 先备份）。任一步失败：不动 live、不删备份，返回
 * [Result.Failed] 并附诚实原因码（`download_failed` /
 * `verify_failed:<原因>` / `install_failed` / `not_configured` /
 * `source_not_allowed:<原因>`），调用方（设置页）如实展示，不静默用坏数据。
 *
 * 网络由调用方注入 `fetcher`，便于单测（不联网）与生产（[httpFetch]）
 * 共用同一条校验/回滚链。
 */
object IdsSync {

    /**
     * 默认数据地址（2026-12-01 按源实现核对后填入，非编造）：
     * 上游部件反查插件项目（librime-ids-reverse）仓库里的 IDS 文本源
     * `data/ids_lv1.txt`（master 分支，实测 2,059,601 B；行格式
     * `字<TAB>IDS式`，含 `林 ⿰木木` / `杏 ⿱木口`，解析口径见
     * [IdsLookup.parseIdsLine]，全文件 101,952 条可解析、0 坏行）。
     *
     * 注意与源实现的差别：源实现下载的是同一项目数据编译成的二进制
     * `ids_data.bin`（约 29MB，见 ids-data-v2 发布，SHA-256 已知），由
     * 原生插件 mmap 读取；Hime 没有该原生插件，纯 Kotlin 实现无法消费
     * 该二进制，故下载编译前的同一份上游文本源。白名单主机
     * raw.githubusercontent.com（见 [ModelFetch.ALLOWED_HOSTS]），直下无需确认。
     */
    const val DEFAULT_IDS_URL: String =
        "https://raw.githubusercontent.com/Carlson24/librime-ids-reverse/master/data/ids_lv1.txt"

    const val CONNECT_TIMEOUT_MS = 15_000
    const val READ_TIMEOUT_MS = 60_000

    /** P2-7：手动跟随重定向的最大跳数（防循环重定向耗尽超时）。 */
    const val MAX_REDIRECTS = 5

    /** 重定向目标解析（纯函数，便于单测不联网覆盖）：相对 Location 按当前
     * URL 解析；每跳重验 https + 白名单（与 [ModelFetch.blockedReason]
     * 同口径），跳到白名单外主机或 http 即拒绝（返回 null）。注意：
     * 白名单外来源的用户显式确认只针对 [sync] 校验过的原始 URL，
     * 不继承给重定向目标——重定向须重新确认。 */
    internal fun resolveRedirect(currentUrl: String, location: String): String? {
        if (location.isBlank()) return null
        val resolved = try {
            URL(URL(currentUrl), location).toString()
        } catch (_: Exception) {
            return null
        }
        return if (ModelFetch.blockedReason(resolved) == null) resolved else null
    }

    sealed class Result {
        data class Success(val entries: Int) : Result()
        data class Failed(val reason: String, val keptPrevious: Boolean) : Result()
    }

    /**
     * 同步一次。`sourceConfirmed` 为用户已显式确认白名单外来源（见
     * [ModelFetch.urlAllowedConfirmed]）；未确认的白名单外 https 一律拒绝。
     * `minEntries` 为校验条目数下限（默认 100；单测用小样本时传小值）。
     */
    fun sync(
        url: String,
        dir: File,
        expectedSha256: String? = null,
        sourceConfirmed: Boolean = false,
        minEntries: Int = IdsDataManager.MIN_ENTRIES_DEFAULT,
        fetcher: (String) -> ByteArray?,
    ): Result {
        val live = IdsDataManager.liveFile(dir)
        val keptPrevious = live.exists() && live.length() > 0
        if (url.isBlank()) return Result.Failed("not_configured", keptPrevious)
        val blocked = ModelFetch.blockedReason(url)
        if (blocked != null) {
            val allowed = sourceConfirmed && ModelFetch.urlAllowedConfirmed(url, true)
            if (!allowed) return Result.Failed("source_not_allowed:$blocked", keptPrevious)
        }
        val bytes = try {
            fetcher(url)
        } catch (_: Exception) {
            null
        } ?: return Result.Failed("download_failed", keptPrevious)
        val verified = IdsDataManager.verifyBytes(bytes, expectedSha256, minEntries)
        if (verified is IdsDataManager.VerifyResult.Failed) {
            return Result.Failed("verify_failed:${verified.reason}", keptPrevious)
        }
        val entries = (verified as IdsDataManager.VerifyResult.Ok).entries
        return try {
            val temp = IdsDataManager.tempFile(dir)
            temp.writeBytes(bytes)
            if (!IdsDataManager.installTemp(temp, dir)) {
                val rolledBack = IdsDataManager.rollback(dir)
                Result.Failed("install_failed:rolled_back=$rolledBack", keptPrevious)
            } else {
                Result.Success(entries)
            }
        } catch (e: Exception) {
            val rolledBack = IdsDataManager.rollback(dir)
            Result.Failed(
                "install_failed:${e.javaClass.simpleName}:rolled_back=$rolledBack",
                keptPrevious,
            )
        }
    }

    /**
     * 生产取回器：HTTPS GET，连接 15s / 读取 60s 超时；边读边限流，
     * 超过 [IdsDataManager.MAX_IDS_BYTES] 立即中止并返回 null；
     * 非 200、超时、异常一律返回 null（由 [sync] 判为下载失败）。
     *
     * P2-7：不跟随系统重定向（工厂 `noRedirects()`），
     * 改为手动跟随、每跳经 [resolveRedirect] 重验 https + 白名单：
     * 原始 URL 合规时重定向目标仍可跳到白名单外主机甚至 http，
     * 旧实现只验原始 URL，等同放行任意目标。
     */
    fun httpFetch(url: String): ByteArray? {
        // w5-http G2-D9：第二套 HttpURLConnection 栈并入 OkHttp 工厂；
        // 手动逐跳重定向与 resolveRedirect 重验保留（见 KDoc）。
        // G2-N-P3-B：共享客户端经 newBuilder() 派生定超时，共享同一连接池。
        val client = HttpClientFactory.noRedirectsClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .build()
        var currentUrl = url
        var redirects = 0
        while (true) {
            val request = okhttp3.Request.Builder()
                .url(currentUrl)
                .header("Accept", "text/plain")
                .get()
                .build()
            val response = try {
                client.newCall(request).execute()
            } catch (_: Exception) {
                return null
            }
            response.use { resp ->
                val code = resp.code
                if (code == 301 || code == 302 || code == 303 ||
                    code == 307 || code == 308
                ) {
                    if (redirects >= MAX_REDIRECTS) return null
                    val location = resp.header("Location") ?: return null
                    currentUrl = resolveRedirect(currentUrl, location) ?: return null
                    redirects++
                    return@use
                }
                if (code != 200) return null
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(32 * 1024)
                val stream = resp.body?.byteStream() ?: return null
                try {
                    stream.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size().toLong() > IdsDataManager.MAX_IDS_BYTES) return null
                        }
                    }
                } catch (_: Exception) {
                    return null
                }
                return out.toByteArray()
            }
        }
    }
}
