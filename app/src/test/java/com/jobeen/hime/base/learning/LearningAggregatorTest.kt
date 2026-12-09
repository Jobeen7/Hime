// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.learning

import com.jobeen.hime.testsupport.runWithTempDirSuspend
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §3.2-1 词库自学习：聚合器（LearningAggregator）测试。
 * 先写失败测试（RED）再写实现；测试未在本地跑过，待 CI 验证。
 * 日志行格式与 CommitLearningLog 的写盘格式一致：
 * {"t":<ms>,"w":"<词>","c":"<编码>","s":"<方案>"}
 */
class LearningAggregatorTest {

    private fun writeLog(dir: File, vararg rows: Triple<String, String, Long>) {
        // rows: (word, code, t)；方案固定 luna_pinyin；写聚合器读的 learning/ 子目录
        val file = File(File(dir, "learning"), "learning_log.jsonl")
        file.parentFile?.mkdirs()
        file.writeText(
            rows.joinToString("\n") { (w, c, t) ->
                "{\"t\":$t,\"w\":\"$w\",\"c\":\"$c\",\"s\":\"luna_pinyin\"}"
            } + "\n",
            Charsets.UTF_8,
        )
    }

    private fun agg(dir: File, threshold: Int = 5, corpus: Boolean = false) =
        LearningAggregator(File(dir, "learning"), threshold = threshold, corpusEnabled = corpus)

