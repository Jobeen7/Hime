package com.jobeen.hime.skin.store

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 原子文件写（定稿八.2/八.3 口径）：临时文件 → 写满 → 文件 fsync →
 * rename 替换 → 目录 fsync。进程在任一步被杀，目标文件要么是旧版
 * 完整内容、要么是新版完整内容，绝不出现截断的半截文件（崩溃点
 * I-4/A-5 的防线）。沿用 ThemeStore 的 tmp+rename 先例并补 fsync。
 *
 * 共用实现 [write]（目标文件口径）：SchemeEnabled、SchemePackageImport
 * 的 writeJournal 此前各写一遍 tmp＋rename（且皆
 * 无 fsync、tmp 命名与失败口径各异），现统一收成此处，不再另造。
 * 旧两处与本实现的结果语义一致（旧内容或新内容完整二选一），
 * 差别只在耐久性补强（fsync）与并发 tmp 隔离（createTempFile 的
 * 随机后缀；旧 nanoTime 后缀可能在极近时间戳下撞名，撞名时后
 * 写者会与先写者共用同一 tmp）。
 */
object AtomicFiles {
    /**
     * 原子写目标文件（共用实现）：父目录按需创建；临时文件由
     * createTempFile 生成（名唯一）；写满＋文件 fsync 后以原子移动
     * 替换目标（文件系统不支持时退到覆盖移动）；失败删临时文件
     * 并抛原异常（旧文件原样保留，调用方按原失败口径处置——
     * SchemeEnabled/writeJournal 原即抛 IOException）。
     */
    fun write(target: File, bytes: ByteArray) {
        val dir = target.parentFile
        dir?.mkdirs()
        // 临时名必须由操作系统保证唯一；nanoTime 在粗粒度时钟上
        // 可能让并发写撞名。临时文件只用于承接内容，不直接当目标。
        val tmpPath = if (dir != null) {
            Files.createTempFile(dir.toPath(), target.name + ".tmp-", ".part")
        } else {
            Files.createTempFile(target.name + ".tmp-", ".part")
        }
        val tmp = tmpPath.toFile()
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.channel.force(true)
            }
            try {
                Files.move(
                    tmpPath,
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (e: AtomicMoveNotSupportedException) {
                // 目标文件系统不支持原子移动时，用同样的覆盖语义
                // 完成替换；失败仍走下方统一清理并抛错，不吞错。
                Files.move(tmpPath, target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            runCatching { Files.deleteIfExists(tmpPath) }
            throw e
        }
        if (dir != null) fsyncDir(dir)
    }

    /** 目标文件口径的文本版。 */
    fun write(target: File, text: String) =
        write(target, text.toByteArray(Charsets.UTF_8))

    /** 目录＋文件名口径：唯一实现即 [write]，不另存第二份逻辑。 */
    fun writeAtomically(dir: File, name: String, bytes: ByteArray) {
        write(File(dir, name), bytes)
    }

    fun writeAtomically(dir: File, name: String, text: String) =
        writeAtomically(dir, name, text.toByteArray(Charsets.UTF_8))

    /** 目录 fsync：保证 rename 本身落盘；失败不致命（尽力而为）。 */
    private fun fsyncDir(dir: File) {
        runCatching {
            RandomAccessFile(dir, "r").use { it.channel.force(true) }
        }
    }
}
