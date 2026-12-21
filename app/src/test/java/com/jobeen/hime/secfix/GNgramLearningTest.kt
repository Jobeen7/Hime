package com.jobeen.hime.secfix

import com.jobeen.hime.base.learning.CommitLearningLog
import com.jobeen.hime.base.ngram.T9SelfTrainModel
import com.jobeen.hime.base.ngram.UserCollocationStore
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** G 组：自训/搭配导入条数上限与清除不复活。 */
class GNgramLearningTest {

    @Test
    fun t9ParseExport_overWordCap_rejected() {
        val text = buildString {
            append(T9SelfTrainModel.EXPORT_HEADER).append('\n')
            append("[words]\n")
            for (i in 0..T9SelfTrainModel.MAX_WORDS) {
                append("946\tw").append(i).append("\t1\t0\n")
            }
            append("[trigrams]\n")
        }
        assertNull(T9SelfTrainModel.parseExport(text))
    }

    @Test
    fun t9ParseWordsText_capsEntries() {
        val text = buildString {
            for (i in 0 until T9SelfTrainModel.MAX_WORDS + 100) {
                append("946\tw").append(i).append("\t1\t0\n")
            }
        }
        val table = HashMap<String, HashMap<String, T9SelfTrainModel.WordEntry>>()
        T9SelfTrainModel.parseWordsText(text, table)
        assertEquals(T9SelfTrainModel.MAX_WORDS, table.values.sumOf { it.size })
    }

    @Test
    fun t9ImportFilesFrom_overCap_filesUntouched() {
        runWithTempDir { root ->
            val wordsFile = File(root, T9SelfTrainModel.WORDS_FILE_NAME)
            wordsFile.writeText("946\t中\t1\t0\n")
            val text = buildString {
                append(T9SelfTrainModel.EXPORT_HEADER).append('\n')
                append("[words]\n")
                for (i in 0..T9SelfTrainModel.MAX_WORDS) {
                    append("946\tw").append(i).append("\t1\t0\n")
                }
                append("[trigrams]\n")
            }
            val result = T9SelfTrainModel.importFilesFrom(
                root,
                ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)),
            )
            assertTrue(result is T9SelfTrainModel.ImportResult.Failure)
            assertEquals("946\t中\t1\t0\n", wordsFile.readText())
        }
    }

    @Test
    fun t9ClearFiles_afterFlush_doesNotResurrect() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 10L)
            model.learn("中", "946")
            model.flush()
            T9SelfTrainModel.clearFiles(root)
            Thread.sleep(500)
            assertEquals(T9SelfTrainModel.Stats(0, 0), T9SelfTrainModel.readStats(root))
        }
    }

    @Test
    fun collocationEntriesFromTsv_capsAndValidatesSegments() {
        val text = buildString {
            for (i in 0 until UserCollocationStore.MAX_PAIRS + 100) {
                append("词").append(i).append("\t好\t1\t0\n")
            }
            append("123\t456\t1\t0\n")
        }
        val entries = UserCollocationStore.entriesFromTsv(text)
        assertEquals(UserCollocationStore.MAX_PAIRS, entries.size)
        assertTrue(entries.none { it.first == "123" })
    }

    @Test
    fun collocationClear_afterFlush_doesNotResurrect() {
        runWithTempDir { root ->
            val file = File(root, "collocations.tsv")
            val store = UserCollocationStore(file, flushDelayMs = 10L)
            store.learn("你好", "世界")
            store.flush()
            assertTrue(store.clear())
            Thread.sleep(500)
            assertFalse(file.exists())
            assertEquals(0, UserCollocationStore(file).stats().pairs)
        }
    }

    @Test
    fun commitLearningLog_clearDropsPendingSample() {
        runWithTempDir { root ->
            val log = CommitLearningLog(File(root, "learning"))
            log.recordPending("你好", "nihao", "schema", allowLearn = true)
            log.clear()
            log.resolvePending("")
            log.awaitWrites()
            assertFalse(log.logFile.exists() && log.logFile.length() > 0)
        }
    }
}
