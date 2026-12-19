// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets

/**
 * 外语学习词库（`.bge`）的只读 mmap 读取器（E04，纯函数，不依赖 Android）。
 *
 * 格式与生成脚本一致（见源实现的 `tools/glossary_pack.py`，Hime 只学格式、
 * 不复制其代码），全部小端：
 * ```
 * 0   4  magic 'BGE1'
 * 4   2  version
 * 6   2  flags
 * 8   4  lang
 * 12  4  entryCount
 * 16  4  senseCount
 * 20  4  offKeys     entryCount × 12，按 key 的 UTF-8 字节升序
 * 24  4  offRecs     senseCount × 10，义项在 arena 里的偏移/长度/词性/标签
 * 28  4  offArena    key 与义项文本共用的字符串区
 * 32  4  arenaSize
 * 36  4  dataSum
 * 40  8  buildTime
 * ```
 * KEY：`u32 keyOff / u16 keyLen / u32 recStart / u16 senseCount`
 * REC：`u32 textOff / u16 textLen / u8 pos / u8 label1 / u8 label2 / u8 rsv`
 *
 * 文件只读、不建全量 HashMap，靠二分查找定位，单次查询 1–3 µs，
 * 内存占用只是 mmap 的虚拟地址。
 *
 * Hime 只接受英语包（`lang == LANG_EN`，见 [GlossaryStore]）：日语包的
 * 数据是 LLM 批量生成的（Q35），上游词典来源与许可证均未注明，核对出
 * 可合规分发的许可证之前不加载、不出现。
 */
