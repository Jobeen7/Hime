// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 把词库里的义项渲染成一行释义（E04，纯函数，不依赖 Android）。
 *
 * 打包时所有信息都留着，这里按选项决定**显示什么、显示多少**：
 * 词性前缀、语体/领域标签、量词注、义项个数、每条字符上限。
 * 机制取自源实现（只学机制，不复制数据）。
 */
object GlossaryFormatter {
    /** 词性名，下标与 `.bge` 里的 pos id 一致。 */
    val POS_NAMES =
        arrayOf(
            "", "n.", "v.", "adj.", "adv.", "prep.", "conj.", "pron.", "num.", "interj.", "part.", "meas.",
        )

    /** 标签的中文短名，下标 = label id - 1。前 [STYLE_MAX_ID] 个是语体，其后是领域。 */
    val LABEL_NAMES =
        arrayOf(
            "书面", "口语", "俚语", "方言", "旧", "古", "敬", "贬", "婉", "外来",
            "喻", "直译", "拟声", "网络", "构词",
            "计算机", "数学", "化学", "物理", "医学", "中医", "佛教", "体育", "植物", "地质",
            "解剖", "成语", "人名", "台湾", "鸟类",
        )

    /** 语体标签的 id 上界（含）；大于它的都是领域标签。 */
    const val STYLE_MAX_ID = 15

    /** 显示选项：缺省值与源实现一致（词性/语体/量词显示，领域不显示）。 */
    data class Options(
        val showPos: Boolean = true,
        val showStyle: Boolean = true,
        val showDomain: Boolean = false,
        val showCl: Boolean = true,
    )

    private val CL_RE = Regex("〔CL:[^〕]*〕")
    private val SPACES = Regex("[ ]{2,}")

    /** 渲染一条释义；没有可用内容时返回 `null`。 */
    fun format(
        senses: List<GlossaryPack.Sense>,
        maxSenses: Int,
        maxChars: Int,
        options: Options = Options(),
    ): String? {
        if (senses.isEmpty()) return null
        val limit = if (maxSenses >= senses.size) senses.size else maxSenses.coerceAtLeast(1)
        val parts = ArrayList<String>(limit)
        for (i in 0 until limit) {
            val one = renderOne(senses[i], maxChars, options)
            if (one.isNotEmpty()) parts.add(one)
        }
        if (parts.isEmpty()) return null
        return parts.joinToString(SEP)
    }

    private fun renderOne(
        sense: GlossaryPack.Sense,
        maxChars: Int,
        options: Options,
    ): String {
        val sb = StringBuilder()
        if (options.showPos) {
            val pos = POS_NAMES.getOrNull(sense.pos).orEmpty()
            if (pos.isNotEmpty()) sb.append(pos).append(' ')
        }
        val label = labelOf(sense, options)
        if (label != null) sb.append('（').append(label).append('）')
        var text = sense.text
        if (!options.showCl) text = CL_RE.replace(text, "")
        text = SPACES.replace(text.trim(), " ")
        sb.append(withFurigana(text))
        return truncate(sb.toString(), maxChars)
    }

    /**
     * 日语释义存成「訳|かな」，例如 `開発する|かいはつする`。
     *
     * 渲染成 `開発(かいはつ)する`：先把两边的公共假名尾巴（这里是 `する`）剥出来，
     * 剩下的汉字部分加括号读音，尾巴原样接回。剥不动就退化成 `訳(かな)`。
     *
     * Hime 目前只做英语（Q35，日语未核对不加载）：英文释义不含 `|`，
     * 本分支对英文是直通；保留分支只为格式与源实现一致，不代表日语可用。
     */
    private fun withFurigana(raw: String): String {
        val bar = raw.indexOf('|')
        if (bar <= 0 || bar == raw.length - 1) return raw
        val word = raw.substring(0, bar).trim()
        val reading = raw.substring(bar + 1).trim()
        if (word.isEmpty() || reading.isEmpty()) return raw.substring(0, bar).trim()
        var k = 0
        while (k < word.length && k < reading.length) {
            val a = word[word.length - 1 - k]
            val b = reading[reading.length - 1 - k]
            if (a != b || !isKana(a)) break
            k++
        }
        val head = word.dropLast(k)
        val kana = reading.dropLast(k)
        // 整词都是假名（ありがとう|ありがとう）：正文本身就是读音，不用再标一遍
        if (head.isEmpty()) return word
        if (kana.isEmpty()) return "$word($reading)"
        return "$head($kana)${word.takeLast(k)}"
    }

    private fun isKana(c: Char): Boolean =
        c in '\u3041'..'\u3096' || c in '\u30A1'..'\u30FA' || c == '\u30FC' || c == '\u30FB'

    private fun labelOf(sense: GlossaryPack.Sense, options: Options): String? {
        for (id in intArrayOf(sense.label1, sense.label2)) {
            if (id <= 0) continue
            val isStyle = id <= STYLE_MAX_ID
            if (isStyle && !options.showStyle) continue
            if (!isStyle && !options.showDomain) continue
            val name = LABEL_NAMES.getOrNull(id - 1) ?: continue
            return name
        }
        return null
    }

    private fun truncate(
        s: String,
        maxChars: Int,
    ): String = if (s.length <= maxChars) s else s.take((maxChars - 1).coerceAtLeast(1)).trimEnd() + "…"

    /** 义项之间的分隔符。 */
    const val SEP = " ｜ "
}
