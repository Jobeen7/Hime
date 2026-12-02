// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/** 测试用最小合法 .bge 生成器：与 glossary_pack.py 同格式（LE，见 GlossaryPack 头注）。 */
object TestGlossaryPack {

    fun build(
        entries: List<Pair<String, List<GlossaryPack.Sense>>>,
        lang: Int = GlossaryPack.LANG_EN,
    ): ByteArray {
        // key 按 UTF-8 字节升序（无符号比较），与读取器的二分查找口径一致。
        val sorted = entries.sortedWith(Comparator { a, b ->
            val x = a.first.toByteArray(StandardCharsets.UTF_8)
            val y = b.first.toByteArray(StandardCharsets.UTF_8)
            val n = minOf(x.size, y.size)
            for (i in 0 until n) {
                val d = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
                if (d != 0) return@Comparator d
            }
            x.size - y.size
        })
        val arena = ArrayList<Byte>()
        fun arenaPut(bytes: ByteArray): Int {
            val off = arena.size
            bytes.forEach { arena.add(it) }
            return off
        }
        val keyOffsets = sorted.map { arenaPut(it.first.toByteArray(StandardCharsets.UTF_8)) }
        val senseOffsets = sorted.map { (_, senses) ->
            senses.map { arenaPut(it.text.toByteArray(StandardCharsets.UTF_8)) }
        }
        val entryCount = sorted.size
        val senseCount = sorted.sumOf { it.second.size }
        val offKeys = GlossaryPack.HEADER_SIZE
        val offRecs = offKeys + entryCount * GlossaryPack.KEY_SIZE
        val offArena = offRecs + senseCount * GlossaryPack.REC_SIZE
        val total = offArena + arena.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(GlossaryPack.MAGIC)
        buf.putShort(1)
        buf.putShort(0)
        buf.putInt(lang)
        buf.putInt(entryCount)
        buf.putInt(senseCount)
        buf.putInt(offKeys)
        buf.putInt(offRecs)
        buf.putInt(offArena)
        buf.putInt(arena.size)
        buf.putInt(0)
        buf.putLong(0L)
        var recStart = 0
        for (i in sorted.indices) {
            val keyBytes = sorted[i].first.toByteArray(StandardCharsets.UTF_8)
            buf.putInt(keyOffsets[i])
            buf.putShort(keyBytes.size.toShort())
            buf.putInt(recStart)
            buf.putShort(sorted[i].second.size.toShort())
            recStart += sorted[i].second.size
        }
        for (i in sorted.indices) {
            for (j in sorted[i].second.indices) {
                val sense = sorted[i].second[j]
                val textBytes = sense.text.toByteArray(StandardCharsets.UTF_8)
                buf.putInt(senseOffsets[i][j])
                buf.putShort(textBytes.size.toShort())
                buf.put(sense.pos.toByte())
                buf.put(sense.label1.toByte())
                buf.put(sense.label2.toByte())
                buf.put(0)
            }
        }
        arena.forEach { buf.put(it) }
        return buf.array()
    }
}
