// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File

/** 快照条目：仓库相对路径（/ 分隔）、字节数、内容摘要。 */
data class SchemeEntry(
    val path: String,
    val size: Long,
    val sha: String,
)

/** 目录快照：递归扫描目录，按过滤器留条目并逐文件算摘要。 */
object SchemeSnapshot {

    fun fromDirectory(
        root: File,
        kind: SchemeDigest.ShaKind,
        filter: (String) -> Boolean = { true },
        onProgress: ((Int) -> Unit)? = null,
    ): List<SchemeEntry> {
        if (!root.isDirectory) return emptyList()
        val base = root.canonicalPath
        val entries = mutableListOf<SchemeEntry>()
        root.walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val rel = runCatching {
                    val path = file.canonicalPath
                    if (path.startsWith(base + File.separator)) {
                        path.removePrefix(base + File.separator).replace(File.separatorChar, '/')
                    } else {
                        null
                    }
                }.getOrNull() ?: return@forEach
                if (!filter(rel)) return@forEach
                entries += SchemeEntry(rel, file.length(), SchemeDigest.of(file, kind))
                onProgress?.invoke(entries.size)
            }
        return entries.sortedBy { it.path }
    }
}
