// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * BDS 皮肤包清单（未真解析）：.bds 实为 ZIP 包。本层仅清单，未做 Info.txt 页装配/几何/音效/Renderer。
 * 真转换器未就绪前对外入口应报未支持，不得声称免转换可直接使用。
 * 有界防护：条目上限 5000、单条 32MB、总量 128MB；恶意包先拒，不得无界驻留内存。
 */
object BdsSkinReader {

    /** 有界防护（与文件头声明一致）：条目上限 5000、单条 32MB、总量 128MB。 */
    const val MAX_ENTRIES = 5000
    const val MAX_ENTRY_BYTES = 32L * 1024 * 1024
    const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
    private const val COPY_BUFFER = 8192

    data class BdsListing(val entries: List<String>, val layout: CompatLayout?)

    /** 解包并列举条目；同时尝试用包内 .ini/.txt 的键位行生成简版 Layout 规格（标签行：每行一个键）。 */
    fun listEntries(bdsBytes: ByteArray): List<String> = readEntries(bdsBytes).map { it.first }

    /** 条目连字节（供真装配使用；与清单同有界同校验口径）。 */
    fun entriesWithBytes(bdsBytes: ByteArray): List<Pair<String, ByteArray>> = readEntries(bdsBytes)

    fun parse(bdsBytes: ByteArray, fallbackId: String): BdsListing? {
        val entries = readEntries(bdsBytes)
        if (entries.isEmpty()) return null
        val names = entries.map { it.first }
        val keyTextEntry = entries.firstOrNull { it.first.endsWith(".txt", true) || it.first.endsWith(".ini", true) }
        val layout = if (keyTextEntry != null) {
            val text = String(keyTextEntry.second, Charsets.UTF_8)
            val keys = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.take(60)
            if (keys.isEmpty()) null else CompatLayout(
                layoutId = fallbackId,
                name = fallbackId,
                rows = listOf(keys.map { CompatKey(label = it, text = it) }),
                style = CompatStyleSnapshot(backgroundPath = names.firstOrNull { it.endsWith(".png", true) || it.endsWith(".jpg", true) })
            )
        } else null
        return BdsListing(entries = names, layout = layout)
    }

    /** 路径穿越判定：绝对路径、盘符前缀或任一 `..` 段一律视为恶意包。 */
    private fun isUnsafeName(name: String): Boolean {
        if (name.startsWith("/") || name.startsWith("\\") || name.startsWith("/")) return true
        if (name.length >= 2 && name[1] == ':' && name[0].isLetter()) return true
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith("/")) return true
        return normalized.split('/').any { it == ".." }
    }

    private fun readEntries(bytes: ByteArray): List<Pair<String, ByteArray>> {
        if (bytes.isEmpty() || bytes.size < 4) return emptyList()
        val out = mutableListOf<Pair<String, ByteArray>>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        // 恶意包：任一条目路径穿越 → 整体拒收，绝不落盘/解析
                        if (isUnsafeName(entry.name)) return emptyList()
                        // 有界读取：单条超 32MB 或总量超 128MB → 整体拒收
                        val buf = ByteArrayOutputStream()
                        val tmp = ByteArray(COPY_BUFFER)
                        val crc = java.util.zip.CRC32()
                        var entryLen = 0L
                        var n = zip.read(tmp)
                        while (n >= 0) {
                            entryLen += n
                            if (entryLen > MAX_ENTRY_BYTES) return emptyList()
                            total += n
                            if (total > MAX_TOTAL_BYTES) return emptyList()
                            crc.update(tmp, 0, n)
                            if (buf.size().toLong() + n <= MAX_ENTRY_BYTES) buf.write(tmp, 0, n)
                            n = zip.read(tmp)
                        }
                        // CRC 校验：条目声明 CRC 与实际不一致 → 拒收（防投毒包）
                        if (entry.crc >= 0 && entry.crc != crc.value) return emptyList()
                        out.add(entry.name to buf.toByteArray())
                        if (out.size > MAX_ENTRIES) return emptyList()
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return out
    }
}
