// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
import java.io.File
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
/** 备份文件 IO：原子写入的文件 Store；AES-GCM 真加密（javax.crypto）。 */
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
            return try {
                dir.mkdirs()
                val tmp = File(dir, path + ".tmp")
                var total = 0
                tmp.outputStream().buffered().use { output ->
                    val buf = ByteArray(8192)
                    source.use { input ->
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > maxBytes) return false.also { runCatching { tmp.delete() } }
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
    object Crypto {
        private val rng = SecureRandom()

        /** 口令新格式（PBKDF2 + 头部 AAD）转发到 [BackupGcm]；旧裸 key 接口保留供老备份。 */
        fun encryptWithPassword(password: String, plain: ByteArray): ByteArray? =
            BackupGcm.encryptWithPassword(password.toCharArray(), plain)

        fun decryptWithPassword(password: String, blob: ByteArray): ByteArray? =
            BackupGcm.decryptWithPassword(password.toCharArray(), blob)
        fun encrypt(key: ByteArray, plain: ByteArray): ByteArray? {
            if (!BackupIo.validCrypto(key.size, 12, 128) || plain.size > BackupIo.MAX_BYTES) return null
            return try {
                val iv = ByteArray(12).also { rng.nextBytes(it) }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                iv + cipher.doFinal(plain)
            } catch (e: Exception) { null }
        }
        fun decrypt(key: ByteArray, blob: ByteArray): ByteArray? {
            if (!BackupIo.validCrypto(key.size, 12, 128) || blob.size < 28) return null
            return try {
                val iv = blob.copyOfRange(0, 12)
                val ct = blob.copyOfRange(12, blob.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
                cipher.doFinal(ct)
            } catch (e: Exception) { null }
        }
    }
}
