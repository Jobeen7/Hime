// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.scheme

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * 内容摘要：git blob sha1 与 sha256，流式 8KB 分块。
 *
 * git blob sha1 = sha1("blob <size>\0" + 字节)，与 `git hash-object`
 * 结果一致，用于 Git 源快照比对；Release 源无 sha，见 [SchemeDiff]。
 */
object SchemeDigest {

    enum class ShaKind { GIT_BLOB_SHA1, SHA256 }

    fun of(file: File, kind: ShaKind): String = when (kind) {
        ShaKind.GIT_BLOB_SHA1 -> gitBlobSha1(file)
        ShaKind.SHA256 -> sha256(file)
    }

    fun gitBlobSha1(file: File): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${file.length()}\u0000".toByteArray(Charsets.UTF_8))
        FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            var n: Int
            while (input.read(buf).also { n = it } >= 0) digest.update(buf, 0, n)
        }
        return digest.digest().toHex()
    }

    fun gitBlobSha1(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${bytes.size}\u0000".toByteArray(Charsets.UTF_8))
        digest.update(bytes)
        return digest.digest().toHex()
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            var n: Int
            while (input.read(buf).also { n = it } >= 0) digest.update(buf, 0, n)
        }
        return digest.digest().toHex()
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String {
        val hex = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            hex[i * 2] = digits[(this[i].toInt() shr 4) and 0xF]
            hex[i * 2 + 1] = digits[this[i].toInt() and 0xF]
        }
        return hex.concatToString()
    }
}
