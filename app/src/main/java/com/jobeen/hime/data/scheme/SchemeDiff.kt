// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

enum class DiffStatus { ADDED, MODIFIED, UNCHANGED, LOCAL_ONLY }

data class SchemeDiffItem(
    val path: String,
    val status: DiffStatus,
    val remoteSize: Long,
    val localSize: Long,
)

/** 远端与本地快照逐项比对。sha 为空串时只按大小比对（Release 源无 sha）。 */
object SchemeDiff {

    fun compute(remote: List<SchemeEntry>, local: List<SchemeEntry>?): List<SchemeDiffItem> {
        if (local == null) return remote.map { SchemeDiffItem(it.path, DiffStatus.ADDED, it.size, 0) }
        val localByPath = local.associateBy { it.path }
        val items = mutableListOf<SchemeDiffItem>()
        for (entry in remote) {
            val old = localByPath[entry.path]
            val status = when {
                old == null -> DiffStatus.ADDED
                old.size != entry.size -> DiffStatus.MODIFIED
                entry.sha.isNotEmpty() && old.sha != entry.sha -> DiffStatus.MODIFIED
                else -> DiffStatus.UNCHANGED
            }
            items += SchemeDiffItem(entry.path, status, entry.size, old?.size ?: 0)
        }
        val remotePaths = remote.map { it.path }.toSet()
        for (old in local) {
            if (old.path !in remotePaths) {
                items += SchemeDiffItem(old.path, DiffStatus.LOCAL_ONLY, 0, old.size)
            }
        }
        return items.sortedBy { it.path }
    }
}
