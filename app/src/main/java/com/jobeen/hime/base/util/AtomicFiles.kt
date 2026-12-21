package com.jobeen.hime.base.util

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.InvocationTargetException
import android.system.Os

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
        // minSdk 24 的移动端替换走 Os.rename；JDK NIO 只通过反射用于
        // 桌面 JVM 测试 fallback，避免旧 Android verifier 加载相关类。
        val tmp = File.createTempFile(target.name + ".tmp-", ".part", dir)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.flush()
                out.channel.force(true)
            }
            replace(tmp, target)
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw e
        }
    }

    /**
     * Atomically move a fully written sibling file over [target]. The source
     * must share the target directory so the rename stays on one filesystem.
     * The source is consumed on success and left intact on failure.
     */
    fun replace(source: File, target: File) {
        val sourceParent = source.absoluteFile.parentFile?.canonicalFile
        val targetParent = target.absoluteFile.parentFile?.canonicalFile
        require(sourceParent != null && targetParent != null && sourceParent == targetParent) {
            "atomic replacement requires source and target in the same directory"
        }
        replaceAtomically(source, target)
        fsyncDir(targetParent)
    }

    /**
     * Replace a target atomically where the host filesystem supports it.
     * `File.renameTo` cannot replace an existing destination on Windows, so
     * JVM-hosted tests must use the same no-gap replacement semantics as the
     * Android/Linux path. Never delete the old target first: on failure it
     * must remain intact.
     */
    private fun replaceAtomically(tmp: File, target: File) {
        try {
            // POSIX rename atomically replaces the target on Android and is
            // available before API 26 (unlike java.nio.file.Files.move).
            Os.rename(tmp.path, target.path)
            // Mockable Android SDKs can be configured to return the void
            // method's default without doing I/O. Detect that before claiming
            // success, then let JVM tests use the host filesystem move.
            if (!tmp.exists() && target.isFile) return
            throw IllegalStateException("rename call returned without moving the temporary file")
        } catch (hostStub: RuntimeException) {
            // The Android SDK's JVM stubs throw at invocation; local host tests
            // still exercise replacement through the JDK's atomic move API.
            // Reflection keeps java.nio.file types out of the Android verifier
            // path on API 24/25.
            try {
                replaceWithJdkAtomicMove(tmp, target)
                return
            } catch (fallback: Exception) {
                throw java.io.IOException(
                    "atomic rename failed: ${tmp.path} -> ${target.path}",
                    fallback,
                ).also { it.addSuppressed(hostStub) }
            }
        } catch (e: Exception) {
            throw java.io.IOException(
                "atomic rename failed: ${tmp.path} -> ${target.path}",
                e,
            )
        }
    }

    /** JDK-host fallback, loaded only when the Android Os call is a test stub. */
    private fun replaceWithJdkAtomicMove(tmp: File, target: File) {
        val pathsClass = Class.forName("java.nio.file.Paths")
        val pathClass = Class.forName("java.nio.file.Path")
        val get = pathsClass.getMethod("get", String::class.java, Array<String>::class.java)
        val source = get.invoke(null, tmp.path, emptyArray<String>())
        val destination = get.invoke(null, target.path, emptyArray<String>())
        val optionClass = Class.forName("java.nio.file.CopyOption")
        val optionArray = ReflectArray.newInstance(optionClass, 2)
        val standardOption = Class.forName("java.nio.file.StandardCopyOption")
        val options = standardOption.enumConstants.associateBy { (it as Enum<*>).name }
        ReflectArray.set(optionArray, 0, options.getValue("ATOMIC_MOVE"))
        ReflectArray.set(optionArray, 1, options.getValue("REPLACE_EXISTING"))
        try {
            Class.forName("java.nio.file.Files")
                .getMethod("move", pathClass, pathClass, optionArray.javaClass)
                .invoke(null, source, destination, optionArray)
        } catch (e: InvocationTargetException) {
            throw (e.targetException as? Exception ?: e)
        }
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
