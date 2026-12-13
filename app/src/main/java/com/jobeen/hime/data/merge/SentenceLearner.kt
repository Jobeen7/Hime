// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * F08 常用句学习（纯逻辑，可 JVM 单测；不依赖 Android）。
 *
 * 模式：调试基准运行器只是跑分工具，不是学习存储本体；
 * 学习存储按施工卡口径自研：“7 天 3 次”（见 docs/f08-candidate-gesture-spec.md §3）。
 * 门槛纯判定另见 `FloatingCandidatePolicy.shouldSuggestSentence`，
 * 本类是带时间戳的状态机：记录整句上屏，滚动窗口内满 3 次才建议。
 *
 * 默认关闭：[record] 在未开启或密码框时一律不记。只记已上屏的整句
 * 与时间戳，绝不记输入过程、候选、剪贴板、词典与凭证。
 */
class SentenceLearner {

    private val entries = LinkedHashMap<String, MutableList<Long>>()

    /** 滚动窗口内记满 [MIN_COUNT] 次的整句，按次数降序、最近一次降序。 */
    fun suggestions(nowMs: Long): List<String> {
        pruneAll(nowMs)
        return entries.entries
            .filter { (_, stamps) -> stamps.size >= MIN_COUNT }
            .sortedWith(
                compareByDescending<Map.Entry<String, List<Long>>> { it.value.size }
                    .thenByDescending { it.value.maxOrNull() },
            )
            .map { it.key }
    }

    /**
     * 记录一次整句上屏。返回 true = 已记入（调用方须持久化），
     * false = 未记（未开启／密码框／空句）。
     */
    fun record(sentence: String, nowMs: Long, isPasswordField: Boolean, enabled: Boolean): Boolean {
        if (!enabled || isPasswordField || sentence.isBlank() ||
            sentence.length > SentenceLearnStore.MAX_SENTENCE_CHARS) return false
        prune(sentence, nowMs)
        val stamps = entries.getOrPut(sentence) { ArrayList() }
        stamps.add(nowMs)
        if (stamps.size > MAX_TIMESTAMPS_PER_SENTENCE) {
            stamps.subList(0, stamps.size - MAX_TIMESTAMPS_PER_SENTENCE).clear()
        }
        if (entries.size > MAX_SENTENCES) evictOne()
        return true
    }

    /** 窗口内次数（0 = 未学过或已过期）。 */
    fun countInWindow(sentence: String, nowMs: Long): Int {
        prune(sentence, nowMs)
        return entries[sentence]?.size ?: 0
    }

    fun snapshot(): Map<String, List<Long>> =
        entries.mapValues { it.value.toList() }

    fun restore(map: Map<String, List<Long>>) {
        entries.clear()
        for ((k, v) in map) {
            if (k.isEmpty() || k.length > SentenceLearnStore.MAX_SENTENCE_CHARS || v.isEmpty()) continue
            entries[k] = v.take(MAX_TIMESTAMPS_PER_SENTENCE).toMutableList()
            if (entries.size >= MAX_SENTENCES) break
        }
    }

    /** 剪掉某句窗口外的旧戳；空了整句删掉。 */
    private fun prune(sentence: String, nowMs: Long) {
        val stamps = entries[sentence] ?: return
        stamps.removeAll { nowMs - it >= WINDOW_MS || it > nowMs }
        if (stamps.isEmpty()) entries.remove(sentence)
    }

    private fun pruneAll(nowMs: Long) {
        val it = entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            e.value.removeAll { nowMs - it >= WINDOW_MS || it > nowMs }
            if (e.value.isEmpty()) it.remove()
        }
    }

    /** 超量时逐出一条：次数最少、最近一次最旧者。 */
    private fun evictOne() {
        val victim = entries.entries.minWithOrNull(
            compareBy<Map.Entry<String, List<Long>>> { it.value.size }
                .thenBy { it.value.maxOrNull() ?: 0L },
        ) ?: return
        entries.remove(victim.key)
    }

    companion object {
        /** 滚动学习窗口：7 天。 */
        const val WINDOW_DAYS = 7
        const val WINDOW_MS: Long = 7L * 24 * 60 * 60 * 1000

        /** 同一整句窗口内记满 3 次才建议。 */
        const val MIN_COUNT = 3

        const val MAX_SENTENCES = SentenceLearnStore.MAX_SENTENCES
        const val MAX_TIMESTAMPS_PER_SENTENCE = SentenceLearnStore.MAX_TIMESTAMPS_PER_SENTENCE
    }
}
