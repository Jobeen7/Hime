// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 诗词提示查询（纯函数，不依赖 Android，不入 Rime 热路径以外的 IO）。
 *
 * 输入是一批候选文本（打字时 Rime 给出的中文候选，如“静夜思”、
 * “床前明月光”）：整段与按行拆开的每一段都可作查询键（短于 2 字
 * 的丢掉），命中后返回去重后的整首正文，最长的排第一（整首比摘录
 * 更完整，优先给出），同长度保持包顺序。
 *
 * 字数门槛：标题／全文键看标题字数（[minTitleLen]），分句键看分句
 * 字数（[minSegLen]），与词包编译期的下限（标题 2、分句 4）同口径；
 * 调大能少些零碎命中，调小更灵敏。查库本身由调用方以
 * `lookup` 传入（生产走 [PoetryStore.query]，单测走假函数）。
 */
object PoetryLookup {

    /** 一次最多收集多少条命中（够“最长优先”排序用即可）。 */
    const val MAX_COLLECT = 60

    /** 查询键：整段 + 按行拆开的每一段，都短于 2 字的丢掉。 */
    private const val MAX_KEYS = 32
    private const val MAX_KEY_CHARS = 512
    private const val MAX_TEXTS = 32
    private const val MAX_HIT_CHARS = 100_000

    fun queryKeys(raw: String): List<String> {
        val out = LinkedHashSet<String>()
        val whole = raw.trim().take(MAX_KEY_CHARS)
        if (whole.length >= 2) out.add(whole)
        if (whole.contains('\n')) {
            for (line in whole.split('\n')) {
                if (out.size >= MAX_KEYS) break
                val l = line.trim()
                if (l.length >= 2) out.add(l)
            }
        }
        return out.toList()
    }

    /**
     * 查一批候选文本，返回去重后的整首命中（[PoetryStore.Hit]，含包名
     * 供候选 comment 展示）。同一条正文只留一次（保持包的先后顺序），
     * 再按正文长度降序排、取前 [maxResults] 条；无命中返回空表。
     */
    fun query(
        texts: List<String>,
        lookup: (String) -> List<PoetryStore.Hit>,
        maxResults: Int = 3,
        minTitleLen: Int = 2,
        minSegLen: Int = 4,
    ): List<PoetryStore.Hit> {
        if (texts.isEmpty() || maxResults <= 0) return emptyList()
        val keys = LinkedHashSet<String>()
        // 逐键收并在上限处停：一批文本整段+分句多键时整批加入会越过
        // MAX_KEYS（如 11 段×3 键=33），上限须对 lookup 次数本身成立。
        for (text in texts.take(MAX_TEXTS)) {
            for (key in queryKeys(text)) {
                if (keys.size >= MAX_KEYS) break
                keys += key
            }
            if (keys.size >= MAX_KEYS) break
        }
        if (keys.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val out = ArrayList<PoetryStore.Hit>()
        for (key in keys) {
            val hits = runCatching { lookup(key) }.getOrDefault(emptyList())
            for (hit in hits.take(MAX_COLLECT)) {
                if (hit.text.length > MAX_HIT_CHARS) continue
                // 两个字数门槛都在这里过滤：标题／全文键看标题字数，
                // 分句键看分句字数；命中键就是 keys 里的那一个。
                val need = if (hit.type == PoetryPack.TYPE_LINE) minSegLen else minTitleLen
                if (key.length < need) continue
                if (hit.text.isEmpty() || !seen.add(hit.text)) continue
                out.add(hit)
                if (out.size >= MAX_COLLECT) break
            }
            if (out.size >= MAX_COLLECT) break
        }
        // 正文最长的排第一（同长度保持原顺序）：整首比摘录更完整，优先给出。
        return out.sortedByDescending { it.text.length }.take(maxResults)
    }
}
