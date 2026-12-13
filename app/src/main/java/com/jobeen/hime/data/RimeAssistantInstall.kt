/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data

import com.jobeen.hime.skin.store.AtomicFiles
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Rime 助手保存／撤销的安装器（Hime 原生）。
 *
 * 来源（配置助手移植 S3，#69）把安装放在引擎守护进程侧：子配置分发 →
 * prepareAssistant／prepareAssistantUndo → RimeProfileUpdateInstaller →
 * WanxiangUpdateTransaction（停引擎、事务、重启）。Hime 没有守护进程
 * 子配置分发与停引擎接口；Hime 的部署入口是维护链
 * （[com.jobeen.hime.engine.rime.service.RimeMaintenanceClient.deploy]，
 * 部署本身负责引擎停启、部署门与跨进程文件锁），文件落盘沿用方案包
 * 导入的先例（先写文件、再部署）。本安装器只保留来源事务中助手
 * 需要的那部分语义：
 *
 * - 部署前恢复：安装开始先跑 [recover]，上一笔未提交事务的旧文件
 *   先还原，恢复会改变源文件时再跑 [validateAfterRecovery] 复核；
 * - 原子替换：逐文件先备旧份、再原子写新份；撤销只删收据证明过的
 *   新建文件（不另设删文件 API）；
 * - 失败回滚：部署失败时恢复旧文件并再部署一次（让引擎编回还原后
 *   的内容），回滚本身失败也不掩盖原错；
 * - 崩溃恢复：日志目录与旧份先落盘、再改活动文件，提交标志最后写，
 *   下次安装先恢复。
 *
 * 引擎停启不在此处：文件写是逐文件原子替换（引擎读不到半截文件），
 * 部署紧随其后；与方案包导入同一窗口口径。
 */
internal object RimeAssistantInstall {
    private const val DIRECTORY = ".hime-assistant-update"
    internal const val OWNER = "hime-rime-assistant-update-v1\n"

    /** 日志条目上限：助手一批最多 128 个旧文件＋16 个写入。 */
    internal const val MAX_ENTRIES = RimeAssistantFiles.MAX_FILES + RimeAssistantFiles.MAX_WRITES

    @Serializable internal data class Entry(val path: String, val existed: Boolean)
    @Serializable internal data class Journal(val entries: List<Entry>, val committed: Boolean = false)

    private fun transaction(root: File) = File(root, DIRECTORY)

    /**
     * 事务目录及其成员不得是符号链接：规范路径的父目录必须恰为
     * 预期父目录，否则恢复会跟随链接删/写到目录外。
     */
    private fun requireDirectChild(parent: File, child: File) {
        require(child.canonicalFile.parentFile == parent.canonicalFile) {
            "Rime assistant path escapes its directory: $child"
        }
    }

    private fun copy(source: File, target: File) {
        val parent = target.parentFile
        check(parent != null && (parent.isDirectory || parent.mkdirs())) {
            "Copy target has no parent directory: $target"
        }
        FileOutputStream(target).use { out ->
            source.inputStream().use { it.copyTo(out) }
            out.fd.sync()
        }
    }

    /**
     * 恢复上一笔未完成的事务：未提交时把旧文件写回、删掉未完成的新建；
     * 已提交时只清日志。日志缺失或只有空目录时直接清理；属主不对时
     * 抛错、原样保留（不删别人的恢复目录）。
     */
    fun recover(user: File) {
        val root = user.canonicalFile
        val tx = transaction(root)
        if (!tx.exists()) return
        require(tx.isDirectory) { "Invalid Rime assistant recovery directory" }
        requireDirectChild(root, tx)
        val owner = File(tx, "owner")
        if (owner.exists()) requireDirectChild(tx, owner)
        if (!owner.exists() && tx.list().isNullOrEmpty()) {
            check(tx.delete())
            return
        }
        require(owner.isFile && owner.length() == OWNER.toByteArray().size.toLong() && owner.readText() == OWNER) {
            "Rime assistant recovery directory is not owned by this installer; original files were preserved: $tx"
        }
        val manifest = File(tx, "journal.json")
        if (manifest.exists()) requireDirectChild(tx, manifest)
        if (manifest.exists()) {
            require(manifest.isFile && manifest.length() <= 4 * 1024 * 1024) { "Invalid Rime assistant recovery journal" }
            val journal = Json.decodeFromString<Journal>(manifest.readText())
            require(journal.entries.size in 1..MAX_ENTRIES &&
                journal.entries.map { it.path }.distinct().size == journal.entries.size)
            // Validate the complete journal and backups before making any recovery changes.
            journal.entries.forEach { entry ->
                require(RimeAssistantFiles.allowed(entry.path))
                if (!journal.committed) {
                    val target = File(root, entry.path)
                    require(!target.exists() || target.isFile) { "Recovery destination is not a file" }
                    if (target.exists()) requireDirectChild(root, target)
                    if (entry.existed) {
                        val backup = File(tx, "old/${entry.path}")
                        require(backup.isFile) {
                            "Rime assistant recovery backup is missing; keep $tx and retry"
                        }
                        requireDirectChild(tx, File(tx, "old"))
                        requireDirectChild(File(tx, "old"), backup)
                    }
                }
            }
            if (!journal.committed) {
                journal.entries.asReversed().forEach { entry ->
                    val target = File(root, entry.path)
                    if (entry.existed) {
                        // Retain backups until the complete rollback is durable, so recovery is repeatable.
                        val pending = File(tx, "restore.pending")
                        if (pending.exists()) requireDirectChild(tx, pending)
                        copy(File(tx, "old/${entry.path}"), pending)
                        AtomicFiles.write(target, pending.readBytes())
                        check(pending.delete())
                    } else if (target.exists() && !target.delete()) {
                        throw IOException("Cannot remove incomplete update: ${entry.path}")
                    }
                }
                // A crash during cleanup must not leave a journal pointing at already deleted backups.
                AtomicFiles.write(manifest, Json.encodeToString(journal.copy(committed = true)))
            }
        }
        com.jobeen.hime.base.util.FileUtil.delete(tx).getOrThrow()
    }

