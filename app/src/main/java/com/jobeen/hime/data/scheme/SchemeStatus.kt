// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File

/** 本地状态：对照清单逐文件比对的结果。 */
data class LocalStatus(
    val checked: Int,
    val modified: List<String>,
    val missing: List<String>,
    val untracked: List<String>,
) {
    val hasChanges: Boolean get() = modified.isNotEmpty() || missing.isNotEmpty() || untracked.isNotEmpty()

    fun summary(): String = when {
        checked == 0 -> "未同步过"
        !hasChanges -> "与清单一致（$checked 个文件）"
        else -> "改过 ${modified.size} 个、缺失 ${missing.size} 个、清单外 ${untracked.size} 个"
    }
}

/** 本地状态检查：对照清单检测本地被改过/缺失/清单外新增的文件。 */
object SchemeStatus {

    fun detect(dir: File, manifest: SchemeManifestData?): LocalStatus {
        if (manifest == null) return LocalStatus(0, emptyList(), emptyList(), emptyList())
        val kind = when (manifest.shaKind) {
            "SHA256" -> SchemeDigest.ShaKind.SHA256
            else -> SchemeDigest.ShaKind.GIT_BLOB_SHA1
        }
        val modified = mutableListOf<String>()
        val missing = mutableListOf<String>()
        for (entry in manifest.files) {
            val file = File(dir, entry.path)
            when {
                !file.isFile -> missing += entry.path
                file.length() != entry.size -> modified += entry.path
                entry.sha.isNotEmpty() && SchemeDigest.of(file, kind) != entry.sha -> modified += entry.path
            }
        }
        val listed = manifest.files.map { it.path }.toSet()
        val untracked = SchemeSnapshot.fromDirectory(dir, kind)
            .map { it.path }
            .filter { it !in listed }
            .filter { it != SchemeManifestStore.FILE_NAME && it != SchemeHistoryStore.FILE_NAME }
            .sorted()
        return LocalStatus(manifest.files.size, modified.sorted(), missing.sorted(), untracked)
    }
}
