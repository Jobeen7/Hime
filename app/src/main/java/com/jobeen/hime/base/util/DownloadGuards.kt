package com.jobeen.hime.base.util

/**
 * 大文件下载的共用守卫（E2，语音模型与语法模型下载器共用）：
 * 主 URL 失败后的国内镜像 fallback。判定逻辑是纯函数
 * （[mirrorDownloadUrl]），供单测钉住。余量检查由
 * ResumableDownload.requireSpace 承担，不在此。
 */

// 国内镜像：gh-proxy.com（与主用 gh-proxy.org 同类 GitHub 代理）。
// 2026-11-13 自本机实测：sherpa 资产 Range 请求回 206＋1 字节
// application/octet-stream；RIME-LMDG 语法模型经一次同站 301
// 后同样回 206。ghproxy.cn 同期实测回 text/html（拦截页）、
// mirror.ghproxy.com 不可达，故不选它们。
private const val MIRROR_PROXY_PREFIX = "https://gh-proxy.com/https://github.com/"
private const val PRIMARY_PROXY_PREFIX = "https://gh-proxy.org/https://github.com/"
private const val GITHUB_PREFIX = "https://github.com/"

/**
 * 主下载 URL 的国内镜像候选（纯函数）：只认 GitHub 形态——
 * gh-proxy.org 代理地址与 github.com 直连地址都换成 gh-proxy.com
 * 代理；其它形态（清单服务器给的非 GitHub 链接等）返回 null，
 * 调用方按无镜像处理，不猜。已是镜像地址时同样返回 null，
 * 避免主备来回倒。
 */
internal fun mirrorDownloadUrl(primaryUrl: String): String? {
    val rest = when {
        primaryUrl.startsWith(PRIMARY_PROXY_PREFIX) ->
            primaryUrl.substring(PRIMARY_PROXY_PREFIX.length)
        primaryUrl.startsWith(GITHUB_PREFIX) ->
            primaryUrl.substring(GITHUB_PREFIX.length)
        else -> return null
    }
    if (rest.isEmpty()) return null
    return MIRROR_PROXY_PREFIX + rest
}