    /**
     * 安装一批已校验的助手载荷并部署。
     *
     * @param user 当前方案目录（[RimeAssistantFiles.Target.path] 的规范路径）。
     * @param payload 暂存载荷目录：只含根级 YAML 新内容（撤销时只含被替换
     *   文件的旧字节，新建文件不在其中、由 [undoRecord] 授权删除）。
     * @param deploy 部署回调（维护链部署），成功返回 true；失败时本函数
     *   回滚文件并再部署一次还原后的内容。
     * @param undoRecord 撤销收据：有则按其 [RimeAssistantFiles.UndoRecord.created]
     *   删文件，无则只写文件。
     * @param validateAfterRecovery 恢复后复核（重验暂存字节与源哈希），
     *   在准备新事务前跑。
     * @param onInstalled 部署成功后跑（发保存收据）；此时文件已提交，
     *   它抛错不回滚文件，只再部署一次。
     */
    suspend fun install(
        user: File,
        payload: File,
        deploy: suspend () -> Boolean,
        undoRecord: RimeAssistantFiles.UndoRecord? = null,
        validateAfterRecovery: () -> Unit = {},
        onInstalled: () -> Unit = {},
    ) {
        try {
            recover(user)
            // Recovery can change confirmed source files; recheck before preparing a new transaction.
            validateAfterRecovery()
            val root = user.canonicalFile
            require(root.isDirectory && payload.isDirectory)
            val files = payload.walkTopDown().filter { it.isFile }.map { file ->
                val path = file.relativeTo(payload).invariantSeparatorsPath
                require(RimeAssistantFiles.allowed(path))
                require(File(payload.canonicalFile, path).canonicalFile == file.absoluteFile)
                path to file
            }.toList()
            // There is deliberately no list-of-paths delete API. Only a successful assistant save
            // receipt can authorize removal, and only for its unchanged root-level creations.
            val removals = undoRecord?.let { record ->
                RimeAssistantFiles.validateUndo(payload, record, root)
                record.created
            }.orEmpty()
            require(files.size + removals.size in 1..MAX_ENTRIES) { "No update files" }
            val entries = (files.map { it.first } + removals).map { path ->
                val target = File(root, path)
                require(!target.exists() || target.isFile) { "Update destination is not a file: $path" }
                // Reject parent file conflicts before touching the profile.
                var parent = target.parentFile
                while (parent != null && parent != root) {
                    require(!parent.exists() || parent.isDirectory)
                    parent = parent.parentFile
                }
                Entry(path, target.exists())
            }
            val needed = files.sumOf { it.second.length() } + entries.filter { it.existed }.sumOf { File(root, it.path).length() }
            require(root.usableSpace - needed >= 32L * 1024 * 1024) { "Insufficient storage to update and retain recovery files" }
            val tx = transaction(root)
            check(tx.mkdir())
            var committed = false
            try {
                AtomicFiles.write(File(tx, "owner"), OWNER)
                entries.forEach { entry ->
                    if (entry.existed) copy(File(root, entry.path), File(tx, "old/${entry.path}"))
                }
                files.forEach { (path, source) -> copy(source, File(tx, "new/$path")) }
                val manifest = File(tx, "journal.json")
                AtomicFiles.write(manifest, Json.encodeToString(Journal(entries)))
                entries.forEach { entry ->
                    val target = File(root, entry.path)
                    if (entry.path in removals) {
                        checkNotNull(undoRecord).verifyCreated(root, entry.path)
                        if (!target.delete()) throw IOException("Cannot undo new Rime configuration: ${entry.path}")
                    } else {
                        AtomicFiles.write(target, File(tx, "new/${entry.path}").readBytes())
                    }
                }
                if (!deploy()) throw IllegalStateException("Rime deploy failed")
                AtomicFiles.write(manifest, Json.encodeToString(Journal(entries, committed = true)))
                committed = true
                onInstalled()
            } finally {
                // Cleanup failure after commit does not turn a successful deployment into a failed update.
                if (committed) runCatching { recover(root) }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            try {
                // Roll back to the pre-transaction files, then deploy the
                // restored content so the engine does not keep running
                // tables compiled from rolled-back files.
                recover(user)
                runCatching { deploy() }.onFailure { error.addSuppressed(it) }
            } catch (recovery: Throwable) {
                error.addSuppressed(recovery)
            }
            throw error
        }
    }
}
