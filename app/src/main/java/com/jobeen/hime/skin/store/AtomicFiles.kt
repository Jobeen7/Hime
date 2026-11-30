package com.jobeen.hime.skin.store

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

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
 * 差别只在耐久性补强（fsync）与并发 tmp 隔离（createTempFile
 * 由操作系统分配唯一文件名；旧 nanoTime 后缀可能在极近时间戳
 * 下撞名，撞名时后写者会与先写者共用同一 tmp）。
 */
object AtomicFiles {
    /**
     * 原子写目标文件（共用实现）：父目录按需创建；临时文件由
     * File.createTempFile 生成（名唯一，API 24 可用）；写满＋文件
     * fsync 后在同目录 rename 替换目标；失败删临时文件并抛原
     * 异常（旧文件原样保留，调用方按原失败口径处置——
     * SchemeEnabled/writeJournal 原即抛 IOException）。
     */
    fun write(target: File, bytes: ByteArray) {
        val dir = target.parentFile
        dir?.mkdirs()
        // 临时名必须由操作系统保证唯一；nanoTime 在粗粒度时钟上
        // 可能让并发写撞名。临时文件只用于承接内容，不直接当目标。
        // minSdk 24 没有 java.nio.file（File.toPath 需 API 26），
        // 这里用 API 24 可用的 File.createTempFile，不引入 NIO。
        val tmp = File.createTempFile(target.name + ".tmp-", ".part", dir)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.channel.force(true)
            }
            if (!tmp.renameTo(target)) {
                throw java.io.IOException(
                    "atomic rename failed: ${tmp.path} -> ${target.path}",
                )
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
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
