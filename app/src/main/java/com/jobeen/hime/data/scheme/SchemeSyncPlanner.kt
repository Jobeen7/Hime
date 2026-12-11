// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/** 同步模式：增量只写新增/修改，全新视为全新安装（未勾选文件不写也不删）。 */
enum class SyncMode { INCREMENTAL, OVERWRITE }

/** 差异规划结果。`local` 为 null = 全新安装，全部远端条目算新增。 */
data class SyncPlan(
    val added: List<SchemeEntry>,
    val modified: List<SchemeEntry>,
    val unchanged: List<SchemeEntry>,
    /** 仅本地文件：只统计，两种模式都不写、不删（远端已删默认保留）。 */
    val removed: List<SchemeEntry>,
) {
    /** 该模式下实际要写的文件。 */
    fun writesFor(mode: SyncMode): List<SchemeEntry> = when (mode) {
        SyncMode.INCREMENTAL -> added + modified
        SyncMode.OVERWRITE -> added + modified + unchanged
    }

    fun writesBytesFor(mode: SyncMode): Long = writesFor(mode).sumOf { it.size }
}

object SchemeSyncPlanner {

    fun plan(remote: List<SchemeEntry>, local: List<SchemeEntry>?): SyncPlan {
        if (local == null) return SyncPlan(remote, emptyList(), emptyList(), emptyList())
        val localByPath = local.associateBy { it.path }
        val added = mutableListOf<SchemeEntry>()
        val modified = mutableListOf<SchemeEntry>()
        val unchanged = mutableListOf<SchemeEntry>()
        for (entry in remote) {
            val old = localByPath[entry.path]
            when (classifySchemeEntry(entry, old)) {
                DiffStatus.ADDED -> added += entry
                DiffStatus.MODIFIED -> modified += entry
                DiffStatus.UNCHANGED -> unchanged += entry
                DiffStatus.LOCAL_ONLY -> Unit // 远端条目永不为 LOCAL_ONLY
            }
        }
        val remotePaths = remote.map { it.path }.toSet()
        val removed = local.filter { it.path !in remotePaths }
        return SyncPlan(added, modified, unchanged, removed)
    }
}
