package com.jobeen.hime

import com.jobeen.hime.base.ngram.UserCollocationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UserCollocationStoreBehaviorTest {

    @Test
    fun segmentFilter() {
        assertTrue(UserCollocationStore.isLearnableSegment("我们"))
        assertTrue(UserCollocationStore.isLearnableSegment("去吃饭"))
        assertFalse(UserCollocationStore.isLearnableSegment(""))
        assertFalse(UserCollocationStore.isLearnableSegment("。"))
        assertFalse(UserCollocationStore.isLearnableSegment("123"))
        assertFalse(UserCollocationStore.isLearnableSegment("hello"))
        assertFalse(UserCollocationStore.isLearnableSegment("我们 一起"))
        assertFalse(UserCollocationStore.isLearnableSegment("这是一个非常非常长的段落文本"))
    }

    @Test
    fun learnAndContinuationsOrderedByCount() {
        // 临时目录：延时写盘可能在 30 秒后落盘，不得写进工作区
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"))
        repeat(3) { store.learn("我想", "吃饭") }
        repeat(1) { store.learn("我想", "睡觉") }
        repeat(2) { store.learn("我想", "喝水") }
        val result = store.continuations("我想")
        assertEquals(listOf("吃饭", "喝水", "睡觉"), result.map { it.first })
        assertEquals(listOf(3, 2, 1), result.map { it.second })
        assertTrue(store.continuations("没学过").isEmpty())
    }

    @Test
    fun learnRejectsInvalidSegments() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store2.tsv"))
        store.learn("我想", "。")
        store.learn("123", "吃饭")
        assertTrue(store.continuations("我想").isEmpty())
        assertTrue(store.continuations("123").isEmpty())
    }

    @Test
    fun serializeParseRoundtrip() {
        val table = HashMap<String, HashMap<String, UserCollocationStore.Entry>>()
        table["我想"] = hashMapOf(
            "吃饭" to UserCollocationStore.Entry(5, 100L),
            "喝水" to UserCollocationStore.Entry(2, 99L)
        )
        table["然后"] = hashMapOf("回家" to UserCollocationStore.Entry(1, 98L))
        val text = UserCollocationStore.serialize(table)
        val back = HashMap<String, HashMap<String, UserCollocationStore.Entry>>()
        UserCollocationStore.parseInto(text, back)
        assertEquals(5, back["我想"]?.get("吃饭")?.count)
        assertEquals(100L, back["我想"]?.get("吃饭")?.lastDay)
        assertEquals(2, back["我想"]?.get("喝水")?.count)
        assertEquals(1, back["然后"]?.get("回家")?.count)
    }

    @Test
    fun loadFailureDisablesWrites() {
        // 路径被目录占据：读整体失败，本进程内不得落盘覆写历史
        val dir = File.createTempFile("collocation-blocked", "")
        assertTrue(dir.delete() && dir.mkdir())
        val file = File(dir, "store.tsv")
        assertTrue(file.mkdir()) // 目标路径本身是个目录
        val store = UserCollocationStore(file)
        store.learn("我想", "吃饭")
        store.flush()
        Thread.sleep(400) // 若有落盘尝试，给执行器时间跑完
        assertTrue("读失败时不得覆写原路径", file.isDirectory)
        assertFalse(
            "读失败时不得产生 tmp 文件",
            File(file.parentFile, file.name + ".tmp").exists()
        )
    }

    @Test
    fun parseSkipsMalformedLines() {
        val back = HashMap<String, HashMap<String, UserCollocationStore.Entry>>()
        UserCollocationStore.parseInto(
            "坏行\n我想\t吃饭\t不是数字\t100\n我想\t喝水\t3\t100\n\t\t5\t100\n我想\t睡觉\t0\t100\n",
            back
        )
        assertEquals(1, back["我想"]?.size)
        assertEquals(3, back["我想"]?.get("喝水")?.count)
    }

    /** 等条件成立（轮询）；超时返回 false，供异步落盘断言用。 */
    private fun waitFor(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    @Test
    fun burstWritesAreThrottled() {
        // 突发 400 次学习：旧逻辑每 40 次写盘一次（10 次全表写）；
        // 新逻辑量 cap 撞上节流间隔，只立即写 1 次，其余并进一个延时任务
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val file = File(dir, "store.tsv")
        val store = UserCollocationStore(file, flushDelayMs = 10_000L)
        repeat(400) { store.learn("我想", "吃饭") }
        assertTrue("量 cap 应触发一次立即写盘", waitFor(5_000) { store.flushCount == 1 })
        Thread.sleep(300)
        assertEquals("节流间隔内不得再写盘", 1, store.flushCount)
        assertTrue("写盘内容应含学到的搭配", file.readText(Charsets.UTF_8).contains("吃饭"))
    }

    @Test
    fun delayedFlushPersistsSparseLearns() {
        // 稀疏打字（不足 40 条）：旧逻辑永远不写盘，进程一死就丢；
        // 新逻辑一个间隔后延时写盘，重载后学习仍在
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val file = File(dir, "store.tsv")
        val store = UserCollocationStore(file, flushDelayMs = 100L)
        repeat(5) { store.learn("我想", "吃饭") }
        assertTrue("延时写盘应在间隔后落盘", waitFor(5_000) { store.flushCount == 1 })
        val reloaded = UserCollocationStore(file, flushDelayMs = 100L)
        assertEquals(listOf("吃饭" to 5), reloaded.continuations("我想"))
    }

    @Test
    fun flushIsNoopWhenClean() {
        // 无脏数据时 flush() 不写盘：键盘收起／销毁高频调用零开销
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"), flushDelayMs = 10_000L)
        repeat(3) { store.learn("我想", "吃饭") }
        store.flush()
        assertTrue(waitFor(5_000) { store.flushCount == 1 })
        store.flush()
        store.flush()
        Thread.sleep(300)
        assertEquals("干净时重复 flush 不得多写", 1, store.flushCount)
    }

    // ── C02 智能预测模型管理 ──

    @Test
    fun statsCountsPairsAndObservations() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"))
        repeat(3) { store.learn("我想", "吃饭") }
        repeat(2) { store.learn("我想", "喝水") }
        store.learn("然后", "回家")
        val stats = store.stats()
        assertEquals(3, stats.pairs)
        assertEquals(6L, stats.observations)
    }

    @Test
    fun flushSyncWritesDirtyDataImmediately() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val file = File(dir, "store.tsv")
        val store = UserCollocationStore(file)
        repeat(3) { store.learn("我想", "吃饭") }
        assertTrue(store.flushSync())
        assertEquals(1, store.flushCount)
        assertTrue(file.readText(Charsets.UTF_8).contains("吃饭"))
        // 无脏数据时再次同步落盘直接返回 true，不多写
        assertTrue(store.flushSync())
        assertEquals(1, store.flushCount)
    }

    @Test
    fun clearRemovesMemoryAndFile() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val file = File(dir, "store.tsv")
        val store = UserCollocationStore(file)
        repeat(3) { store.learn("我想", "吃饭") }
        assertTrue(store.flushSync())
        assertTrue(file.isFile)
        assertTrue(store.clear())
        assertFalse(file.exists())
        assertEquals(UserCollocationStore.Stats(0, 0L), store.stats())
        assertTrue(store.continuations("我想").isEmpty())
        // 清除后从空表重新学
        store.learn("我想", "睡觉")
        assertEquals(listOf("睡觉" to 1), store.continuations("我想"))
    }

    @Test
    fun clearRefusesWhenPathIsNotRegularFile() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val sub = File(dir, "sub").apply { mkdir() }
        val store = UserCollocationStore(sub)
        store.learn("我想", "吃饭")
        assertFalse("路径不是普通文件时不得清内存表", store.clear())
        assertEquals(listOf("吃饭" to 1), store.continuations("我想"))
    }

    @Test
    fun reloadReadsFileAgainAndDropsUnflushedLearns() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val file = File(dir, "store.tsv")
        val store = UserCollocationStore(file)
        store.learn("我想", "吃饭")
        assertTrue(store.flushSync())
        store.learn("我想", "喝水") // 未落盘
        store.reload()
        assertEquals(listOf("吃饭" to 1), store.continuations("我想"))
    }

    @Test
    fun importEntriesMergeAccumulates() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"))
        store.learn("我想", "吃饭")
        val imported = store.importEntries(
            listOf(Triple("我想", "吃饭", 5), Triple("我想", "喝水", 2)),
            merge = true,
        )
        assertEquals(1, imported) // 只有“喝水”是新组
        assertEquals(listOf("吃饭" to 6, "喝水" to 2), store.continuations("我想"))
    }

    @Test
    fun importEntriesReplaceClearsOldTable() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"))
        store.learn("我想", "吃饭")
        val imported = store.importEntries(
            listOf(Triple("然后", "回家", 3), Triple("123", "吃饭", 1)),
            merge = false,
        )
        assertEquals(1, imported) // “123”不可学，跳过
        assertTrue(store.continuations("我想").isEmpty())
        assertEquals(listOf("回家" to 3), store.continuations("然后"))
    }

    @Test
    fun importEntriesClampsCounts() {
        val dir = java.nio.file.Files.createTempDirectory("collocation-test").toFile()
        val store = UserCollocationStore(File(dir, "store.tsv"))
        store.importEntries(listOf(Triple("我想", "吃饭", 999_999)), merge = true)
        assertEquals(listOf("吃饭" to 10_000), store.continuations("我想"))
    }

    @Test
    fun entriesFromTsvRoundtripSkipsBadLines() {
        val table = HashMap<String, HashMap<String, UserCollocationStore.Entry>>()
        table["我想"] = hashMapOf("吃饭" to UserCollocationStore.Entry(5, 100L))
        val text = UserCollocationStore.serialize(table) + "坏行\n我想\t喝水\t非数字\t99\n"
        val entries = UserCollocationStore.entriesFromTsv(text)
        assertEquals(listOf(Triple("我想", "吃饭", 5)), entries)
    }

    @Test
    fun pairsFromTextLearnsAdjacentPairs() {
        val pairs = UserCollocationStore.pairsFromText("今天天气很好。我们去吃饭，然后回家。")
        assertEquals(
            listOf("今天天气很好" to "我们去吃饭", "我们去吃饭" to "然后回家"),
            pairs,
        )
    }

    @Test
    fun pairsFromTextDropsUnlearnableAndShort() {
        assertTrue(UserCollocationStore.pairsFromText("").isEmpty())
        assertTrue(UserCollocationStore.pairsFromText("今天天气很好").isEmpty())
        assertTrue(UserCollocationStore.pairsFromText("hello world").isEmpty())
        // 无标点大段按词段口径丢弃，不拆字成对
        assertTrue(UserCollocationStore.pairsFromText("这是一个非常非常长的段落文本").isEmpty())
        // 重复相邻对去重
        assertEquals(
            listOf("我们去吃饭" to "我们去吃饭"),
            UserCollocationStore.pairsFromText("我们去吃饭，我们去吃饭。"),
        )
    }
}
