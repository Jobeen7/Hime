// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 粤语拼音查词模型（F04a，纯函数）：JVM 侧对随包韵书的验证模型，
 * 不是 librime 的复刻——真机候选由引擎（Rime 部署后的方案）产出，
 * 本模型只证明随包词典确实能把无声调粤拼输入切成音节并查到候选。
 *
 * 词典格式（Rime dict yaml）：`...` 标头之后每行 `词\t码\t权重?`；
 * 词组表（`use_preset_vocabulary`）的行码为空，码由字表逐字派生
 * （取每字首个读音；多音字只取首读——与 Rime 全读音派生不同，
 * 此处只作验证，不冒充引擎行为）。
 * 输入为无声调粤拼（与方案一致：`jyutping.schema.yaml` 为無聲調）；
 * 键入的声调数字 1–6 与空格/撇号在切分前去掉。
 */
object JyutpingLookup {

    data class Entry(val word: String, val code: String, val weight: Long)

    data class DictData(
        val entries: List<Entry>,
        /** 空码行（词组表 preset vocabulary）：码待派生。 */
        val wordOnly: List<String>,
        val skipped: Int,
    ) {
        /** 码 → 词条（文件顺序；同码多词保持文件序）。 */
        val byCode: Map<String, List<Entry>> by lazy {
            entries.groupBy { it.code }
        }
        /** 全部音节（由码切分出）；切分用最长匹配。 */
        val syllables: Set<String> by lazy {
            entries.flatMap { it.code.split(' ').filter { s -> s.isNotEmpty() } }.toSet()
        }
        /** 单字 → 首个读音（词组码派生用）。 */
        val singleCharReading: Map<Char, String> by lazy {
            val map = linkedMapOf<Char, String>()
            for (e in entries) {
                if (e.word.length == 1 && ' ' !in e.code) {
                    map.putIfAbsent(e.word[0], e.code)
                }
            }
            map
        }
    }

    /**
     * 解析 Rime 词典文本：`...` 行之前为标头；之后每行一词条。
     * 码只允许小写字母与空格（其余记 skipped）；无 Tab 分隔的行记 skipped；
     * 有 Tab 但码为空的行进 [DictData.wordOnly]（词组表行）。
     */
    fun parseDictText(text: String): DictData {
        val entries = mutableListOf<Entry>()
        val wordOnly = mutableListOf<String>()
        var skipped = 0
        var started = false
        for (raw in text.lineSequence()) {
            // 注意：行尾不做 trimEnd——词组表空码行形如 `词\t\t`，尾 Tab
            // 本身就是列分隔，trim 掉会把“有 Tab 码为空”误判成“无 Tab 坏行”。
            val line = raw
            if (!started) {
                if (line.trim() == "...") started = true
                continue
            }
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split('\t')
            val word = parts[0].trim()
            if (word.isEmpty()) {
                skipped++
                continue
            }
            if (parts.size < 2) {
                skipped++
                continue
            }
            val code = parts[1].trim()
            if (code.isEmpty()) {
                wordOnly.add(word)
                continue
            }
            if (!code.all { it in 'a'..'z' || it == ' ' } || code.split(' ').any { it.isEmpty() }) {
                skipped++
                continue
            }
            val weight = parts.getOrNull(2)?.trim()?.removeSuffix("%")?.toLongOrNull() ?: 0L
            entries.add(Entry(word, code, weight))
        }
        return DictData(entries, wordOnly, skipped)
    }

    /** 词组码派生：逐字取首个读音拼合；任一字无读音返回 null。 */
    fun derivePhraseCode(phrase: String, readings: Map<Char, String>): String? {
        if (phrase.isEmpty()) return null
        val parts = ArrayList<String>(phrase.length)
        for (ch in phrase) {
            parts.add(readings[ch] ?: return null)
        }
        return parts.joinToString(" ")
    }

    /** 由词组表与字表建派生码索引（码 → 词组，文件顺序）。 */
    fun buildPhraseIndex(phraseDict: DictData, charDict: DictData): Map<String, List<String>> {
        val index = linkedMapOf<String, MutableList<String>>()
        for (word in phraseDict.wordOnly) {
            val code = derivePhraseCode(word, charDict.singleCharReading) ?: continue
            index.getOrPut(code) { mutableListOf() }.add(word)
        }
        return index
    }

    /**
     * 无声调粤拼切分：去声调数字/空格/撇号后，按音节表最长匹配；
     * 任一位置无匹配返回 null。空输入返回空表。
     */
    fun segment(input: String, syllables: Set<String>): List<String>? {
        val norm = input.lowercase().filter { it !in '1'..'6' && it != ' ' && it != '\'' }
        if (norm.isEmpty()) return emptyList()
        if (syllables.isEmpty()) return null
        val maxLen = syllables.maxOf { it.length }
        val out = ArrayList<String>()
        var i = 0
        while (i < norm.length) {
            var matched: String? = null
            var len = minOf(maxLen, norm.length - i)
            while (len > 0) {
                val cand = norm.substring(i, i + len)
                if (cand in syllables) {
                    matched = cand
                    break
                }
                len--
            }
            if (matched == null) return null
            out.add(matched)
            i += matched.length
        }
        return out
    }

    /**
     * 候选：整句切分后的码精确匹配字表 + 派生码匹配词组表；
     * 字表在前（权重降序、同权重文件序）、词组在后；去重、截断到 limit。
     * 切分失败或无匹配返回空表。
     */
    fun candidates(
        input: String,
        charDict: DictData,
        phraseIndex: Map<String, List<String>>,
        limit: Int = 10,
    ): List<String> {
        if (limit <= 0) return emptyList()
        val seg = segment(input, charDict.syllables) ?: return emptyList()
        if (seg.isEmpty()) return emptyList()
        val code = seg.joinToString(" ")
        val out = ArrayList<String>()
        val seen = HashSet<String>()
        // 权重降序；sortedByDescending 稳定，同权重保持文件序。
        val charHits = (charDict.byCode[code] ?: emptyList()).sortedByDescending { it.weight }
        for (e in charHits) {
            if (seen.add(e.word)) out.add(e.word)
            if (out.size >= limit) return out
        }
        for (word in phraseIndex[code] ?: emptyList()) {
            if (seen.add(word)) out.add(word)
            if (out.size >= limit) return out
        }
        return out
    }
}
