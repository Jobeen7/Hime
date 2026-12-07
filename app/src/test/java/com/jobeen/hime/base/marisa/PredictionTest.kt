package com.jobeen.hime.base.marisa

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4-P3-1：marisa 前缀检索须带显式上限，不走 limit=0 无界物化。
 * JVM 单测跑不到 native（无 predict.marisa、无 Android .so），此处锁
 * 定 Kotlin 侧可验证的不变量：上限为显式正数、且 ≥10× TOP_K（截断
 * 只发生在远超最终取数之后，不伤 topK 质量）。native“返回条数 ≤
 * limit”的截断语义按 marisa_jni.cc 代码核实（limit > 0 即 break），
 * 真实扇出与耗时待真机／CI 实测。
 *
 * G4-P3-1（第七遍）：接线本身进回归——[Prediction] 经 [PredictionTrie]
 * 注入内存假 trie，断言调用方传的 limit == SEARCH_LIMIT（把接线改
 * 回无参／0 即红），并断言假 trie 返回的候选真实走 parseCandidates
 * 计分排序。假 trie 按 native 语义截断（take(limit)）。
 */
class PredictionTest {

    @Test
    fun searchLimit_isExplicitPositiveBound() {
        assertTrue(Prediction.SEARCH_LIMIT > 0)
    }

    @Test
    fun searchLimit_keepsMarginOverTopK() {
        assertTrue(Prediction.SEARCH_LIMIT >= 10 * Prediction.TOP_K)
    }

    /** 内存假 trie：记录收到的 limit，按 native 语义截断返回。 */
    private class FakeTrie(private val entries: List<ByteArray>) : PredictionTrie {
        var receivedLimit = -1
        var receivedQuery: String? = null
        var loaded = true
        override fun create() {}
        override fun mmap(filename: String) {}
        override fun destroy() {}
        override fun isEmpty() = !loaded
        override val empty get() = !loaded
        override fun predictiveSearchBytes(query: ByteArray, limit: Int): List<ByteArray> {
            receivedQuery = query.toString(Charsets.UTF_8)
            receivedLimit = limit
            return entries.take(limit)
        }
    }

    /** 原始匹配条目：key + 0xFF + 频次（与 parseCandidates 的解析口径一致）。 */
    private fun matchEntry(word: String, count: Int): ByteArray =
        "a\t$word".toByteArray(Charsets.UTF_8) +
            byteArrayOf(0xFF.toByte()) +
            count.toString().toByteArray(Charsets.UTF_8)

    @Test
    fun predictNextWords_passesSearchLimitToTrie() = runBlocking {
        val fake = FakeTrie(listOf(matchEntry("apple", 5), matchEntry("apricot", 3)))
        val prediction = Prediction(File("no-such-model.marisa"), fake)
        val result = prediction.predictNextWords("a")
        assertEquals(Prediction.SEARCH_LIMIT, fake.receivedLimit)
        assertEquals("a\t", fake.receivedQuery)
        assertEquals(listOf("apple", "apricot"), result.map { it.word })
    }

    @Test
    fun predictNextWords_ranksCandidatesByScore() = runBlocking {
        val fake = FakeTrie(listOf(matchEntry("apple", 5), matchEntry("apricot", 30)))
        val prediction = Prediction(File("no-such-model.marisa"), fake)
        val result = prediction.predictNextWords("a")
        // 频次 30 的 apricot 计分高于频次 5 的 apple（ln 计分＋长度因子）。
        assertEquals(listOf("apricot", "apple"), result.map { it.word })
        assertEquals(30, result[0].count)
    }

    @Test
    fun predictNextWords_returnsEmptyWhenTrieNotLoaded() = runBlocking {
        val fake = FakeTrie(listOf(matchEntry("apple", 5))).also { it.loaded = false }
        val prediction = Prediction(File("no-such-model.marisa"), fake)
        assertTrue(prediction.predictNextWords("a").isEmpty())
        // 未加载即短路，trie 一次也不查。
        assertEquals(-1, fake.receivedLimit)
    }
}
