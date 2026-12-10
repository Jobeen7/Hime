// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import com.jobeen.hime.base.util.FileStamp
import java.io.File

/**
 * 整目录备份（`.backup-时间戳`，放在各方案包目录下）：
 * 覆盖前留一份；恢复前再备一次当前状态；只操作包目录下 `.backup-` 前缀目录。
 * 与 [com.jobeen.hime.data.manager.SchemeDirs.MIGRATION_BACKUP_DIR] 与包安装
 * 的 swapped-backup 互不干扰（各管各的前缀与目录）。
 */
/**
 * 共用目录复制（E-NEW-2：[SchemeBackups] 与 [SchemeDirImport] 两路共用同一实现，
 * 各传跳过谓词；谓词差异是口径——备份跳过 `.backup-*`/`.staging`/`build`，
 * 导入只跳过 `.backup-*`）。
 */
internal fun copySchemeTree(src: File, dest: File, skip: (String) -> Boolean) {
    for (child in src.listFiles() ?: return) {
        if (skip(child.name)) continue
        val target = File(dest, child.name)
        if (child.isDirectory) {
            target.mkdirs()
            copySchemeTree(child, target, skip)
        } else {
            child.copyTo(target, overwrite = true)
        }
    }
}

object SchemeBackups {

    const val PREFIX = ".backup-"

    fun backupName(): String {
        val stamp = FileStamp.stamp(System.currentTimeMillis())
        return PREFIX + stamp
    }

    /** 整目录复制备份，排除备份/暂存/build 目录；同名已存在时加序号。 */
    fun createBackup(packageDir: File): File? {
        if (!packageDir.isDirectory) return null
        var name = backupName()
        var dest = File(packageDir, name)
        var i = 1
        while (dest.exists()) {
            name = "${backupName()}-$i"
            dest = File(packageDir, name)
            i++
        }
        return try {
            dest.mkdirs()
            copySchemeTree(packageDir, dest) { name ->
                name.startsWith(PREFIX) || name == ".staging" || name == "build"
            }
            dest
        } catch (e: Exception) {
            runCatching { dest.deleteRecursively() }
            null
        }
    }

    /** 包目录下的备份列表，最新在前（按名倒序，时间戳命名即时间序）。 */
    fun list(packageDir: File): List<File> {
        val children = packageDir.listFiles() ?: return emptyList()
        return children
            .filter { it.isDirectory && it.name.startsWith(PREFIX) }
            .sortedByDescending { it.name }
    }

    /**
     * 恢复：先备一次当前状态，再把备份内容写回包目录。
     * 只接受包目录直属的 `.backup-` 前缀目录，包外备份一律拒绝。
     */
    fun restore(packageDir: File, backupDir: File): Boolean {
        if (!packageDir.isDirectory) return false
        if (backupDir.parentFile?.canonicalFile != packageDir.canonicalFile) return false
        if (!backupDir.name.startsWith(PREFIX) || !backupDir.isDirectory) return false
        val current = createBackup(packageDir) ?: return false
        return try {
            val kept = current
            // 先清目标（备份目录本身除外），再把备份内容拷回。
            for (child in packageDir.listFiles() ?: emptyArray()) {
                if (child == kept || child.name.startsWith(PREFIX)) continue
                child.deleteRecursively()
            }
            copySchemeTree(backupDir, packageDir) { name ->
                name.startsWith(PREFIX) || name == ".staging" || name == "build"
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    /** 删除备份：只删 `.backup-` 前缀目录。 */
    fun delete(backupDir: File): Boolean {
        if (!backupDir.isDirectory || !backupDir.name.startsWith(PREFIX)) return false
        return backupDir.deleteRecursively()
    }
}
