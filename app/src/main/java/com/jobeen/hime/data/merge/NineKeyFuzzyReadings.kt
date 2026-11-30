// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import com.jobeen.hime.base.util.PinYinUtil

/**
 * 九键模糊音读音索引（纯函数）：九键左栏按数字码查读音时，
 * 除精确读音外也给出模糊音派生的近音读音（标 near）。
 *
 * 读音按当前启用的模糊音组派生（声母组先变、韵母组再变、两段可连锁，如
 * chang + c_ch + an_ang → cang / chan / can），派生读音按
 * 其数字码（九键组码，见 [PinYinUtil.t9CodeOf]）入索引；
 * 查表时按码长从长到短（最长 6 码，与 [PinYinUtil] 同口径），
 * 每档精确在前、近音在后，同读音只留一次（首次命中为准，
 * 即最长码优先）。
 * 本索引只负责“读音有没有、近不近”；候选字仍由引擎出。
 * 全拼／双拼不走本索引（任务口径：先只做九键，不宣称全覆盖）。
 */
class NineKeyFuzzyReadings(groups: Set<String>) {

    data class Reading(val pinyin: String, val code: String, val near: Boolean)

    companion object {
        /** 声母组：第一段派生只用这些组。 */
        val INITIAL_GROUPS: Set<String> = setOf("z_zh", "c_ch", "s_sh", "n_l", "f_h", "r_l")

        /** 字母串 → 九键组码；任一字母无组码时返回 null（该读音不上九键索引）。 */
        fun codeOf(letters: String): String? {
            if (letters.isEmpty()) return null
            val sb = StringBuilder(letters.length)
            for (c in letters) {
                sb.append(PinYinUtil.t9CodeOf(c) ?: return null)
            }
            return sb.toString()
        }

        /**
         * 一读音的模糊派生（两段连锁）：先对原读音用声母组派生，
         * 再对每一起点用韵母组（非声母组）派生；排除原读音本身。
         * 声母派生本身也是近音（如 chang + c_ch → cang，只变
         * 声母、无韵母变化时仍须产出），故起点集整体进结果。
         */
        fun fuzzyVariants(reading: String, groups: Set<String>): Set<String> {
            if (groups.isEmpty()) return emptySet()
            val initials = groups.intersect(INITIAL_GROUPS)
            val finals = groups - INITIAL_GROUPS
            val starts = LinkedHashSet<String>()
            starts.add(reading)
            starts.addAll(FuzzySound.variantsFor(reading, initials))
            val out = LinkedHashSet<String>()
            out.addAll(starts)
            for (start in starts) {
                out.addAll(FuzzySound.variantsFor(start, finals))
            }
            out.remove(reading)
            return out
        }
    }

    private val index: Map<String, List<Reading>> = buildMap {
        for (syllable in PinYinUtil.allPinyin) {
            val code = codeOf(syllable) ?: continue
            fun add(key: String, reading: Reading) {
                getOrPut(key) { ArrayList() }.add(reading)
            }
            add(code, Reading(syllable, code, near = false))
            for (variant in fuzzyVariants(syllable, groups)) {
                val vCode = codeOf(variant) ?: continue
                add(vCode, Reading(syllable, vCode, near = true))
            }
        }
    }.mapValues { (_, readings) ->
        // 同码内精确在前、近音在后，同读音只留首次。
        readings.sortedBy { it.near }.distinctBy { it.pinyin }
    }

    /** 数字码（组码串）→ 读音：码长从长到短，精确在前、近音在后。 */
    fun options(code: String): List<Reading> {
        if (code.isEmpty()) return emptyList()
        val out = ArrayList<Reading>()
        val seen = HashSet<String>()
        for (length in minOf(6, code.length) downTo 1) {
            val bucket = index[code.substring(0, length)] ?: continue
            for (reading in bucket) {
                if (seen.add(reading.pinyin)) out.add(reading)
            }
        }
        return out
    }
}
