// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.update

/**
 * 应用内更新的 APK 资产命名规则（纯函数，无 IO，可单测）。
 *
 * D07：发包只产一个通用 APK（`app-full-release.apk`，arm64-v8a，
 * 见 `.github/workflows/release.yml`），Release 资产里可能同时有
 * mapping 等非 APK 文件；选包必须确定性，不依赖资产在列表里的顺序。
 */
object UpdateApkNaming {

    /** 发包产物名：Release 资产里的首选。 */
    const val RELEASE_APK_NAME = "app-full-release.apk"

    /**
     * 从 Release 资产名列表里选 APK：首选发包产物名，其次第一个
     * `.apk` 资产；没有 APK 返回 null（调用方退回打开 Release 页）。
     */
    fun selectApkAsset(assetNames: List<String>): String? {
        if (assetNames.contains(RELEASE_APK_NAME)) return RELEASE_APK_NAME
        return assetNames.firstOrNull { it.endsWith(".apk", ignoreCase = true) }
    }

}
