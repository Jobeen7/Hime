// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 单条同步历史。 */
@Serializable
data class SchemeHistoryRecord(
    val time: Long,
    val host: String,
    val repo: String,
    val branch: String,
    val root: String,
    val tag: String? = null,
    val asset: String? = null,
    val commit: String? = null,
    val mode: String,
    val disposition: String,
    val written: Int,
    val added: Int,
    val modified: Int,
    val deleted: Int,
    val bytes: Long,
    val failures: List<String> = emptyList(),
    val backupName: String? = null,
)

/** 同步历史（落盘 `.hime-history.json`，最多 30 条，最新在前）。 */
object SchemeHistoryStore {

    const val FILE_NAME = ".hime-history.json"
    const val MAX_RECORDS = 30

    private val json = Json { ignoreUnknownKeys = true }

    fun read(dir: File): List<SchemeHistoryRecord> {
        val file = File(dir, FILE_NAME)
        if (!file.isFile) return emptyList()
        return runCatching {
            json.decodeFromString<List<SchemeHistoryRecord>>(file.readText())
        }.getOrDefault(emptyList())
    }

    fun append(dir: File, record: SchemeHistoryRecord) {
        val kept = (listOf(record) + read(dir)).take(MAX_RECORDS)
        runCatching {
            AtomicFiles.write(File(dir, FILE_NAME), json.encodeToString(kept))
        }
    }
}
