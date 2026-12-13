// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
/** 模型下载/解包守卫（纯函数）：URL白名单、大小上限、zip路径防穿越；不联网不写文件。 */
object ModelFetch {
    /** 单个模型文件大小上限（P3-28：随模型注册表删除迁入此处）。 */
    const val MAX_MODEL_BYTES = 256 * 1024 * 1024
    val ALLOWED_HOSTS = listOf("github.com", "objects.githubusercontent.com", "raw.githubusercontent.com")

    /**
     * 准入失败的具体原因码（null 表示白名单放行）；与 [urlAllowed] 同口径。
     * 非 https 报 SOURCE_NOT_HTTPS；https 但不在白名单报
     * SOURCE_NOT_WHITELISTED（此类来源只有用户显式确认后才可走
     * [urlAllowedConfirmed] 分支，不是直接拒绝）。
     */
    fun blockedReason(url: String): String? = when {
        !url.startsWith("https://") -> "SOURCE_NOT_HTTPS"
        urlAllowed(url) -> null
        else -> "SOURCE_NOT_WHITELISTED"
    }

    fun urlAllowed(url: String): Boolean {
        if (!url.startsWith("https://")) return false
        val host = urlHost(url)
        return host in ALLOWED_HOSTS
    }

    /**
     * 自有/私有 CDN 分支：白名单之外的 https 主机，仅当用户已显式确认
     * 该来源（确认框由调用方在下载前展示，本函数只做纯判定）时才放行。
     * 主机仍须为合法的非空 host（无 scheme、无路径注入、host 段合法）。
     */
    fun urlAllowedConfirmed(url: String, confirmed: Boolean): Boolean {
        if (!confirmed) return urlAllowed(url)
        if (!url.startsWith("https://")) return false
        val host = urlHost(url)
        if (host.isEmpty() || host.contains("://") || host.contains("/")) return false
        return host.matches(Regex("^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$"))
    }

    private fun urlHost(url: String): String {
        // 先剥 userinfo 再取 host：https://github.com:443@evil.example 的
        // 真 host 是 evil.example，手写切分漏剥会把白名单域名误认成 host。
        val authority = url.removePrefix("https://").substringBefore("/")
        if ('@' in authority) return ""
        return authority.substringBefore(":").lowercase()
    }

    fun sizeAllowed(bytes: Long): Boolean = bytes in 1..MAX_MODEL_BYTES
    fun entrySafe(name: String): Boolean {
        if (name.isBlank()) return false
        val n = name.replace('\\', '/')
        return !n.contains("..") && !n.startsWith("/") && !n.contains("://")
    }
    fun destFor(entry: String): String? = if (entrySafe(entry)) "models/" + entry.trim('/') else null
}
