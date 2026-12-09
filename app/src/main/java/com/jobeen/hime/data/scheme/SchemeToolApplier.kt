// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** 已下载到暂存盘的待写文件：相对路径、暂存文件、远端大小与摘要。 */
data class StagedSyncFile(
    val relPath: String,
    val file: File,
    val size: Long,
    val sha: String,
)

/** 写入结果：已写文件、失败（单文件失败收集进结果，不中断整轮）、备份目录。 */
data class ApplyResult(
    val written: List<String>,
    val failures: List<String>,
    val backupDir: File?,
    val bytesWritten: Long,
)

/**
 * 同步写入器：暂存校验后提交（与整包安装的
 * [com.jobeen.hime.data.manager.SchemePackageImport.installTransaction]
 * 分工不同——后者是整包换位，本类是向既有方案目录逐文件同步，
 * 不重复造第二套安装事务）。
 *
 * 纪律：写前按需整目录备份（BACKUP）或清空（CLEAR，保留 `.backup-*`、清单与历史）；
 * 逐文件 size/sha 校验后原子改名（跨文件系统回退 copy+delete）；
 * 单文件失败收集，不中断整轮；空写集不建备份、不写盘。
 * 处置：BACKUP 先整目录备份；DIRECT 直接写；CLEAR 清空后写。
 */
object SchemeToolApplier {

    enum class Disposition { BACKUP, DIRECT, CLEAR }

    fun commit(
        targetDir: File,
        staged: List<StagedSyncFile>,
        disposition: Disposition,
    ): ApplyResult {
        if (staged.isEmpty()) return ApplyResult(emptyList(), emptyList(), null, 0)
        if (!targetDir.isDirectory && !targetDir.mkdirs()) {
            return ApplyResult(emptyList(), listOf("目标目录无法创建：${targetDir.path}"), null, 0)
        }
        // R6：写入前预估 `写入量 + 备份体积`，不足明确提示需要多少 MB。
        val writeBytes = staged.sumOf { it.size }
        val backupBytes = if (disposition == Disposition.BACKUP) dirSize(targetDir) else 0L
        val usable = targetDir.usableSpace
        if (usable in 0 until writeBytes + backupBytes) {
            val needMb = (writeBytes + backupBytes) / (1024 * 1024) + 1
            return ApplyResult(
                emptyList(),
                listOf("磁盘空间不足：本次写入约需 ${needMb}MB（含备份），可用空间不足"),
                null,
                0,
            )
        }
        var backupDir: File? = null
        if (disposition == Disposition.BACKUP) {
            backupDir = SchemeBackups.createBackup(targetDir)
            if (backupDir == null) {
                return ApplyResult(emptyList(), listOf("备份失败，未写入任何文件"), null, 0)
            }
        }
        if (disposition == Disposition.CLEAR) {
            clearTarget(targetDir)
        }
        val written = mutableListOf<String>()
        val failures = mutableListOf<String>()
        var bytesWritten = 0L
        for (item in staged) {
            try {
                val dest = SchemeZipRoot.safeTarget(targetDir, item.relPath)
                    ?: throw IllegalArgumentException("非法路径：${item.relPath}")
                checkStaged(item)
                dest.parentFile?.mkdirs()
                moveFile(item.file, dest)
                written += item.relPath
                bytesWritten += item.size
            } catch (e: Exception) {
                failures += "${item.relPath}: ${e.message}"
            }
        }
        return ApplyResult(written, failures, backupDir, bytesWritten)
    }

    /** 暂存校验：大小与摘要必须与远端一致（sha 为空时只比大小）。 */
    private fun checkStaged(item: StagedSyncFile) {
        if (!item.file.isFile) throw IllegalStateException("暂存文件缺失")
        if (item.file.length() != item.size) {
            throw IllegalStateException("大小不符（远端 ${item.size}，实际 ${item.file.length()}）")
        }
        if (item.sha.isNotEmpty()) {
            val actual = SchemeDigest.gitBlobSha1(item.file)
            if (actual != item.sha) throw IllegalStateException("摘要不符")
        }
    }

    /** 原子改名，跨文件系统回退 copy+delete。 */
    private fun moveFile(src: File, dest: File) {
        if (src.renameTo(dest)) return
        FileInputStream(src).use { input ->
            FileOutputStream(dest).use { out ->
                val buf = ByteArray(8192)
                var n: Int
                while (input.read(buf).also { n = it } >= 0) out.write(buf, 0, n)
            }
        }
        if (!src.delete()) throw IllegalStateException("暂存清理失败")
    }

    /** 清空目标目录内容，保留 `.backup-*` 与清单/历史（收尾重写前清单丢失则状态检查失效）。 */
    private fun clearTarget(targetDir: File) {
        for (child in targetDir.listFiles() ?: return) {
            if (child.name.startsWith(SchemeBackups.PREFIX)) continue
            if (child.name == SchemeManifestStore.FILE_NAME) continue
            if (child.name == SchemeHistoryStore.FILE_NAME) continue
            child.deleteRecursively()
        }
    }

    private fun dirSize(dir: File): Long {
        var total = 0L
        dir.walkTopDown().filter { it.isFile }.forEach { total += it.length() }
        return total
    }

    /**
     * 删除远端已删的本地文件（仅用户明确选删除时调用，v1 界面默认保留）：
     * 越界与 `.backup-`/`.staging` 保护；不存在按已删成功。
     */
    fun deleteRelative(targetDir: File, relPath: String): Boolean {
        val first = relPath.split('/').first()
        if (first.startsWith(SchemeBackups.PREFIX) || first == ".staging") return false
        val target = SchemeZipRoot.safeTarget(targetDir, relPath) ?: return false
        if (!target.exists()) return true
        return target.deleteRecursively()
    }
}
