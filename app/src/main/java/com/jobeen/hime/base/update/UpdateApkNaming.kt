// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

/**
 * 应用内更新的 APK 资产命名规则（纯函数，无 IO，可单测）。
 *
 * D07：发包只产一个通用 APK（`app-full-release.apk`，arm64-v8a，
 * 见 `.github/workflows/release.yml`），Release 资产里可能同时有
 * mapping 等非 APK 文件；选包必须确定性，不依赖资产在列表里的顺序。
 * 本地缓存文件名只取版本号的安全字符，防远端版本号带路径穿越。
 */
object UpdateApkNaming {

    /** 发包产物名：Release 资产里的首选。 */
    const val RELEASE_APK_NAME = "app-full-release.apk"

    /** 本地缓存文件名前缀（cacheDir/update/ 下）。 */
    private const val LOCAL_CACHE_PREFIX = "hime"

    /**
     * 从 Release 资产名列表里选 APK：首选发包产物名，其次第一个
     * `.apk` 资产；没有 APK 返回 null（调用方退回打开 Release 页）。
     */
    fun selectApkAsset(assetNames: List<String>): String? {
        if (assetNames.contains(RELEASE_APK_NAME)) return RELEASE_APK_NAME
        return assetNames.firstOrNull { it.endsWith(".apk", ignoreCase = true) }
    }

    /**
     * 应用内下载缓存文件名（不含 ABI 后缀）。版本号只保留
     * `[A-Za-z0-9._-]`，其余字符一律换成 `-`，且不接受空版本
     * （空版本退回固定名，不拼出 `hime-.apk` 之外的歧义）。
     */
    fun localCacheFileName(version: String): String {
        val safe = version.trim()
            .map { ch -> if (ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_') ch else '-' }
            .joinToString("")
            .trim('.', '-', '_')
            .ifBlank { "unknown" }
        return "$LOCAL_CACHE_PREFIX-$safe.apk"
    }
}
