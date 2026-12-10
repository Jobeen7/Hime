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

    /**
     * 一读音的索引条目：[pinyin] 是待给出的读音，[code] 是它所匹配
     * 的九键组码，[near] 为真表示模糊派生。[typed] 是派生来源读音：
     * 近音条目记它由哪个精确读音模糊而来（如 su 的 typed 是 shu），
     * 精确条目 typed == pinyin。栏层合并（[railOptions]）靠它找主读音。
     */
    data class Reading(val pinyin: String, val code: String, val near: Boolean, val typed: String)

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
            add(code, Reading(syllable, code, near = false, typed = syllable))
            for (variant in fuzzyVariants(syllable, groups)) {
                val vCode = codeOf(variant) ?: continue
                add(vCode, Reading(syllable, vCode, near = true, typed = variant))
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

    /**
     * 与 [options] 同查表、但不按读音跨档去重：同一读音的精确项与
     * 近音项都保留（如 min 的三键精确项与 ming 派生的四键近音项）。
     * 只供 [railOptions] 用——栏层合并要先按“已选 > 精确 > 近音”
     * 对同读音取舍，[options] 的“最长码优先、只留一次”会把精确
     * min 藏到近音 min 后面，栏层就再也分不清（见 NineKeyFuzzyRailTest
     * 的 min 不被 ming 吞的用例）。[options] 本身不动。
     */
    fun readings(code: String): List<Reading> {
        if (code.isEmpty()) return emptyList()
        val out = ArrayList<Reading>()
        for (length in minOf(6, code.length) downTo 1) {
            val bucket = index[code.substring(0, length)] ?: continue
            out.addAll(bucket)
        }
        return out
    }
}

/**
 * 九键左栏一个可点选项：主读音 [pinyin]（点选时向引擎送 [spelling]，
 * 即主读音拼写，不送别名）+ 同组近音别名 [aliases]。显示标签是
 * `shu/su` 形（无别名时就是主读音本身）；[matches] 供高亮判定，
 * 任一读音的候选词都能让这一项高亮。
 */
data class SyllableOption(
    val pinyin: String,
    val digitLength: Int,
    val spelling: String,
    val near: Boolean,
    val aliases: List<String> = emptyList(),
) {
    val label: String get() = if (aliases.isEmpty()) pinyin else "$pinyin/${aliases.joinToString("/")}"
    fun matches(reading: String): Boolean = reading == pinyin || reading in aliases
}

/**
 * 九键左栏双读音合并（纯函数，§3.1-18 显示层）：把一对模糊双读音并成
 * 一个可点选项，不在列表里重复同一读音。
 *
 * 输入须是 [NineKeyFuzzyReadings.readings] 的原始结果（不要用
 * [NineKeyFuzzyReadings.options]：它跨档去重，会把精确 min 藏到
 * 近音 min 后面）。步骤：先按读音去重（已选 > 精确 > 近音），再合
 * 并别名，最后按键数降序（稳定排序，同键数保持输入顺序）。
 *
 * 合并条件（须同时满足）：近音项以近音身份在栏内，且与精确项消费
 * 相同按键数；它的派生来源（[NineKeyFuzzyReadings.Reading.typed]）
 * 在栏内以精确身份出现、按键数也相同；该精确项不是用户已明确选过
 * 的切分（[selectedSpelling] + [selectedLength] 不变时不合并）。
 * 两道防吞 guard 由去重与条件本身保证：有独立短切分的读音（如三键
 * 精确 min）先在去重里赢过四键近音 min，不会被 ming 吞掉；派生来源
 * 不在栏内的无关读音（如 qiu）不参与合并。
 */
fun railOptions(
    readings: List<NineKeyFuzzyReadings.Reading>,
    selectedSpelling: String? = null,
    selectedLength: Int = -1,
): List<SyllableOption> {
    if (readings.isEmpty()) return emptyList()
    // 1. 同读音去重：已选 > 精确 > 近音；同级取首次（输入已是码长降序）。
    val rank: (NineKeyFuzzyReadings.Reading) -> Int = { r ->
        when {
            selectedSpelling != null && r.pinyin == selectedSpelling &&
                r.code.length == selectedLength -> 0
            !r.near -> 1
            else -> 2
        }
    }
    val deduped = ArrayList<NineKeyFuzzyReadings.Reading>()
    val bestByPinyin = LinkedHashMap<String, NineKeyFuzzyReadings.Reading>()
    for (r in readings) {
        val cur = bestByPinyin[r.pinyin]
        if (cur == null || rank(r) < rank(cur)) bestByPinyin[r.pinyin] = r
    }
    deduped.addAll(bestByPinyin.values)
    val exactByPinyin = deduped.filter { !it.near }.associateBy { it.pinyin }
    // 2. 合并别名：近音项折叠进其 typed 主读音的精确项。
    val aliasesByPrimary = LinkedHashMap<String, MutableList<String>>()
    val mergedNear = HashSet<String>()
    for (other in deduped) {
        if (!other.near) continue
        val primary = exactByPinyin[other.typed] ?: continue
        if (other.code.length != primary.code.length) continue
        if (selectedSpelling != null && primary.pinyin == selectedSpelling &&
            primary.code.length == selectedLength
        ) continue
        aliasesByPrimary.getOrPut(primary.pinyin) { ArrayList() }.add(other.pinyin)
        mergedNear.add(other.pinyin)
    }
    // 3. 被合并的近音项出栏；其余按按键数降序（稳定排序）。
    return deduped
        .filterNot { it.pinyin in mergedNear }
        .map {
            SyllableOption(
                pinyin = it.pinyin,
                digitLength = it.code.length,
                spelling = it.pinyin,
                near = it.near,
                aliases = aliasesByPrimary[it.pinyin].orEmpty(),
            )
        }
        .sortedByDescending { it.digitLength }
}
