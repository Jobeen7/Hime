// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.ngram

import com.jobeen.hime.testsupport.runWithTempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 共用学习词库单测（§3.2-18）：打字与导入共用同一词判定、
 * 同一份词表；跨版本保留靠稳定文件名 + 版本头 + 整段校验。
 *
 * RED 先行：本文件先于实现写出，引用尚不存在的
 * SharedLearnedLexicon；实现落地前编译即失败。
 * 测试本地未跑（本机内存不足），待 CI staging 验证。
 */
class SharedLearnedLexiconTest {

    private fun newLexicon(dir: File) =
        SharedLearnedLexicon(dir, flushDelayMs = 200L)

    @Test
    fun learn_thenContains_returnsLearnedWord() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            assertFalse(lexicon.contains("你好"))
            assertTrue(lexicon.learn("你好"))
            assertTrue(lexicon.contains("你好"))
            assertEquals(1, lexicon.stats().words)
        }
    }

    @Test
    fun learn_unlearnableSegment_ignored() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            // 纯标点 / 无汉字 / 超长：与打字、导入同一词判定，共用
            // UserCollocationStore.isLearnableSegment，一律不学。
            assertFalse(lexicon.learn("!!!"))
            assertFalse(lexicon.learn("abc"))
            assertFalse(lexicon.learn("这是一个超过八个字的词组啊"))
            assertEquals(0, lexicon.stats().words)
        }
    }

    @Test
    fun learn_twice_incrementsCount() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            lexicon.learn("你好")
            assertEquals(SharedLearnedLexicon.Stats(words = 1, observations = 2), lexicon.stats())
        }
    }

    @Test
    fun forget_removesWordAndReportsWhetherAnythingWasRemoved() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            assertFalse(lexicon.forget("再见"))
            assertTrue(lexicon.forget("你好"))
            assertFalse(lexicon.contains("你好"))
            assertEquals(0, lexicon.stats().words)
        }
    }

    @Test
    fun topWords_ordersByCountThenRecency() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("今天")
            lexicon.learn("明天")
            lexicon.learn("明天")
            assertEquals(listOf("明天", "今天"), lexicon.topWords(8))
            assertEquals(listOf("明天"), lexicon.topWords(1))
        }
    }

    @Test
    fun export_import_roundTrip_preservesWords() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            lexicon.learn("你好")
            lexicon.learn("明天")
            val out = ByteArrayOutputStream()
            lexicon.exportTo(out)
            val exported = out.toString(Charsets.UTF_8)
            assertTrue(exported.startsWith(SharedLearnedLexicon.EXPORT_HEADER))

            val otherDir = File(root, "other").apply { mkdirs() }
            val other = newLexicon(otherDir)
            val result = other.importFrom(ByteArrayInputStream(exported.toByteArray(Charsets.UTF_8)))
            assertEquals(SharedLearnedLexicon.ImportResult.Success(2, 3), result)
            assertTrue(other.contains("你好"))
            assertTrue(other.contains("明天"))
        }
    }

    @Test
    fun import_badHeader_leavesExistingUntouched() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            val result = lexicon.importFrom(
                ByteArrayInputStream("not a header\n你好\t1\n".toByteArray(Charsets.UTF_8)),
            )
            assertEquals(SharedLearnedLexicon.ImportResult.Failure("bad_format"), result)
            assertTrue(lexicon.contains("你好"))
        }
    }

    @Test
    fun import_badRow_leavesExistingUntouched() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            val bad = SharedLearnedLexicon.EXPORT_HEADER + "\n[words]\n" +
                "你好\t1\t1700000000000\n" +
                "坏行无制表符\n"
            val result = lexicon.importFrom(
                ByteArrayInputStream(bad.toByteArray(Charsets.UTF_8)),
            )
            assertEquals(SharedLearnedLexicon.ImportResult.Failure("bad_format"), result)
            assertTrue(lexicon.contains("你好"))
        }
    }

    @Test
    fun persistence_acrossInstances_sameFileIsReloaded() {
        runWithTempDir { root ->
            // 跨版本保留的代码级证明：新实例（模拟升级后进程）
            // 读同一稳定文件名，旧版本学到的词仍在。
            val first = newLexicon(root)
            first.learn("你好")
            first.learn("明天")
            assertTrue(first.flushSync())
            assertTrue(File(root, SharedLearnedLexicon.FILE_NAME).isFile)

            val second = newLexicon(root)
            assertTrue(second.contains("你好"))
            assertTrue(second.contains("明天"))
            assertEquals(2, second.stats().words)
        }
    }

    @Test
    fun load_skipsCorruptLines() {
        runWithTempDir { root ->
            val file = File(root, SharedLearnedLexicon.FILE_NAME)
            file.writeText(
                SharedLearnedLexicon.EXPORT_HEADER + "\n[words]\n" +
                    "你好\t2\t1700000000000\n" +
                    "坏行\n" +
                    "明天\t0\t1700000000000\n" +
                    "再见\t1\t不是数字\n",
                Charsets.UTF_8,
            )
            val lexicon = newLexicon(root)
            assertTrue(lexicon.contains("你好"))
            assertFalse(lexicon.contains("明天"))
            assertFalse(lexicon.contains("再见"))
        }
    }

    @Test
    fun clear_removesAllWords() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            lexicon.clear()
            assertEquals(0, lexicon.stats().words)
            assertFalse(lexicon.contains("你好"))
        }
    }

    @Test
    fun staticFileOps_roundTrip() {
        runWithTempDir { root ->
            val lexicon = newLexicon(root)
            lexicon.learn("你好")
            lexicon.learn("明天")
            assertTrue(lexicon.flushSync())
            assertEquals(2, SharedLearnedLexicon.readStats(root).words)

            val out = ByteArrayOutputStream()
            SharedLearnedLexicon.exportFilesTo(root, out)
            val exported = out.toByteArray(Charsets.UTF_8)

            SharedLearnedLexicon.clearFiles(root)
            assertEquals(0, SharedLearnedLexicon.readStats(root).words)
            assertFalse(File(root, SharedLearnedLexicon.FILE_NAME).exists())

            val result = SharedLearnedLexicon.importFilesFrom(
                root,
                ByteArrayInputStream(exported),
            )
            assertEquals(SharedLearnedLexicon.ImportResult.Success(2, 2), result)
            assertEquals(2, SharedLearnedLexicon.readStats(root).words)
        }
    }
}
