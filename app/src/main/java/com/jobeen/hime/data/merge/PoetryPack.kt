// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.data.clipboard.sync.ClipSyncWire
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * 诗词提示词包（E03 文曲星）：`.bwx` 二进制包读取器。
 *
 * 词包把“诗名／诗句 → 整首”编成一张开放寻址哈希表：整包内存映射后
 * 直接查表，不解析、不建库、不读全包进堆；查询只在输入候选刷新时
 * 发生，单次为一次哈希探测。
 *
 * 包格式（全部小端，编译器见 `tools/poetry_pack.py`）：
 *
 *     header   48 B : magic "BWX1" / u16 version / u16 titleLen /
 *                     u32 keyCount / u32 recCount / u32 contentCount /
 *                     u32 arenaSize / u32 hashCap /
 *                     u32 offHash / offKeys / offRecs / offContents / offArena
 *     hash     hashCap * u32    开放寻址表，0 = 空槽，否则 keyId + 1
 *     keys     keyCount * 12 B  u32 keyOff / u16 keyLen / u16 recCount / u32 recStart
 *     recs     recCount * 4 B   u32 (type << 30 | contentId)，type 1=标题 2=分句 3=全文
 *     contents contentCount * 8 B  u32 off / u32 len（指向 arena）
 *     arena    原文 UTF-8 拼接区（key 与 content 共用，content 去重后只存一份）
 *
 * 索引规则：
 *
 *  * 标题键（TYPE_TITLE）：用诗名查，上屏整首正文；
 *  * 分句键（TYPE_LINE）：用正文按标点切出的分句查，上屏整首正文；
 *  * 全文键（TYPE_FULL）：用去空白后的整首正文查，上屏 = 诗名（双向）。
 *
 * 损坏／非本格式文件返回 null，不抛到调用方；文件名只取 ASCII
 *（见 [PoetryStore] 的导入校验），显示名走包内标题字段。
 */
