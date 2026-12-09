// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File

/**
 * 外部目录导入为方案包（来源 `SchemeImport` 的 Hime 版，改名避让
 * Hime 已有的同名文件 `data/manager/SchemeImport.kt`，两者语义不同）。
 */
object SchemeDirImport {

    /** 外部目录复制进方案目录，跳过 `.backup-*`；目标已存在拒绝；空目录不产生空包。 */
    fun importAsPackage(source: File, target: File): Boolean {
        if (!source.isDirectory) return false
        if (isEmptyDir(source)) return false
        if (target.exists()) return false
        return try {
            target.mkdirs()
            copyTree(source, target)
            true
        } catch (e: Exception) {
            runCatching { target.deleteRecursively() }
            false
        }
    }

    private fun copyTree(src: File, dest: File) {
        for (child in src.listFiles() ?: return) {
            if (child.name.startsWith(SchemeBackups.PREFIX)) continue
            val target = File(dest, child.name)
            if (child.isDirectory) {
                target.mkdirs()
                copyTree(child, target)
            } else {
                child.copyTo(target, overwrite = true)
            }
        }
    }

    fun isEmptyDir(dir: File): Boolean {
        if (!dir.isDirectory) return true
        return dir.listFiles()?.isEmpty() != false
    }
}
