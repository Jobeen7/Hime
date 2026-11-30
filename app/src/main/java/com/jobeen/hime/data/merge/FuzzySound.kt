// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 模糊音（纯函数，候选层）：模糊音只给候选，不改写原文。
 * 原串必须保留原样，防止 zhuang 被改写为 zuang 的热路径错字。
 * 止血说明：此前 normalize 对 zh/sh/ch/s/l/r 起首拼音做前缀替换，
 * 导致拼写正常的输入被改写；现已改为恒等返回，候选走 candidatesFor。
 *
 * 分组规则：按声母对与韵母尾分 11 组（z/zh、c/ch、s/sh、n/l、f/h、r/l、
 * an/ang、en/eng、in/ing、ian/iang、uan/uang），与拼写纠错补丁共用同一
 * 规则表（见 FuzzyPatch）。候选生成只产出派生音节串，不碰原文。
 * 全部规则编译为缓存正则，单次调用上限 32 派生、输入上限 32 字符，
 * 热路径可控、绝不抛异常。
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

    /** 分组 id（与偏好存储、补丁生成共用）。 */
    val GROUP_IDS: List<String> = listOf(
        "z_zh", "c_ch", "s_sh", "n_l", "f_h", "r_l",
        "an_ang", "en_eng", "in_ing", "ian_iang", "uan_uang",
    )

    /**
     * 分组规则（derive 方向原文，补丁生成时转 fuzz 降权）。
     * 格式 derive/<正则>/<替换>/，替换中 $1 为捕获组回填。
     */
    val GROUP_RULES: Map<String, List<String>> = mapOf(
        "z_zh" to listOf("derive/^zh/z/", "derive/^z([^h])/zh\$1/"),
        "c_ch" to listOf("derive/^ch/c/", "derive/^c([^h])/ch\$1/"),
        "s_sh" to listOf("derive/^sh/s/", "derive/^s([^h])/sh\$1/"),
        "n_l" to listOf("derive/^n/l/", "derive/^l/n/"),
        "f_h" to listOf("derive/^f/h/", "derive/^h/f/"),
        "r_l" to listOf("derive/^r/l/", "derive/^l/r/"),
        "an_ang" to listOf("derive/(^|[^iu])ang\$/\$1an/", "derive/(^|[^iu])an\$/\$1ang/"),
        "en_eng" to listOf("derive/eng\$/en/", "derive/en\$/eng/"),
        "in_ing" to listOf("derive/ing\$/in/", "derive/in\$/ing/"),
        "ian_iang" to listOf("derive/iang\$/ian/", "derive/ian\$/iang/"),
        "uan_uang" to listOf("derive/uang\$/uan/", "derive/uan\$/uang/"),
    )

    private const val MAX_VARIANTS = 32
    private const val MAX_INPUT = 32

    private data class CompiledRule(val regex: Regex, val replacement: String)

    private fun compile(rule: String): CompiledRule? {
        // derive/<pattern>/<replacement>/（pattern 内不以未转义 / 断行）
        if (!rule.startsWith("derive/")) return null
        val body = rule.removePrefix("derive/")
        val first = body.indexOf('/')
        if (first < 0) return null
        val pattern = body.substring(0, first)
        val rest = body.substring(first + 1)
        val last = rest.lastIndexOf('/')
        if (last < 0 || pattern.isEmpty()) return null
        val replacement = rest.substring(0, last)
        return try {
            CompiledRule(Regex(pattern), replacement)
        } catch (_: Exception) {
            null
        }
    }

    private val compiled: Map<String, List<CompiledRule>> by lazy {
        GROUP_RULES.mapValues { (_, rs) -> rs.mapNotNull { compile(it) } }
    }

    private fun expand(replacement: String, match: MatchResult): String {
        val sb = StringBuilder()
        var i = 0
        while (i < replacement.length) {
            val c = replacement[i]
            if (c == '$' && i + 1 < replacement.length && replacement[i + 1].isDigit()) {
                val idx = replacement[i + 1] - '0'
                sb.append(match.groupValues.getOrElse(idx) { "" })
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** 恒等：正确拼写不改写（止血）。仅做小写 trim，不做前缀替换。 */
    fun normalize(pinyin: String): String = pinyin.lowercase().trim()

    /** 起首模糊声母判定：仅看拼音起首是否命中模糊对（与 candidatesFor 的整串候选并存）。非拼音英文词不判模糊。 */
    fun isFuzzy(pinyin: String): Boolean {
        val p = pinyin.lowercase().trim()
        if (rules.keys.any { p.startsWith(it) && p.length > it.length }) return true
        return variantsFor(p, GROUP_IDS.toSet()).isNotEmpty()
    }

    /**
     * 分组派生：对启用组逐条套规则产出派生串（去重、排除原串、上限 32）。
     * 仅整串规则（^ 起首 / $ 结尾），不做音节内替换，保证派生可解释。
     */
    fun variantsFor(pinyin: String, groups: Set<String>): List<String> {
        val p = pinyin.lowercase().trim()
        if (p.isEmpty() || p.length > MAX_INPUT) return emptyList()
        if (!p.all { it in 'a'..'z' }) return emptyList()
        val out = LinkedHashSet<String>()
        for (g in groups) {
            val rs = compiled[g] ?: continue
            for (r in rs) {
                val m = r.regex.find(p) ?: continue
                val v = r.regex.replace(p) { expand(r.replacement, it) }
                if (v != p && v.isNotEmpty()) out.add(v)
                if (out.size >= MAX_VARIANTS) return out.take(MAX_VARIANTS)
            }
        }
        return out.take(MAX_VARIANTS)
    }

    /** 候选模糊：分组派生 + 旧声母表整串遍历纠错合并，不改原串。 */
    fun candidatesFor(pinyin: String): List<String> {
        val p = pinyin.lowercase().trim()
        if (p.isEmpty() || p.length > MAX_INPUT) return emptyList()
        val out = LinkedHashSet<String>()
        out.addAll(variantsFor(p, GROUP_IDS.toSet()))
        for ((k, v) in rules) {
            if (p.startsWith(k) && p.length > k.length) {
                out.add(v + p.substring(k.length))
            }
            val idx = p.indexOf(k)
            if (idx > 0) out.add(p.substring(0, idx) + v + p.substring(idx + k.length))
        }
        return out.distinct().filter { it != p }.take(64)
    }
}
