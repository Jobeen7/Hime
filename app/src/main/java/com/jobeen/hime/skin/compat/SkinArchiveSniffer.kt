// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.pack.ThemePackParser
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * S3 导入嗅探分流：只读 ZIP 中央目录（条目名）+ 至多解压
 * manifest / 顶层 JSON 候选条目（限长），判定归档形态后由
 * 调用方只跑命中转换器一遍。此前每个 converter 的
 * isCandidate 各自全量解压一遍，同一包最多解压五次。
 * 中央目录缺失/损坏（流式写出的包）返回 UNKNOWN，调用方
 * 回落旧链，保证行为不变。
 */
object SkinArchiveSniffer {
    enum class Kind { BUNDLE, CSKIN, THEME_BUNDLE, TYPED_THEME, CUSTOM_THEME, UNKNOWN }

    private const val MAX_ENTRIES = 5000
    private const val MAX_SNIFF_ENTRY_BYTES = 4 * 1024 * 1024
    private const val EOCD_SIGNATURE = 0x06054b50
    private const val CENTRAL_SIGNATURE = 0x02014b50
    private const val LOCAL_SIGNATURE = 0x04034b50

    private data class CentralEntry(
        val name: String,
        val method: Int,
        val compressedSize: Long,
        val uncompressedSize: Long,
        val localOffset: Long,
    )

    fun sniff(bytes: ByteArray): Kind {
        if (bytes.size < 22 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return Kind.UNKNOWN
        }
        val entries = centralDirectory(bytes) ?: return Kind.UNKNOWN
        val names = entries.map { it.name }
        // CSKIN 源：config.yaml + 同根 light/dark 布局 YAML（只看
        // 名字）。命中即走 SkinImporter 的 CSKIN 源/快照路，严禁
        // 再分流到旧转换器生成 user:bundle（真机 0.0.1.34 铁证：
        // 旧分流使新渲染器零执行、快照激活为无）。
        val root = names.filter { it == "config.yaml" || it.endsWith("/config.yaml") }
            .minByOrNull { it.count { c -> c == '/' } }
            ?.removeSuffix("config.yaml")
        if (root != null &&
            names.any { it.startsWith(root + "light/") && it.endsWith(".yaml") } &&
            names.any { it.startsWith(root + "dark/") && it.endsWith(".yaml") }
        ) {
            return Kind.CSKIN
        }
        // manifest.json：整套包（format）与主题包（type）共用条目名，
        // 只解这一条判定。
        entries.firstOrNull { it.name == SkinBundleArchive.MANIFEST_ENTRY }?.let { manifestEntry ->
            val manifest = extractCapped(bytes, manifestEntry)?.let(::parseObject)
            if (manifest != null) {
                if (manifest.string("format") == SkinBundleArchive.FORMAT) return Kind.BUNDLE
                if (manifest.string("type") == "tig" + "citr_theme_bundle") return Kind.THEME_BUNDLE
            }
            return Kind.UNKNOWN
        }
        // 其余归档主题：顶层/单层 JSON 候选逐个限长解压判定，
        // 命中即停，不解图片等大条目。
        val jsonEntries = entries.filter {
            it.name.endsWith(".json", ignoreCase = true) &&
                !it.name.startsWith("__MACOSX/") &&
                it.uncompressedSize in 1..MAX_SNIFF_ENTRY_BYTES.toLong()
        }.sortedBy { it.name.count { c -> c == '/' } }
        for (entry in jsonEntries.take(8)) {
            val rootJson = extractCapped(bytes, entry)?.let(::parseObject) ?: continue
            if (rootJson.string("type") == "fo" + "xy.keyboard-theme") return Kind.TYPED_THEME
            if (isCustomThemeShape(rootJson)) return Kind.CUSTOM_THEME
        }
        return Kind.UNKNOWN
    }

    private fun isCustomThemeShape(root: JsonObject): Boolean {
        if (root.keys.any { it in setOf("skin", "variants", "rows", "input", "i", "c") }) return false
        return "name" in root && "isDark" in root && "version" in root &&
            ThemePackParser.REQUIRED_COLOR_ROLES.count { it in root } >= 18
    }

    private fun parseObject(bytes: ByteArray): JsonObject? = runCatching {
        JsonUtil.lenient.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
    }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    /** 读中央目录：EOCD 从尾部回扫（注释最长 64KiB），逐条解析。 */
    private fun centralDirectory(bytes: ByteArray): List<CentralEntry>? {
        val eocd = findEocd(bytes) ?: return null
        val total = u16(bytes, eocd + 10)
        if (total <= 0 || total > MAX_ENTRIES) return null
        var offset = u32(bytes, eocd + 16)
        val entries = ArrayList<CentralEntry>(total)
        repeat(total) {
            if (offset + 46 > bytes.size || u32(bytes, offset.toInt()) != CENTRAL_SIGNATURE.toLong()) {
                return null
            }
            val at = offset.toInt()
            val method = u16(bytes, at + 10)
            val compressed = u32(bytes, at + 20)
            val uncompressed = u32(bytes, at + 24)
            val nameLen = u16(bytes, at + 28)
            val extraLen = u16(bytes, at + 30)
            val commentLen = u16(bytes, at + 32)
            val localOffset = u32(bytes, at + 42)
            val nameStart = at + 46
            if (nameStart + nameLen > bytes.size) return null
            val name = String(bytes, nameStart, nameLen, Charsets.UTF_8).replace('\\', '/')
            entries += CentralEntry(name, method, compressed, uncompressed, localOffset)
            offset += 46L + nameLen + extraLen + commentLen
        }
        return entries
    }

    private fun findEocd(bytes: ByteArray): Int? {
        val minPos = maxOf(0, bytes.size - 22 - 0xFFFF)
        for (pos in bytes.size - 22 downTo minPos) {
            if (u32(bytes, pos) == EOCD_SIGNATURE.toLong() &&
                pos + 22 + u16(bytes, pos + 20) == bytes.size
            ) {
                return pos
            }
        }
        return null
    }

    /** 按中央目录定位本地条目数据，限长解压（stored/deflate）。 */
    private fun extractCapped(bytes: ByteArray, entry: CentralEntry): ByteArray? {
        if (entry.uncompressedSize > MAX_SNIFF_ENTRY_BYTES) return null
        val at = entry.localOffset.toInt()
        if (at < 0 || at + 30 > bytes.size || u32(bytes, at) != LOCAL_SIGNATURE.toLong()) return null
        val nameLen = u16(bytes, at + 26)
        val extraLen = u16(bytes, at + 28)
        val dataStart = at + 30 + nameLen + extraLen
        val dataEnd = dataStart + entry.compressedSize
        if (dataStart < 0 || dataEnd > bytes.size || dataEnd < dataStart) return null
        val compressed = bytes.copyOfRange(dataStart, dataEnd.toInt())
        return when (entry.method) {
            0 -> compressed.takeIf { it.size <= MAX_SNIFF_ENTRY_BYTES }
            8 -> inflateCapped(compressed)
            else -> null
        }
    }

    private fun inflateCapped(compressed: ByteArray): ByteArray? {
        val inflater = Inflater(true)
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) return null
                out.write(buf, 0, n)
                if (out.size() > MAX_SNIFF_ENTRY_BYTES) return null
            }
            out.toByteArray()
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private fun u16(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun u32(bytes: ByteArray, at: Int): Long =
        (bytes[at].toLong() and 0xFF) or
            ((bytes[at + 1].toLong() and 0xFF) shl 8) or
            ((bytes[at + 2].toLong() and 0xFF) shl 16) or
            ((bytes[at + 3].toLong() and 0xFF) shl 24)
}
