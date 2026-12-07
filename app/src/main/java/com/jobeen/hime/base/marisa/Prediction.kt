package com.jobeen.hime.base.marisa

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ln

/**
 * 预测（marisa 前缀检索）：trie 经 [PredictionTrie] 注入（G4-P3-1），
 * 默认走真实 [MarisaTrie]；单测注入内存假 trie 断言 limit 接线。
 */
class Prediction(
    private val modelFile: File,
    private val trie: PredictionTrie = MarisaTrie(),
) {

    private val valueSeparator = 0xFF.toByte()

    private val Context
        get() = Dispatchers.IO

    suspend fun load() = withContext(Context) {
        require(modelFile.exists()) { "Model file not found: ${modelFile.absolutePath}" }
        trie.create()
        // 内存映射：37MB 模型不再整份读进 native 堆，只有被访问的页才进内存
        trie.mmap(modelFile.absolutePath)
    }

    fun isLoaded() = !trie.isEmpty() && !trie.empty

    suspend fun predictNextWords(text: String, topK: Int = TOP_K): List<Candidate> =
        withContext(Context) {
            val tokens = text.trim().split(" ").filter { it.isNotEmpty() }
            if (tokens.isEmpty() || !isLoaded()) return@withContext emptyList()

            val maxLen = minOf(MAX_ORDER, tokens.size)
            for (size in maxLen downTo 1) {
                val keyBase = tokens.takeLast(size).joinToString(" ")
                val searchPrefix = "$keyBase\t"

                val rawMatches = trie.predictiveSearchBytes(searchPrefix.toByteArray(), SEARCH_LIMIT)
                if (rawMatches.isNotEmpty()) {
                    return@withContext parseCandidates(rawMatches, topK)
                }
            }
            emptyList()
        }

    fun destroy() {
        trie.destroy()
    }

    private fun parseCandidates(rawMatches: List<ByteArray>, topK: Int): List<Candidate> {
        val seen = mutableSetOf<String>()
        val allCandidates = mutableListOf<Candidate>()
        for (raw in rawMatches) {
            val nullIdx = raw.indexOf(valueSeparator)
            var count = 0
            var keyBytes: ByteArray

            if (nullIdx >= 0) {
                keyBytes = raw.copyOfRange(0, nullIdx)
                val valuePart = raw.copyOfRange(nullIdx + 1, raw.size).toString(Charsets.UTF_8)
                count = valuePart.toIntOrNull() ?: 0
            } else {
                keyBytes = raw
            }

            val keyPart = keyBytes.toString(Charsets.UTF_8)
            val lastTabIdx = keyPart.lastIndexOf('\t')
            if (lastTabIdx < 0) continue
            val word = keyPart.substring(lastTabIdx + 1)

            if (word.isNotEmpty() && seen.add(word)) {
                if (count <= 0) count = 1
                val score = calcScore(word, count)
                allCandidates.add(Candidate(word, count, score))
            }
        }

        allCandidates.sortByDescending { it.score }
        return allCandidates.take(topK)
    }

    data class Candidate(val word: String, val count: Int, var score: Double)

    companion object {
        internal const val TOP_K = 100
        private const val MAX_ORDER = 5

        /**
         * 前缀检索显式上限（G4-P3-1）：native limit=0 即无界，全量物化后才
         * 取 topK。取 10× TOP_K 留足 margin——native 按 trie 字典序先截断
         * 再按分排序，截断属近似，上限须远大于最终取数才不伤 topK 质量。
         * 保守值：本 VM 无 predict.marisa，高频前缀的真实扇出与耗时未
         * 实测，待真机／CI 按实测扇出再定（见 PredictionTest 守卫）。
         */
        internal const val SEARCH_LIMIT = 1000

        private fun calcScore(word: String, count: Int): Double {
            val cleanWord = word.replace(" ", "")
            val length = cleanWord.length
            val baseScore = ln(1.0 + count)
            val alpha = 0.15
            var lengthFactor = 1.0 + alpha * (length - 1)
            if (length == 1) lengthFactor *= 0.85
            return baseScore * lengthFactor
        }
    }
}