class GlossaryPack private constructor(
    val file: File,
    private val buf: MappedByteBuffer,
) : AutoCloseable {
    /** 词条数。 */
    val entryCount: Int

    /** 义项数（一个词可以有多条）。 */
    val senseCount: Int

    /** 语言代码（'en' = 0x6E65，'ja' = 0x6A61）。 */
    val lang: Int

    /** 生成时间（unix 秒）。 */
    val buildTime: Long

    private val offKeys: Int
    private val offRecs: Int
    private val offArena: Int
    private val arenaSize: Int

    init {
        buf.order(ByteOrder.LITTLE_ENDIAN)
        require(buf.getInt(0) == MAGIC) { "不是 .bge 文件：${file.name}" }
        lang = buf.getInt(8)
        entryCount = buf.getInt(12)
        senseCount = buf.getInt(16)
        offKeys = buf.getInt(20)
        offRecs = buf.getInt(24)
        offArena = buf.getInt(28)
        arenaSize = buf.getInt(32)
        buildTime = buf.getLong(40)
        // 头字段验界：计数非负、各表区间落在文件内，否则整包拒绝
        // （open 的 runCatching 把 require 失败翻成 null）。
        val size = buf.capacity().toLong()
        fun rangeOk(off: Int, count: Int, row: Int): Boolean =
            off >= HEADER_SIZE && count >= 0 && off.toLong() + count.toLong() * row <= size
        require(entryCount >= 0 && senseCount >= 0) { "bad counts" }
        require(rangeOk(offKeys, entryCount, KEY_SIZE)) { "keys out of range" }
        require(rangeOk(offRecs, senseCount, REC_SIZE)) { "recs out of range" }
        require(rangeOk(offArena, arenaSize, 1)) { "arena out of range" }
    }

    /** 一条义项。 */
    class Sense(
        /** 义项正文（可能带行内注 `〔CL: 个〕`）。 */
        val text: String,
        /** 词性 id，见 [GlossaryFormatter.POS_NAMES]。 */
        val pos: Int,
        /** 语体/领域标签 id，0 表示没有。 */
        val label1: Int,
        val label2: Int,
    )

    private fun keyOff(i: Int): Int = offArena + buf.getInt(offKeys + i * KEY_SIZE)
    private fun keyLen(i: Int): Int = buf.getShort(offKeys + i * KEY_SIZE + 4).toInt() and 0xFFFF
    private fun recStart(i: Int): Int = buf.getInt(offKeys + i * KEY_SIZE + 6)
    private fun recCount(i: Int): Int = buf.getShort(offKeys + i * KEY_SIZE + 10).toInt() and 0xFFFF

    /**
     * 从 arena 里切出 [len] 字节并解码成字符串。
     *
     * 注意：不能用 `ByteBuffer.get(int, byte[], int, int)` —— 那是 Java 13 的绝对批量读，
     * Android 12（API 31）上会抛 `NoSuchMethodError`。这里走 `duplicate()` + `slice()`，
     * 从 API 1 就有，而且 `CharsetDecoder` 能正确处理被切断的多字节序列。
     */
    private fun readString(
        base: Int,
        len: Int,
    ): String {
        if (len <= 0 || base < offArena || len > arenaSize ||
            base - offArena > arenaSize - len
        ) return ""
        val d = buf.duplicate()
        d.position(base)
        d.limit(base + len)
        return StandardCharsets.UTF_8.decode(d.slice()).toString()
    }

    /** 比较第 [i] 个词的 key 与目标字节串；只做单字节绝对读，不分配临时数组。 */
    private fun compareKey(
        i: Int,
        target: ByteArray,
    ): Int {
        val base = keyOff(i)
        val len = keyLen(i)
        if (base < offArena || len > arenaSize || base - offArena > arenaSize - len) return 1
        val n = if (len < target.size) len else target.size
        for (k in 0 until n) {
            val x = buf.get(base + k).toInt() and 0xFF
            val y = target[k].toInt() and 0xFF
            if (x != y) return x - y
        }
        return len - target.size
    }

    /** 把所有义项挂到 [out] 上；找不到返回 `null`。 */
    fun lookup(word: String): List<Sense>? {
        val target = word.toByteArray(StandardCharsets.UTF_8)
        var lo = 0
        var hi = entryCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cmp = compareKey(mid, target)
            when {
                cmp == 0 -> return sensesAt(recStart(mid), recCount(mid))
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return null
    }

    private fun sensesAt(
        start: Int,
        cnt: Int,
    ): List<Sense> {
        if (start < 0 || cnt < 0 || start > senseCount - cnt) return emptyList()
        val capped = minOf(cnt, MAX_SENSES_PER_ENTRY)
        val out = ArrayList<Sense>(capped)
        for (j in start until start + capped) {
            val base = offRecs + j * REC_SIZE
            val off = offArena + buf.getInt(base)
            val len = buf.getShort(base + 4).toInt() and 0xFFFF
            val pos = buf.get(base + 6).toInt()
            val l1 = buf.get(base + 7).toInt()
            val l2 = buf.get(base + 8).toInt()
            out.add(Sense(readString(off, len), pos, l1, l2))
        }
        return out
    }

    companion object {
        const val MAGIC = 0x31454742
        const val HEADER_SIZE = 48
        const val KEY_SIZE = 12
        const val REC_SIZE = 10
        private const val MAX_PACK_BYTES = 256L * 1024 * 1024
        private const val MAX_SENSES_PER_ENTRY = 64

        /** 英语（'en' 大端字符值，与 .bge 头部的 lang 编码一致）。 */
        const val LANG_EN = 0x00006E65

        /** Validate an install candidate without mmap so Windows can rename it after validation. */
        fun isValidFile(file: File, expectedLang: Int): Boolean = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val size = raf.length()
                if (size !in HEADER_SIZE.toLong()..MAX_PACK_BYTES) return false
                val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
                raf.readFully(header.array())
                if (header.getInt(0) != MAGIC || header.getInt(8) != expectedLang) return false

                val entryCount = header.getInt(12)
                val senseCount = header.getInt(16)
                val offKeys = header.getInt(20)
                val offRecs = header.getInt(24)
                val offArena = header.getInt(28)
                val arenaSize = header.getInt(32)
                fun rangeOk(off: Int, count: Int, rowSize: Int): Boolean =
                    off >= HEADER_SIZE && count >= 0 &&
                        off.toLong() + count.toLong() * rowSize <= size

                entryCount >= 0 && senseCount >= 0 &&
                    rangeOk(offKeys, entryCount, KEY_SIZE) &&
                    rangeOk(offRecs, senseCount, REC_SIZE) &&
                    rangeOk(offArena, arenaSize, 1)
            }
        }.getOrDefault(false)

        fun open(file: File): GlossaryPack? =
            runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val ch = raf.channel
                    if (ch.size() < HEADER_SIZE || ch.size() > MAX_PACK_BYTES) return null
                    val map = ch.map(FileChannel.MapMode.READ_ONLY, 0, ch.size())
                    GlossaryPack(file, map)
                }
            }.getOrNull()
    }

    override fun close() {
        // mmap 由 GC 回收；这里只是让调用方可以显式“结束使用”。
    }
}
