package com.jobeen.hime.base.net

import com.jobeen.hime.base.util.JsonUtil
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

@Serializable
private data class GithubAsset(
    val name: String = "",
    val size: Long = 0,
    val browser_download_url: String = "",
    /** GitHub 资产摘要，格式 "sha256:<hex>"（旧发行版可能缺省为空） */
    val digest: String = "",
)

@Serializable
private data class GithubRelease(
    val tag_name: String = "",
    val prerelease: Boolean = false,
    val html_url: String = "",
    val assets: List<GithubAsset> = emptyList(),
)

/** 检查更新结果 */
sealed interface UpdateCheckResult {
    /** 已是最新版本 */
    data object Latest : UpdateCheckResult

    /** 查询失败（网络/API 异常） */
    data object Failed : UpdateCheckResult

    /**
     * 有新正式版。[apkUrl] 为空表示该发行版没有 APK 资产，或登记
     * 摘要/登记大小缺失而不走应用内下载，调用方退回打开 [pageUrl]
     * 的旧流程。
     */
    data class Available(
        val version: String,
        val apkName: String,
        val apkUrl: String,
        val apkSize: Long,
        val pageUrl: String,
        /** 资产 SHA-256（hex）；GitHub 未提供时为空，此时不走应用内下载（P2-3），只剩大小校验不足以把包送进安装器 */
        val apkSha256: String = "",
    ) : UpdateCheckResult
}

object VersionChecker {
    // /releases/latest 直接返回最新正式版；用列表接口时预览版发得多会把正式版挤出第一页
    private const val LATEST_URL = "https://api.github.com/repos/Jobeen7/Hime/releases/latest"
    private val json = JsonUtil.lenient

    /**
     * 查询 GitHub 上的最新正式发行版（prerelease=false）。
     * 有新版时返回新版号与 APK 直链，供 App 内下载安装，不再跳浏览器。
     *
     * 无已发布正式版时（只有草稿预览，草稿对未登录请求不可见）
     * /releases/latest 返回 404：这不是网络失败，没有可下载的
     * 正式版即报已是最新；真网络/接口失败（其它状态码、超时、
     * 响应损坏）才报失败。
     */
    suspend fun check(currentVersion: String): UpdateCheckResult =
        check(currentVersion) { HttpUtil.getRawText(LATEST_URL) }

    /** [fetch] 可注入的检查入口（供单测喂状态码/响应体，不联网）。 */
    internal suspend fun check(
        currentVersion: String,
        fetch: suspend () -> String,
    ): UpdateCheckResult {
        val latest = try {
            json.decodeFromString<GithubRelease>(fetch())
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpUtil.ApiException) {
            // 404 = 尚无已发布正式版（草稿不可见），不是检查失败。
            return if (e.code == 404) {
                UpdateCheckResult.Latest
            } else {
                UpdateCheckResult.Failed
            }
        } catch (e: Exception) {
            return UpdateCheckResult.Failed
        }
        // latest 接口本不返回预发布；真返回了也只说明无正式版可下。
        if (latest.prerelease) return UpdateCheckResult.Latest
        val version = normalizeVersion(latest.tag_name)
        if (version.isBlank()) return UpdateCheckResult.Failed
        if (compareVersions(version, currentVersion) <= 0) return UpdateCheckResult.Latest
        // 选包确定性（D07）：首选发包产物名，其次第一个 .apk 资产，
        // 不依赖资产在列表里的顺序；只在有直链的资产里选，无 APK
        // 或无直链时 apkUrl 为空，调用方退回打开 Release 页。
        val apkName = com.jobeen.hime.base.update.UpdateApkNaming.selectApkAsset(
            latest.assets.filter { it.browser_download_url.isNotBlank() }.map { it.name },
        )
        val apk = latest.assets.firstOrNull { it.name == apkName }
        val apkSha256 = apk?.digest
            ?.substringAfter("sha256:", "")
            ?.trim()
            ?.takeIf { it.length == 64 }?.lowercase()
            .orEmpty()
        val apkSize = apk?.size ?: 0L
        // P2-3：登记摘要或登记大小任一缺失即不走应用内下载——
        // 只剩一道关卡时不把包送进安装器，apkUrl 留空、调用方退回
        // 打开 Release 页（与无 APK 资产同口径）。
        val apkUrl = if (hasDownloadAnchors(apkSha256, apkSize)) {
            apk?.browser_download_url.orEmpty()
        } else {
            ""
        }
        return UpdateCheckResult.Available(
            version = version,
            apkName = apk?.name.orEmpty(),
            apkUrl = apkUrl,
            apkSize = apkSize,
            pageUrl = trustedPageUrl(latest.html_url),
            apkSha256 = apkSha256,
        )
    }

    /**
     * 应用内下载的校验锚是否齐全（P2-3，供单测）：登记摘要与
     * 登记大小须同时非空，缺一即不走应用内下载。
     */
    internal fun hasDownloadAnchors(sha256: String, size: Long): Boolean =
        sha256.isNotEmpty() && size > 0L

    /**
     * Release 页地址只认本仓库的 https 页面：远端元数据被篡改时，
     * html_url 原样交给 ACTION_VIEW 会跳到任意 URI／其他应用深链。
     * 不合规返回空串，调用方按打开失败处理。
     */
    internal fun trustedPageUrl(raw: String): String {
        val url = raw.trim()
        val prefix = "https://github.com/Jobeen7/Hime/"
        return if (url.startsWith(prefix)) url else ""
    }

    /** "v1.0.11-Hime" -> "1.0.11" */
    private fun normalizeVersion(tag: String): String {
        var v = tag.trim()
        if (v.startsWith("v", ignoreCase = true)) v = v.drop(1)
        val suffix = "-Hime"
        if (v.endsWith(suffix, ignoreCase = true)) v = v.dropLast(suffix.length)
        return v.trim()
    }

    /**
     * 版本号逐段比较（internal 供单测；D 批 B-C2：三份同款比较的正典，
     * WanxiangUpdateManager 与 SchemePackageImport 均转调此处）。
     * 每段取前导数字比大小；数字相等时，有后缀（预发布）者小于无后缀
     * 的正式版（B-L4：此前非数字段一律当 0，"1.1.18-beta" 与
     * "1.1.18" 会判相等，预发布用户收不到正式版提示）；后缀之间按
     * 字典序。纯数字版本号的比较结果与旧口径一致。
     * 开头的 v/V 前缀先脱掉（远端 tag／方案包版本常带 v）；"-Hime"
     * 后缀不在此处脱——VersionChecker 调用方 normalizeVersion 已脱，
     * 其余两路的输入不带该后缀。
     */
    internal fun compareVersions(left: String, right: String): Int {
        fun parts(v: String): List<Pair<Long, String>> =
            v.trim().removePrefix("v").removePrefix("V").split('.', '-', '_')
                .map { seg ->
                    val digits = seg.takeWhile { it.isDigit() }
                    (digits.toLongOrNull() ?: 0L) to seg.substring(digits.length)
                }
        val a = parts(left)
        val b = parts(right)
        for (index in 0 until maxOf(a.size, b.size)) {
            val (an, aSuffix) = a.getOrElse(index) { 0L to "" }
            val (bn, bSuffix) = b.getOrElse(index) { 0L to "" }
            val result = an.compareTo(bn)
            if (result != 0) return result
            if (aSuffix != bSuffix) {
                if (aSuffix.isEmpty()) return 1
                if (bSuffix.isEmpty()) return -1
                val s = aSuffix.compareTo(bSuffix)
                if (s != 0) return s
            }
        }
        return 0
    }
}
