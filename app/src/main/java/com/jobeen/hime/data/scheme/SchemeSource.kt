// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/** 同步来源：Git 仓库或 Release 资产（v1 只做 GitHub 公开仓库，见 [SchemeHostClient]）。 */
sealed interface SchemeSource {
    data class GitRepo(
        val host: String,
        val repo: String,
        val branch: String,
        val root: String,
    ) : SchemeSource

    data class ReleaseAsset(
        val host: String,
        val repo: String,
        val tag: String,
        val assetName: String,
        val downloadUrl: String,
    ) : SchemeSource

    /** 清单里存的来源串。 */
    fun toManifestSource(): String = when (this) {
        is GitRepo -> "git:$host/$repo@$branch" + if (root.isNotEmpty()) "::$root" else ""
        is ReleaseAsset -> "release:$repo@$tag"
    }
}
