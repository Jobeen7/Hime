// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.io.File
/** 备份文件 IO：原子写入的文件 Store。 */
object BackupReal {
    class FileBackupStore(val dir: File) : BackupIo.Store {
        private fun safe(path: String): File? {
            if (path.isBlank() || path.contains("..") || path.contains("/") || path.contains("\\")) return null
            val f = File(dir, path)
            val base = dir.canonicalPath
            val target = f.canonicalFile.path
            return if (target.startsWith(base)) f else null
        }
        override fun write(path: String, bytes: ByteArray): Boolean {
            val f = safe(path) ?: return false
            if (bytes.size > BackupIo.MAX_BYTES) return false
            return try {
                dir.mkdirs()
                val tmp = File(dir, path + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(f)
                f.exists() && f.readBytes().contentEquals(bytes)
            } catch (e: Exception) { false }
        }
        override fun read(path: String): ByteArray? {
            val f = safe(path) ?: return null
            return try { if (f.exists() && f.length() <= BackupIo.MAX_BYTES) f.readBytes() else null } catch (e: Exception) { null }
        }
        /** 有界流式读：先查长再以环形流拷贝，超上限直接拒，避免整文件读两次常驻内存。 */
        fun readBounded(path: String, maxBytes: Int = BackupIo.MAX_BYTES): ByteArray? {
            val f = safe(path) ?: return null
            if (maxBytes <= 0) return null
            return try {
                if (!f.exists() || f.length() > maxBytes) return null
                val out = java.io.ByteArrayOutputStream()
                f.inputStream().buffered().use { input ->
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) return null
                        out.write(buf, 0, n)
                    }
                }
                out.toByteArray()
            } catch (_: Exception) { null }
        }

        /** 有界流式写：经临时文件 + 校验后原子替换；源流超上限即停并删临时文件。 */
        fun writeBounded(path: String, source: java.io.InputStream, maxBytes: Int = BackupIo.MAX_BYTES): Boolean {
            val f = safe(path) ?: return false
            if (maxBytes <= 0) return false
            val tmp = File(dir, path + ".tmp")
            return try {
                dir.mkdirs()
                var total = 0
                tmp.outputStream().buffered().use { output ->
                    val buf = ByteArray(8192)
                    source.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) { runCatching { tmp.delete() }; return false }
                            output.write(buf, 0, n)
                        }
                    }
                }
                tmp.renameTo(f)
            } catch (_: Exception) { runCatching { tmp.delete() }; false }
        }

        override fun list(): List<String> {
            val files = dir.listFiles() ?: return emptyList()
            return files.filter { it.isFile && !it.name.endsWith(".tmp") && !it.name.contains("..") }.map { it.name }.sorted()
        }
    }
}
