// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.PinYinUtil

/**
 * 真实拼音音节切分（纯函数）：把一串字母按标准音节表切为音节。
 * 与 [NeighborCorrection.splitSyllables] 的旧 5 字符截断不同，
 * 本切分器按 [PinYinUtil.allPinyin] 做带回溯的最长匹配，
 * 优先长音节（如 xian 不切成 xi + an）；整串无合法切分时
 * 退回逐字兜底（每字自成一段），永不抛异常、永不丢字符。
 * 输入上限 64 字符（组字串不会更长），超长截断。
 */
object SyllableSegmenter {

    private const val MAX_INPUT = 64
    private const val MAX_SYLLABLE = 6

    fun segment(code: String): List<String> {
        val s = code.lowercase().take(MAX_INPUT)
        if (s.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        var pos = 0
        while (pos < s.length) {
            val best = bestSegment(s, pos)
            if (best != null) {
                out.addAll(best)
                pos = s.length
            } else {
                // 该位置起无任何合法音节：单字兜底一段，继续向后找。
                out.add(s[pos].toString())
                pos++
            }
        }
        return out
    }

    /**
     * 从 [start] 起的一次完整切分（带回溯，优先长音节）；
     * 整段无合法切分返回 null。非 a-z 字符不成音节、直接失败，
     * 由调用方逐字兜底。
     */
    private fun bestSegment(s: String, start: Int): List<String>? {
        // 备忘：pos -> 切分结果（null = 此处起无解），防指数回溯。
        val memo = HashMap<Int, List<String>?>()
        fun solve(pos: Int): List<String>? {
            if (pos >= s.length) return emptyList()
            if (memo.containsKey(pos)) return memo[pos] // 失败（null）也要命中备忘，否则指数回溯
            val c = s[pos]
            if (c !in 'a'..'z') {
                memo[pos] = null
                return null
            }
            val maxLen = minOf(MAX_SYLLABLE, s.length - pos)
            for (len in maxLen downTo 1) {
                val cand = s.substring(pos, pos + len)
                if (cand !in PinYinUtil.allPinyin) continue
                val rest = solve(pos + len)
                if (rest != null) {
                    val result = listOf(cand) + rest
                    memo[pos] = result
                    return result
                }
            }
            memo[pos] = null
            return null
        }
        return solve(start)
    }
}
