// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File

/** zip/目录根检查：方案根判定、最多 3 层搜索、canonical 路径守卫。 */
object SchemeZipRoot {

    private val skipDirs = setOf(
        ".git", ".github", "build", "sync", "docs", "others", "recipes", "test", "tests",
    )

    /** 方案根：目录内同时存在 default.yaml 与至少一个顶格 *.schema.yaml。 */
    fun isSchemeRoot(dir: File): Boolean {
        if (!dir.isDirectory) return false
        if (!File(dir, "default.yaml").isFile) return false
        return dir.listFiles()?.any { it.isFile && it.name.endsWith(".schema.yaml") } == true
    }

    /** 从起点向下最多搜 3 层取最浅命中；找不到返回 null。 */
    fun findSchemeRoot(start: File, maxDepth: Int = 3): File? {
        if (!start.isDirectory) return null
        var level = listOf(start)
        repeat(maxDepth + 1) {
            for (candidate in level) {
                if (isSchemeRoot(candidate)) return candidate.canonicalFile
            }
            level = level.flatMap { dir ->
                dir.listFiles()
                    ?.filter { it.isDirectory && it.name !in skipDirs && !it.name.startsWith(".") }
                    ?: emptyList()
            }
            if (level.isEmpty()) return null
        }
        return null
    }

    /**
     * canonical 路径守卫：相对路径解析后必须仍在根目录内，
     * 否则返回 null（zip slip / 越界写入一律拒绝）。
     */
    fun safeTarget(root: File, relPath: String): File? {
        if (relPath.startsWith("/") || relPath.contains(':')) return null
        return runCatching {
            val base = root.canonicalFile
            val target = File(base, relPath).canonicalFile
            if (target == base || target.path.startsWith(base.path + File.separator)) target else null
        }.getOrNull()
    }
}
