// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import com.jobeen.hime.base.ngram.UserCollocationStore
import com.jobeen.hime.data.UserFiles
import com.jobeen.hime.testsupport.runWithTempDirSuspend
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DUP-2 合并清除回归：自学习页保留的唯一“清除学习数据”入口一次清两库
 * （搭配 + 自学习六文件）。
 * 先写失败测试（RED）再写实现；测试未在本地跑过，待 CI 验证。
 * 本模块单测无 Robolectric，只测纯函数 [clearAllLearningData]；
 * Compose 页本身与引擎分支（[clearUserCollocations] 的引擎侧）不在
 * JVM 单测覆盖内，只到代码级核实。
 */
class SmartLearningClearTest {

    private fun seedCollocations(root: File, vararg pairs: Triple<String, String, Int>): File {
        val file = File(root, UserFiles.USER_COLLOCATIONS_FILE_NAME)
        val store = UserCollocationStore(file)
        store.importEntries(pairs.toList(), merge = false)
        assertTrue(store.flushSync())
        assertTrue(file.isFile)
        assertTrue(store.stats().pairs > 0)
        return file
    }

    private fun seedLearningFiles(root: File): List<File> {
        val dir = File(root, "learning").also { it.mkdirs() }
        return listOf(
            "learning_log.jsonl",
            "learning_log.jsonl.1",
            "learning_freq.tsv",
            "learning_bigram.tsv",
            "learning_corpus.txt",
            "learning_imported.tsv",
        ).map { name -> File(dir, name).also { it.writeText("seed\n", Charsets.UTF_8) } }
    }

    @Test
    fun mergedClear_deletesCollocationsAndAggregatorFiles() = runBlocking {
        runWithTempDirSuspend { root ->
            val collocationFile = seedCollocations(
                root,
                Triple("你", "好", 3),
                Triple("好", "的", 2),
            )
            val learningFiles = seedLearningFiles(root)
            val cleared = clearAllLearningData(root) {
                UserCollocationStore(collocationFile).clear()
            }
            assertTrue(cleared)
            assertFalse(collocationFile.exists())
            assertEquals(0, UserCollocationStore(collocationFile).stats().pairs)
            assertTrue(learningFiles.none { it.exists() })
        }
    }

    @Test
    fun mergedClear_collocationClearFails_stillClearsAggregatorFiles() = runBlocking {
        runWithTempDirSuspend { root ->
            val learningFiles = seedLearningFiles(root)
            var calls = 0
            val cleared = clearAllLearningData(root) {
                calls++
                false
            }
            assertFalse(cleared)
            assertEquals(1, calls)
            assertTrue(learningFiles.none { it.exists() })
        }
    }

    @Test
    fun mergedClear_emptyStores_doesNotThrow() = runBlocking {
        runWithTempDirSuspend { root ->
            var calls = 0
            val cleared = clearAllLearningData(root) {
                calls++
                true
            }
            assertTrue(cleared)
            assertEquals(1, calls)
        }
    }
}