class PoetryPack private constructor(
    private val raf: RandomAccessFile,
    val file: File,
    private val buf: ByteBuffer,
    val keyCount: Int,
    private val contentCount: Int,
    private val hashCap: Int,
    private val offHash: Int,
    private val offKeys: Int,
    private val offRecs: Int,
    private val offContents: Int,
    private val offArena: Int,
    private val titleLen: Int,
    private val recCount: Int,
    private val arenaSize: Int,
) : AutoCloseable {

    /** 包 id：文件名去掉 `.bwx`（如 `tangshi1000`）；启用状态一律按 id 存。 */
    val name: String = file.name.removeSuffix(SUFFIX)

    /** 包的中文名（编译时从源文本首个 `#` 行取），没有就用文件名。 */
    val title: String
        get() = if (titleLen > 0) readUtf8(offArena, titleLen) else name

    /** 一条命中：type 为 [TYPE_TITLE]、[TYPE_LINE] 或 [TYPE_FULL]，text 为要上屏的内容。 */
    data class Hit(val type: Int, val text: String)

    fun lookup(key: String): List<Hit> {
        if (key.isEmpty()) return emptyList()
        val mask = hashCap - 1
        var slot = fnv1a32(key) and mask
        var probe = 0
        while (probe < hashCap) {
            val value = buf.getInt(offHash + slot * 4)
            if (value == 0) return emptyList()
            val kid = value - 1
            if (kid in 0 until keyCount && keyText(kid) == key) {
                val row = offKeys + kid * KEY_ROW
                val rcount = buf.getShort(row + 6).toInt() and 0xFFFF
                val rstart = buf.getInt(row + 8)
                if (rstart < 0 || rcount > MAX_HITS_PER_KEY || rstart > recCount - rcount) {
                    return emptyList()
                }
                val out = ArrayList<Hit>(rcount)
                for (i in 0 until rcount) {
                    val packed = buf.getInt(offRecs + (rstart + i) * 4)
                    val type = packed ushr 30
                    val cid = packed and 0x3FFFFFFF
                    when (type) {
                        TYPE_FULL -> if (cid in 0 until keyCount) out.add(Hit(TYPE_FULL, keyText(cid)))
                        else -> if (cid in 0 until contentCount) out.add(Hit(type, contentText(cid)))
                    }
                }
                return out
            }
            slot = (slot + 1) and mask
            probe++
        }
        return emptyList()
    }

    private fun keyText(kid: Int): String {
        val row = offKeys + kid * KEY_ROW
        val off = buf.getInt(row)
        val len = buf.getShort(row + 4).toInt() and 0xFFFF
        return readUtf8(offArena + off, len)
    }

    private fun contentText(cid: Int): String {
        val row = offContents + cid * CONTENT_ROW
        val off = buf.getInt(row)
        val len = buf.getInt(row + 4)
        return readUtf8(offArena + off, len)
    }

    private fun readUtf8(offset: Int, length: Int): String {
        // 先验界再分配：偏移/长度来自包内字段，越界一律空串。
        if (length <= 0 || offset < offArena || length > arenaSize ||
            offset - offArena > arenaSize - length
        ) return ""
        val bytes = ByteArray(length)
        val slice = buf.duplicate()
        slice.position(offset)
        slice.get(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    override fun close() {
        runCatching { raf.close() }
    }

    companion object {
        const val TYPE_TITLE = 1
        const val TYPE_LINE = 2
        const val TYPE_FULL = 3

        const val SUFFIX = ".bwx"
        private const val MAGIC = "BWX1"
        private const val HEADER_SIZE = 48
        private const val KEY_ROW = 12
        private const val CONTENT_ROW = 8
        private const val MAX_HITS_PER_KEY = 256

        /** 单个词包体积上限（64 MiB）：导入校验与打开共用，超限拒绝不读。 */
        const val MAX_PACK_BYTES = 64L * 1024L * 1024L

        fun open(file: File): PoetryPack? = runCatching {
            if (!file.isFile || file.length() > MAX_PACK_BYTES) return null
            val raf = RandomAccessFile(file, "r")
            val size = raf.length()
            if (size < HEADER_SIZE) {
                raf.close()
                return null
            }
            val buf: ByteBuffer = raf.channel
                .map(FileChannel.MapMode.READ_ONLY, 0, size)
                .order(ByteOrder.LITTLE_ENDIAN)
            val magic = ByteArray(4)
            val head = buf.duplicate()
            head.position(0)
            head.get(magic)
            if (String(magic, Charsets.US_ASCII) != MAGIC) {
                raf.close()
                return null
            }
            var pos = 4
            buf.getShort(pos).toInt() // version：当前只认布局，不校验取值
            pos += 2
            val titleLen = buf.getShort(pos).toInt() and 0xFFFF
            pos += 2
            val keyCount = buf.getInt(pos); pos += 4
            val recCount = buf.getInt(pos); pos += 4
            val contentCount = buf.getInt(pos); pos += 4
            val arenaSize = buf.getInt(pos); pos += 4
            val hashCap = buf.getInt(pos); pos += 4
            val offHash = buf.getInt(pos); pos += 4
            val offKeys = buf.getInt(pos); pos += 4
            val offRecs = buf.getInt(pos); pos += 4
            val offContents = buf.getInt(pos); pos += 4
            val offArena = buf.getInt(pos)
            // 头字段全验界：计数非负、hashCap 为 2 的幂、各表区间落在
            // 文件内（Long 运算防 Int 溢出），否则整包拒绝。
            fun rangeOk(off: Int, count: Int, row: Int): Boolean =
                off >= HEADER_SIZE && count >= 0 &&
                    off.toLong() + count.toLong() * row <= size
            val valid = keyCount > 0 && contentCount >= 0 && recCount >= 0 &&
                hashCap > 0 && (hashCap and (hashCap - 1)) == 0 &&
                rangeOk(offHash, hashCap, 4) && rangeOk(offKeys, keyCount, KEY_ROW) &&
                rangeOk(offRecs, recCount, 4) && rangeOk(offContents, contentCount, CONTENT_ROW) &&
                rangeOk(offArena, arenaSize, 1) && titleLen <= arenaSize
            if (!valid) {
                raf.close()
                return null
            }
            PoetryPack(
                raf = raf,
                file = file,
                buf = buf,
                keyCount = keyCount,
                contentCount = contentCount,
                hashCap = hashCap,
                offHash = offHash,
                offKeys = offKeys,
                offRecs = offRecs,
                offContents = offContents,
                offArena = offArena,
                titleLen = titleLen,
                recCount = recCount,
                arenaSize = arenaSize,
            )
        }.getOrNull()

        /**
         * 与 `tools/poetry_pack.py` 的 fnv1a32 一致；唯一实现见
         * [ClipSyncWire.fnv1aHex]（UTF-8 字节域），此处只把 hex 转回
         * Int（位恒等，槽位计算不变，见 fnv1a32_matchesCompiler）。
         */
        fun fnv1a32(text: String): Int =
            ClipSyncWire.fnv1aHex(text.toByteArray(Charsets.UTF_8)).toUInt(16).toInt()
    }
}
