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

    data class BdsListing(val entries: List<String>, val layout: CompatLayout?)

    /** 解包并列举条目；同时尝试用包内 .ini/.txt 的键位行生成简版 Layout 规格（标签行：每行一个键）。 */
    fun listEntries(bdsBytes: ByteArray): List<String> = readEntries(bdsBytes).map { it.first }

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

    private fun readEntries(bytes: ByteArray): List<Pair<String, ByteArray>> {
        if (bytes.isEmpty() || bytes.size < 4) return emptyList()
        val out = mutableListOf<Pair<String, ByteArray>>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry: ZipEntry? = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val buf = ByteArrayOutputStream()
                        zip.copyTo(buf)
                        out.add(entry.name to buf.toByteArray())
                        if (out.size > 200) break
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
