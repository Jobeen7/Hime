// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 同步清单条目（与快照同一形状）。 */
@Serializable
data class ManifestFile(
    val path: String,
    val size: Long,
    val sha: String,
)

/** 同步清单（落盘 `.hime-scheme.json`，文件名避开源品牌标识）。 */
@Serializable
data class SchemeManifestData(
    val version: Int = 1,
    val source: String,
    val shaKind: String,
    val lastCommit: String? = null,
    val updatedAt: Long,
    val files: List<ManifestFile>,
)

/** 同步清单读写：临时文件 + rename 原子写；损坏/缺失/版本未知按未安装处理。 */
object SchemeManifestStore {

    const val FILE_NAME = ".hime-scheme.json"
    const val CURRENT_VERSION = 1

    private val json = Json { ignoreUnknownKeys = true }

    fun build(
        source: SchemeSource,
        commit: String?,
        files: List<SchemeEntry>,
        shaKind: String,
    ): SchemeManifestData = SchemeManifestData(
        version = CURRENT_VERSION,
        source = source.toManifestSource(),
        shaKind = shaKind,
        lastCommit = commit,
        updatedAt = System.currentTimeMillis(),
        files = files.map { ManifestFile(it.path, it.size, it.sha) },
    )

    fun read(dir: File): SchemeManifestData? {
        val file = File(dir, FILE_NAME)
        if (!file.isFile) return null
        return runCatching {
            val data = json.decodeFromString<SchemeManifestData>(file.readText())
            if (data.version != CURRENT_VERSION) null else data
        }.getOrNull()
    }

    /** 原子写，失败返回 false（旧清单原样保留）。 */
    fun write(dir: File, manifest: SchemeManifestData): Boolean = runCatching {
        AtomicFiles.write(File(dir, FILE_NAME), json.encodeToString(manifest))
        true
    }.getOrDefault(false)
}
