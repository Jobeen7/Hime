/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.jobeen.hime.skin.compat

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.Inflater

/**
 * 有界 ZIP 读法：只按中央目录定位条目（随机访问，不整体进内存）。
 *
 * 防护口径（有界常量见本类 companion）：
 * 文件 22 B–64 MB；条目 1–5000；单条解压 ≤32 MB、压缩 ≤64 MB；
 * 总量 ≤128 MB；每条解码后验 CRC；本地头加密位拒绝；分卷拒绝；
 * 路径穿越/`\0`/超长（512）/重复名拒绝；压缩方法只认 0（存）与 8（deflate）。
 * 中央目录本身标加密的包仍可读——只有条目实际加密时才拒绝。
 */
class BdsArchive(file: File) : AutoCloseable {
    private val input = RandomAccessFile(file, "r")

    data class Entry(
        val name: String,
        val method: Int,
        val crc: Long,
        val packed: Int,
        val size: Int,
        val offset: Long,
    )

    val entries: Map<String, Entry>

    init {
        try {
            require(input.length() in MIN_FILE_BYTES..MAX_FILE_BYTES) { "skin file size invalid or over 64MB" }
            val length = minOf(input.length(), MAX_EOCD_SCAN).toInt()
            val tail = ByteArray(length)
            input.seek(input.length() - length)
            input.readFully(tail)
            val end = (length - EOCD_SIZE downTo 0).firstOrNull {
                u32(tail, it) == EOCD_SIG && it + EOCD_SIZE + u16(tail, it + 20) == length
            } ?: error("not a valid skin/ZIP file")
            require(u16(tail, end + 4) == 0 && u16(tail, end + 6) == 0) { "multi-volume skins unsupported" }
            val count = u16(tail, end + 10)
            require(count in 1..MAX_ENTRIES) { "skin entry count out of range" }
            val central = u32(tail, end + 16)
            require(central < input.length())
            input.seek(central)
            val found = linkedMapOf<String, Entry>()
            var total = 0L
            repeat(count) {
                val header = ByteArray(CENTRAL_HEADER_SIZE)
                input.readFully(header)
                require(u32(header, 0) == CENTRAL_SIG) { "skin central directory damaged" }
                val nameBytes = ByteArray(u16(header, 28))
                input.readFully(nameBytes)
                val name = nameBytes.toString(Charsets.UTF_8).replace('\\', '/')
                require(isSafeEntryName(name)) { "skin contains unsafe path" }
                val size = u32(header, 24)
                val packed = u32(header, 20)
                require(size <= MAX_ENTRY_BYTES && packed <= MAX_PACKED_BYTES) { "skin resource too large" }
                total += size
                require(total <= MAX_TOTAL_BYTES) { "skin total size exceeded" }
                require(name !in found) { "skin contains duplicate name" }
                found[name] = Entry(
                    name,
                    u16(header, 10),
                    u32(header, 16),
                    packed.toInt(),
                    size.toInt(),
                    u32(header, 42),
                )
                input.skipBytes(u16(header, 30) + u16(header, 32))
            }
            entries = found
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    /** 按名读一条：校验本地头、方法一致性与 CRC；失败抛异常（调用方转 issue）。 */
    fun read(name: String): ByteArray {
        val entry = entries[name] ?: error("skin missing resource: $name")
        require(entry.offset + LOCAL_HEADER_SIZE < input.length()) { "resource offset invalid" }
        input.seek(entry.offset)
        val local = ByteArray(LOCAL_HEADER_SIZE)
        input.readFully(local)
        require(u32(local, 0) == LOCAL_SIG) { "resource header damaged" }
        require(u16(local, 6) and 1 == 0) { "resource is actually encrypted, unsupported" }
        require(u16(local, 8) == entry.method) { "resource compression method mismatch" }
        input.skipBytes(u16(local, 26) + u16(local, 28))
        require(input.filePointer + entry.packed <= input.length())
        val packed = ByteArray(entry.packed)
        input.readFully(packed)
        val decoded = when (entry.method) {
            0 -> packed
            8 -> {
                val inflater = Inflater(true)
                try {
                    inflater.setInput(packed)
                    val output = ByteArray(entry.size)
                    var offset = 0
                    while (!inflater.finished() && offset < output.size) {
                        val n = inflater.inflate(output, offset, output.size - offset)
                        require(n > 0) { "skin deflate stream damaged" }
                        offset += n
                    }
                    require(inflater.finished() && offset == entry.size) { "skin decompressed size mismatch" }
                    output
                } finally {
                    inflater.end()
                }
            }
            else -> error("unsupported skin compression method: ${entry.method}")
        }
        require(decoded.size == entry.size && CRC32().apply { update(decoded) }.value == entry.crc) {
            "resource checksum failed: $name"
        }
        return decoded
    }

    fun text(name: String): String = read(name).toString(Charsets.UTF_8).removePrefix("\uFEFF")

    override fun close() = input.close()

    companion object {
        const val MIN_FILE_BYTES = 22L
        const val MAX_FILE_BYTES = 64L * 1024 * 1024
        const val MAX_ENTRIES = 5000
        const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
        const val MAX_PACKED_BYTES = 64L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
        const val MAX_NAME_LENGTH = 512

        private const val EOCD_SIG = 0x06054b50L
        private const val EOCD_SIZE = 22
        private const val MAX_EOCD_SCAN = 65557L
        private const val CENTRAL_SIG = 0x02014b50L
        private const val CENTRAL_HEADER_SIZE = 46
        private const val LOCAL_SIG = 0x04034b50L
        private const val LOCAL_HEADER_SIZE = 30

        /** 条目名安全判定：禁绝对路径、`..` 段、`\0` 与超长。 */
        private fun isSafeEntryName(name: String): Boolean {
            if (name.startsWith('/')) return false
            if (name.contains('\u0000')) return false
            if (name.length >= MAX_NAME_LENGTH) return false
            return name.split('/').none { it == ".." }
        }

        private fun u16(bytes: ByteArray, offset: Int) =
            (bytes[offset].toInt() and 255) or ((bytes[offset + 1].toInt() and 255) shl 8)

        private fun u32(bytes: ByteArray, offset: Int): Long =
            (0..3).fold(0L) { value, index ->
                value or ((bytes[offset + index].toLong() and 255) shl (index * 8))
            }
    }
}
