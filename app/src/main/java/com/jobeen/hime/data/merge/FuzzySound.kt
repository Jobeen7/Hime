// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 模糊音（纯函数，候选层）：模糊音只给候选，不改写原文。
 * 原串必须保留原样，防止 zhuang 被改写为 zuang 的热路径错字。
 * 止血说明：此前 normalize 对 zh/sh/ch/s/l/r 起首拼音做前缀替换，
 * 导致拼写正常的输入被改写；现已改为恒等返回，候选走 candidatesFor。
 */
object FuzzySound {

    private val rules = mapOf(
        "zh" to "z",
        "ch" to "c",
        "sh" to "s",
        "s" to "z",
        "l" to "n",
        "r" to "l",
        "f" to "h",
        "k" to "g",
        "p" to "b",
        "t" to "d"
    )

    /** 恒等：正确拼写不改写（止血）。仅做小写 trim，不做前缀替换。 */
    fun normalize(pinyin: String): String = pinyin.lowercase().trim()

    /** 起首模糊声母判定：仅看拼音起首是否命中模糊对（与 candidatesFor 的整串候选并存）。非拼音英文词不判模糊。 */
    fun isFuzzy(pinyin: String): Boolean {
        val p = pinyin.lowercase().trim()
        return rules.keys.any { p.startsWith(it) && p.length > it.length }
    }

    /** 候选模糊：按整音节/整串遍历纠错，不只前缀最长；返回候选列表不改原串。 */
    fun candidatesFor(pinyin: String): List<String> {
        val p = pinyin.lowercase().trim()
        if (p.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        for ((k, v) in rules) {
            if (p.startsWith(k) && p.length > k.length) {
                out.add(v + p.substring(k.length))
            }
            // 音节内含模糊也给候选（整串遍历）
            val idx = p.indexOf(k)
            if (idx > 0) out.add(p.substring(0, idx) + v + p.substring(idx + k.length))
        }
        return out.distinct().filter { it != p }
    }
}
