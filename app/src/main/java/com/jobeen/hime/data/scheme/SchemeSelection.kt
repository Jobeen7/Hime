// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

/** 放置方式：A 保持仓库相对路径；B 直接落到目标根。 */
enum class Placement { REPO_PATH, FLAT }

/** 挑取树节点（目录或文件），目录 size 为子树字节和。 */
data class SchemeNode(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val children: List<SchemeNode>,
    val size: Long,
)

/** 挑取器模型：建树、默认勾选、A/B 路径映射、B 放置重名冲突处理。 */
object SchemeSelection {

    fun buildTree(entries: List<SchemeEntry>): SchemeNode {
        val root = NodeBuilder("", "")
        for (entry in entries.sortedBy { it.path }) {
            val parts = entry.path.split('/')
            var cur = root
            for (i in parts.indices) {
                val isLast = i == parts.lastIndex
                val childPath = parts.take(i + 1).joinToString("/")
                val existing = cur.children[childPath]
                if (existing != null) {
                    cur = existing
                } else {
                    val node = NodeBuilder(parts[i], childPath)
                    cur.children[childPath] = node
                    cur = node
                }
                if (isLast) {
                    cur.size = entry.size
                    cur.isFile = true
                }
            }
        }
        return root.toNode()
    }

    private class NodeBuilder(val name: String, val path: String) {
        val children = linkedMapOf<String, NodeBuilder>()
        var size: Long = 0
        var isFile: Boolean = false

        fun toNode(): SchemeNode {
            val kids = children.values
                .sortedWith(compareBy({ it.isFile }, { it.name }))
                .map { it.toNode() }
            val total = if (isFile) size else kids.sumOf { it.size }
            return SchemeNode(name, path, !isFile, kids, total)
        }
    }

    /** 默认勾选：增量只勾新增/修改（R2：无差异时不静默，调用方须提示“已是最新”）；全新全勾。 */
    fun defaultSelection(diff: List<SchemeDiffItem>, mode: SyncMode): Set<String> = when (mode) {
        SyncMode.INCREMENTAL -> diff
            .filter { it.status == DiffStatus.ADDED || it.status == DiffStatus.MODIFIED }
            .map { it.path }.toSet()
        SyncMode.OVERWRITE -> diff
            .filter { it.status != DiffStatus.LOCAL_ONLY }
            .map { it.path }.toSet()
    }

    /** 远端路径 → 目标相对路径。 */
    fun mapPaths(selected: Set<String>, placement: Placement): Map<String, String> =
        selected.associateWith { path ->
            when (placement) {
                Placement.REPO_PATH -> path
                Placement.FLAT -> path.substringAfterLast('/')
            }
        }

    /**
     * B 放置重名冲突：rename=true 时自动加序号改名，false 时跳过。
     * 返回（最终映射，跳过的远端路径）。
     */
    fun resolveFlatConflicts(
        mapped: Map<String, String>,
        existing: Set<String>,
        rename: Boolean,
    ): Pair<Map<String, String>, List<String>> {
        val taken = existing.toMutableSet()
        val out = linkedMapOf<String, String>()
        val skipped = mutableListOf<String>()
        for ((source, target) in mapped) {
            if (target !in taken) {
                out[source] = target
                taken += target
            } else if (rename) {
                val renamed = renameWithIndex(target, taken)
                out[source] = renamed
                taken += renamed
            } else {
                skipped += source
            }
        }
        return out to skipped
    }

    /** `a.yaml` → `a (1).yaml`，已占则序号递增。 */
    fun renameWithIndex(path: String, taken: Set<String>): String {
        val slash = path.lastIndexOf('/')
        val dir = if (slash >= 0) path.substring(0, slash + 1) else ""
        val name = path.substringAfterLast('/')
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "$dir$stem ($i)$ext"
            if (candidate !in taken) return candidate
            i++
        }
    }
}
