// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context

/**
 * F01 候选字卡查表（纯字节二分查找，不把整表建成 Map）。
 * 表文件按 UTF-8 键排序、行格式为 `键\t值`，与上游候选字卡实现
 * （候选字卡查表）同一口径：
 * 命中返回制表符后的值，未命中返回 null；构造时只持有字节数组，
 * 首次查找即复用，不重复读盘。
 * assets 侧四张表见 `app/src/main/assets/candidate-card/hime-notes.txt`。
 */
class CandidateCardTable(private val bytes: ByteArray) {

    fun lookup(key: String): String? {
        val target = key.encodeToByteArray()
        var low = if (bytes.firstOrNull() == '#'.code.toByte()) bytes.find(NEWLINE, 0) + 1 else 0
        var high = bytes.size
        while (low < high) {
            var start = low + (high - low) / 2
            while (start > low && bytes[start - 1] != NEWLINE) start--
            val end = bytes.find(NEWLINE, start)
            val tab = bytes.find(TAB, start, end)
            if (tab == end) return null
            val comparison = bytes.compareKey(start, tab, target)
            when {
                comparison < 0 -> low = if (end < high) end + 1 else high
                comparison > 0 -> high = start
                else -> return bytes.decodeToString(tab + 1, end)
            }
        }
        return null
    }

    private fun ByteArray.compareKey(start: Int, end: Int, target: ByteArray): Int {
        val length = end - start
        for (index in 0 until minOf(length, target.size)) {
            val difference = (this[start + index].toInt() and 0xff) - (target[index].toInt() and 0xff)
            if (difference != 0) return difference
        }
        return length - target.size
    }

    private fun ByteArray.find(value: Byte, start: Int, end: Int = size): Int {
        for (index in start until end) if (this[index] == value) return index
        return end
    }

    companion object {
        private const val NEWLINE: Byte = 10
        private const val TAB: Byte = 9

        /** assets 打开失败返回 null，不抛异常（调用方按“无数据”出 “—”）。 */
        fun fromAssets(context: Context, asset: String): CandidateCardTable? =
            runCatching {
                context.assets.open(asset).use { CandidateCardTable(it.readBytes()) }
            }.getOrNull()
    }
}