    @Test
    fun runOnce_emptyLog_returnsZeroEntries() = runBlocking {
        runWithTempDirSuspend { root ->
            val result = agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 0 }
            assertEquals(0, result.entriesRead)
            assertTrue(result.newlyImported.isEmpty())
            assertNull(result.skippedReason)
        }
    }

    @Test
    fun runOnce_fiveOccurrences_importsTsvWithWordCodeCount() = runBlocking {
        runWithTempDirSuspend { root ->
            val dir = File(root, "learning").also { it.mkdirs() }
            writeLog(root, *Array(5) { Triple("你好", "nihao", 1_000L + it) })
            var capturedName = ""
            var capturedTsv = ""
            val result = agg(root).runOnce(listOf("luna_pinyin.userdb")) { name, tsv ->
                capturedName = name
                capturedTsv = tsv.readText(Charsets.UTF_8)
                1
            }
            assertEquals(5, result.entriesRead)
            assertEquals(mapOf("你好" to 5), result.newlyImported)
            assertEquals("luna_pinyin.userdb", capturedName)
            assertTrue(capturedTsv.contains("你好\tnihao\t5"))
            // 聚合成功才清日志
            assertFalse(File(dir, "learning_log.jsonl").exists())
        }
    }

    @Test
    fun runOnce_belowThreshold_onlyFreqNoImport() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(root, *Array(3) { Triple("你好", "nihao", 1_000L + it) })
            var called = false
            val result = agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ ->
                called = true
                1
            }
            assertFalse(called)
            assertTrue(result.newlyImported.isEmpty())
            assertTrue(agg(root).learnedWords().isEmpty())
            // 未达阈值词仍进频表（下轮累计）
            val freq = File(root, "learning/learning_freq.tsv")
            assertTrue(freq.isFile)
            assertTrue(freq.readText(Charsets.UTF_8).contains("你好\tnihao\t3"))
        }
    }

    @Test
    fun runOnce_sameWordMultipleCodes_modeCodeWins() = runBlocking {
        runWithTempDirSuspend { root ->
            val rows = Array(4) { Triple("你好", "nihao", 1_000L + it) } +
                Triple("你好", "nihaoo", 2_000L)
            writeLog(root, *rows)
            var capturedTsv = ""
            agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, tsv ->
                capturedTsv = tsv.readText(Charsets.UTF_8)
                1
            }
            assertTrue(capturedTsv.contains("你好\tnihao\t5"))
            assertFalse(capturedTsv.contains("nihaoo"))
        }
    }

    @Test
    fun runOnce_secondRun_noDoubleCount_R3() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(root, *Array(5) { Triple("你好", "nihao", 1_000L + it) })
            var calls = 0
            val a = agg(root)
            val first = a.runOnce(listOf("luna_pinyin.userdb")) { _, _ -> calls++; 1 }
            assertEquals(mapOf("你好" to 5), first.newlyImported)
            // 同一词再出现 5 次：已导入过，本轮不再重复导入/计数（R3 回归）
            writeLog(root, *Array(5) { Triple("你好", "nihao", 10_000L + it) })
            val second = a.runOnce(listOf("luna_pinyin.userdb")) { _, _ -> calls++; 1 }
            assertTrue(second.newlyImported.isEmpty())
            assertEquals(1, calls)
        }
    }

    @Test
    fun runOnce_badLineSkipped() = runBlocking {
        runWithTempDirSuspend { root ->
            val dir = File(root, "learning").also { it.mkdirs() }
            val good = (0 until 5).joinToString("\n") {
                "{\"t\":${1_000L + it},\"w\":\"你好\",\"c\":\"nihao\",\"s\":\"luna_pinyin\"}"
            }
            File(dir, "learning_log.jsonl").writeText("not json at all\n$good\n{\"t\":}\n", Charsets.UTF_8)
            val result = agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 1 }
            assertEquals(5, result.entriesRead)
            assertEquals(mapOf("你好" to 5), result.newlyImported)
        }
    }

    @Test
    fun runOnce_sessionSplit_gapOver5s() = runBlocking {
        runWithTempDirSuspend { root ->
            // 两词间隔 6s：不在同一会话 → 不产生 bigram 对、语料分两行
            writeLog(
                root,
                Triple("你好", "nihao", 1_000L),
                Triple("世界", "shijie", 7_000L),
            )
            agg(root, corpus = true).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 0 }
            assertTrue(agg(root).predictNext("你好").isEmpty())
            val corpus = File(root, "learning/learning_corpus.txt").readLines(Charsets.UTF_8)
            assertEquals(2, corpus.size)
        }
    }

    @Test
    fun runOnce_sameSession_producesBigramAndCorpusLine() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(
                root,
                Triple("你好", "nihao", 1_000L),
                Triple("世界", "shijie", 2_000L),
            )
            agg(root, corpus = true).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 0 }
            assertEquals(listOf("世界"), agg(root).predictNext("你好"))
            val corpus = File(root, "learning/learning_corpus.txt").readLines(Charsets.UTF_8)
            assertEquals(listOf("你好 世界"), corpus)
        }
    }

    @Test
    fun runOnce_corruptFreqTable_skipsRoundWithoutOverwrite() = runBlocking {
        runWithTempDirSuspend { root ->
            val dir = File(root, "learning").also { it.mkdirs() }
            writeLog(root, *Array(5) { Triple("你好", "nihao", 1_000L + it) })
            val freq = File(dir, "learning_freq.tsv")
            freq.writeText("garbage line without tabs\n", Charsets.UTF_8)
            val before = freq.readBytes()
            var called = false
            val result = agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ ->
                called = true
                1
            }
            assertFalse(called)
            assertNotNull(result.skippedReason)
            // 损坏即跳过、不覆写；日志保留，下轮可重试（R4 口径）
            assertTrue(freq.readBytes().contentEquals(before))
            assertTrue(File(dir, "learning_log.jsonl").isFile)
        }
    }

    @Test
    fun learnedWords_descendingOnlyThreshold() = runBlocking {
        runWithTempDirSuspend { root ->
            val rows = Array(6) { Triple("世界", "shijie", 1_000L + it) } +
                Array(5) { Triple("你好", "nihao", 2_000L + it) } +
                Array(3) { Triple("明天", "mingtian", 3_000L + it) }
            writeLog(root, *rows)
            agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 1 }
            val words = agg(root).learnedWords()
            assertEquals(listOf("世界" to 6, "你好" to 5), words.map { it.word to it.count })
        }
    }

    @Test
    fun removeLearnedWord_removesFromFreqAndImportsNegative() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(root, *Array(5) { Triple("你好", "nihao", 1_000L + it) })
            val a = agg(root)
            a.runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 1 }
            var capturedTsv = ""
            val result = a.removeLearnedWord("你好", listOf("luna_pinyin.userdb")) { _, tsv ->
                capturedTsv = tsv.readText(Charsets.UTF_8)
                1
            }
            assertTrue(result.removed)
            assertTrue(result.dictRemoved)
            assertTrue(capturedTsv.contains("你好\tnihao\t-1"))
            assertTrue(a.learnedWords().none { it.word == "你好" })
        }
    }

    @Test
    fun removeLearnedWord_noDict_onlyFreqRemovedAndVisible() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(root, *Array(5) { Triple("你好", "nihao", 1_000L + it) })
            val a = agg(root)
            a.runOnce(emptyList()) { _, _ -> 1 }
            var called = false
            val result = a.removeLearnedWord("你好", emptyList()) { _, _ ->
                called = true
                1
            }
            assertTrue(result.removed)
            assertFalse(called)
            assertFalse(result.dictRemoved)
            assertTrue(result.detail.isNotEmpty())
            assertTrue(a.learnedWords().none { it.word == "你好" })
        }
    }

    @Test
    fun predictNext_topOrderAndSelfLoopExcluded() = runBlocking {
        runWithTempDirSuspend { root ->
            val rows = mutableListOf<Triple<String, String, Long>>()
            var t = 1_000L
            repeat(3) {
                rows += Triple("你好", "nihao", t); t += 1_000L
                rows += Triple("世界", "shijie", t); t += 1_000L
            }
            rows += Triple("你好", "nihao", t); t += 1_000L
            rows += Triple("明天", "mingtian", t); t += 1_000L
            rows += Triple("你好", "nihao", t); t += 1_000L
            rows += Triple("你好", "nihao", t + 1_000L) // 自环：连续同一词不产生词→词对
            writeLog(root, *rows.toTypedArray())
            agg(root).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 0 }
            assertEquals(listOf("世界", "明天"), agg(root).predictNext("你好"))
            assertTrue(agg(root).predictNext("你好").none { it == "你好" })
        }
    }

    @Test
    fun resolveDictName_tiers() {
        assertEquals("luna_pinyin.userdb", LearningAggregator.resolveDictName("luna_pinyin", listOf("luna_pinyin.userdb")))
        assertEquals("luna_pinyin", LearningAggregator.resolveDictName("luna_pinyin", listOf("luna_pinyin")))
        assertEquals("luna_pinyin.ext", LearningAggregator.resolveDictName("luna_pinyin", listOf("luna_pinyin.ext")))
        assertEquals("", LearningAggregator.resolveDictName("luna_pinyin", listOf("other.userdb")))
        assertEquals("", LearningAggregator.resolveDictName("luna_pinyin", emptyList()))
    }

    @Test
    fun runOnce_thresholdThree_importsAtThree() = runBlocking {
        runWithTempDirSuspend { root ->
            writeLog(root, *Array(3) { Triple("你好", "nihao", 1_000L + it) })
            val result = agg(root, threshold = 3).runOnce(listOf("luna_pinyin.userdb")) { _, _ -> 1 }
            assertEquals(mapOf("你好" to 3), result.newlyImported)
        }
    }
}
