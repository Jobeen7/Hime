// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.ngram

import com.jobeen.hime.engine.data.EngineMessage.Candidate
import com.jobeen.hime.testsupport.runWithTempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * C01 九键词组自训模型单测：学习 → 候选提升 → 导出/导入往返。
 */
class T9SelfTrainModelTest {

    private fun waitFor(timeoutMs: Long = 10_000L, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun candidates(vararg texts: String): List<Candidate> =
        texts.mapIndexed { index, text -> Candidate(index, text) }

    @Test
    fun digitsOfPinyin_mapsLettersToT9Digits() {
        assertEquals("926", T9SelfTrainModel.digitsOfPinyin("wan"))
        assertEquals("9264", T9SelfTrainModel.digitsOfPinyin("wang"))
        assertEquals("94664", T9SelfTrainModel.digitsOfPinyin("zhong"))
        assertNull(T9SelfTrainModel.digitsOfPinyin(""))
        assertNull(T9SelfTrainModel.digitsOfPinyin("123"))
    }

    @Test
    fun dedupLine_collapsesRepeatedKeys() {
        assertEquals("926", T9SelfTrainModel.dedupLine("9226"))
        assertEquals("926", T9SelfTrainModel.dedupLine("926"))
        assertEquals("2", T9SelfTrainModel.dedupLine("222"))
    }

    @Test
    fun learn_thenPromote_movesLearnedWordFirst() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            // 没学过：原样返回
            val before = candidates("行", "中", "种")
            assertEquals(before, model.promote(before, "946"))
            // 学一次“中”（946）：下次同串候选提到首位
            model.learn("中", "946")
            val after = model.promote(candidates("行", "中", "种"), "946")
            assertEquals(listOf("中", "行", "种"), after.map { it.text })
            // Rime 下标不动（选词按下标定位）
            assertEquals(listOf(1, 0, 2), after.map { it.index })
        }
    }

    @Test
    fun learn_sameLineDifferentTyping_promotesToo() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            // 连按重复键是同一条线：学 9226，下次打 926 同样提升
            model.learn("中", "9226")
            val after = model.promote(candidates("行", "中"), "926")
            assertEquals(listOf("中", "行"), after.map { it.text })
        }
    }

    @Test
    fun learn_otherDigits_doNotPromote() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            val same = candidates("行", "中", "种")
            assertEquals(same, model.promote(same, "947"))
        }
    }

    @Test
    fun learn_laterChoiceOverridesEarlier() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("行", "946")
            model.learn("中", "946")
            // 后点的覆盖先点的：偏好是“中”
            assertEquals("中", model.preferredWord("946"))
            val after = model.promote(candidates("行", "中", "种"), "946")
            assertEquals(listOf("中", "行", "种"), after.map { it.text })
        }
    }

    @Test
    fun learn_trigramContinuation_promotesAfterContext() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            // 连学“你好”“世界”“你好”：形成三元（你好，世界，你好）
            model.learn("你好", "9464")
            model.learn("世界", "9433", prev = "你好")
            model.learn("你好", "9464", prev = "世界")
            // 前文以“你好世界”结尾时，“你好”提到首位。这里用与
            // “你好”无关的数字串（9424），避免线偏好抢先命中，
            // 只验三元搭配分支。
            val after = model.promote(candidates("你们", "你好"), "9424", context = "今天你好世界")
            assertEquals(listOf("你好", "你们"), after.map { it.text })
        }
    }

    @Test
    fun learn_invalidInput_ignored() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "94a")
            model.learn("中", "")
            model.learn("hello", "946")
            model.learn("", "946")
            assertEquals(T9SelfTrainModel.Stats(0, 0), model.stats())
            assertNull(model.preferredWord("946"))
        }
    }

    @Test
    fun addWord_fromPinyin_learnsDigits() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            assertTrue(model.addWord("晚安", "wan an"))
            assertEquals("晚安", model.preferredWord("92626"))
            assertFalse(model.addWord("晚安", ""))
            assertFalse(model.addWord("hello", "wan an"))
        }
    }

    @Test
    fun forget_removesWordAndTrigrams() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("你好", "9464")
            model.learn("世界", "9433", prev = "你好")
            model.learn("你好", "9464", prev = "世界")
            assertTrue(model.stats().trigrams > 0)
            model.forget("世界")
            assertNull(model.preferredWord("9433"))
            assertEquals(0, model.stats().trigrams)
            // “你好”本身还在
            assertEquals("你好", model.preferredWord("9464"))
        }
    }

    @Test
    fun flush_persistsAndReloads() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            model.learn("你好", "9464")
            model.flush()
            assertTrue(waitFor { model.flushCount == 1 })
            assertTrue(File(root, T9SelfTrainModel.WORDS_FILE_NAME).isFile)
            val reloaded = T9SelfTrainModel(root, flushDelayMs = 200L)
            assertEquals("中", reloaded.preferredWord("946"))
            assertEquals("你好", reloaded.preferredWord("9464"))
        }
    }

    @Test
    fun exportImport_roundTrip() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            // 三元计数须两次连续接链：第二次起传 prev，第三次才成三元
            model.learn("你好", "9464", prev = "中")
            model.learn("世界", "9433", prev = "你好")
            val bytes = ByteArrayOutputStream()
            model.exportTo(bytes)
            val exported = bytes.toString(Charsets.UTF_8)
            assertTrue(exported.startsWith(T9SelfTrainModel.EXPORT_HEADER))

            val other = T9SelfTrainModel(Files.createTempDirectory("t9-self-train-import-").toFile())
            val result = other.importFrom(ByteArrayInputStream(exported.toByteArray(Charsets.UTF_8)))
            assertTrue(result is T9SelfTrainModel.ImportResult.Success)
            assertEquals("中", other.preferredWord("946"))
            assertEquals("你好", other.preferredWord("9464"))
            assertTrue(other.stats().trigrams > 0)
        }
    }

    @Test
    fun importMalformed_leavesModelUntouched() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            val bad = "# HIME-T9-SELF-TRAIN/1\n[words]\n94x\t中\t1\t0\n"
            val result = model.importFrom(ByteArrayInputStream(bad.toByteArray(Charsets.UTF_8)))
            assertTrue(result is T9SelfTrainModel.ImportResult.Failure)
            assertEquals("中", model.preferredWord("946"))

            val noHeader = "[words]\n946\t中\t1\t0\n"
            assertTrue(
                model.importFrom(ByteArrayInputStream(noHeader.toByteArray(Charsets.UTF_8)))
                    is T9SelfTrainModel.ImportResult.Failure,
            )
            assertEquals("中", model.preferredWord("946"))
        }
    }

    @Test
    fun staticFileHelpers_exportImportClear() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            model.flush()
            assertTrue(waitFor { model.flushCount == 1 })
            assertEquals(T9SelfTrainModel.Stats(1, 0), T9SelfTrainModel.readStats(root))

            val bytes = ByteArrayOutputStream()
            T9SelfTrainModel.exportFilesTo(root, bytes)
            T9SelfTrainModel.clearFiles(root)
            assertEquals(T9SelfTrainModel.Stats(0, 0), T9SelfTrainModel.readStats(root))

            val result = T9SelfTrainModel.importFilesFrom(
                root,
                ByteArrayInputStream(bytes.toByteArray()),
            )
            assertTrue(result is T9SelfTrainModel.ImportResult.Success)
            assertEquals(T9SelfTrainModel.Stats(1, 0), T9SelfTrainModel.readStats(root))
        }
    }

    @Test
    fun importFrom_overLimit_rejected_modelUntouched() {
        // G5-P2-1：超限导入即拒，不整读进内存；现有模型不动。
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            val oversized = ByteArray(33 * 1024 * 1024)
            val result = model.importFrom(ByteArrayInputStream(oversized))
            assertTrue(result is T9SelfTrainModel.ImportResult.Failure)
            assertEquals("too_large", (result as T9SelfTrainModel.ImportResult.Failure).reason)
            assertEquals("中", model.preferredWord("946"))
        }
    }

    @Test
    fun importFilesFrom_overLimit_rejected_filesUntouched() {
        // G5-P2-1：静态入口同口径——超限即拒，磁盘文件不动。
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            model.flush()
            assertTrue(waitFor { model.flushCount == 1 })
            assertEquals(T9SelfTrainModel.Stats(1, 0), T9SelfTrainModel.readStats(root))
            val oversized = ByteArray(33 * 1024 * 1024)
            val result = T9SelfTrainModel.importFilesFrom(
                root,
                ByteArrayInputStream(oversized),
            )
            assertTrue(result is T9SelfTrainModel.ImportResult.Failure)
            assertEquals("too_large", (result as T9SelfTrainModel.ImportResult.Failure).reason)
            assertEquals(T9SelfTrainModel.Stats(1, 0), T9SelfTrainModel.readStats(root))
        }
    }

    @Test
    fun readCappedImportText_smallCap_throwsOverLimit() {
        // G5-P2-1：助手级——小上限探针：超限即抛 T9ImportTooLargeException。
        val ex = assertThrows(T9ImportTooLargeException::class.java) {
            T9SelfTrainModel.readCappedImportText(
                ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)),
                maxBytes = 3L,
            )
        }
        assertTrue(ex.message?.contains("exceeds limit") == true)
    }

    @Test
    fun readCappedImportText_withinCap_returnsExactText() {
        // 对照组：限内文本原样返回。
        assertEquals(
            "hello",
            T9SelfTrainModel.readCappedImportText(
                ByteArrayInputStream("hello".toByteArray(Charsets.UTF_8)),
                maxBytes = 5L,
            ),
        )
    }

    @Test
    fun externalFileChange_isPickedUpWithoutRestart() {
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            model.flush()
            assertTrue(waitFor { model.flushCount == 1 })
            // 设置页直接写盘（模拟导入）：引擎侧实例下次调用即看到
            val bytes = ByteArrayOutputStream()
            T9SelfTrainModel.exportFilesTo(root, bytes)
            val text = bytes.toString(Charsets.UTF_8)
                .replace("946\t中\t", "946\t行\t")
            val importResult = T9SelfTrainModel.importFilesFrom(
                root,
                ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)),
            )
            assertTrue(importResult is T9SelfTrainModel.ImportResult.Success)
            // 指纹是 (mtime, 长度)：“中”→“行”等长替换且同毫秒写入时指纹不变，
            // 须把 mtime 推到不同值才算一次真实的外部改动（生产上导入与上次
            // 落盘总隔着用户操作，不会同毫秒；此处显式模拟时间流逝）。
            root.listFiles()?.forEach {
                assertTrue(it.setLastModified(System.currentTimeMillis() + 5000))
            }
            assertEquals("行", model.preferredWord("946"))
        }
    }

    @Test
    fun externalFileChange_sameFingerprint_notReloaded() {
        // G5-P3-1 对照组：指纹不变（同长替换＋mtime 复原）即不重载，仍见旧词。
        runWithTempDir { root ->
            val model = T9SelfTrainModel(root, flushDelayMs = 200L)
            model.learn("中", "946")
            model.flush()
            assertTrue(waitFor { model.flushCount == 1 })
            val wordsFile = File(root, T9SelfTrainModel.WORDS_FILE_NAME)
            val mtime = wordsFile.lastModified()
            val before = wordsFile.readText(Charsets.UTF_8)
            assertTrue(before.contains("946\t中\t"))
            val after = before.replace("946\t中\t", "946\t行\t")
            assertTrue(after.contains("946\t行\t"))
            wordsFile.writeText(after)
            assertTrue(wordsFile.setLastModified(mtime))
            assertEquals("中", model.preferredWord("946"))
        }
    }
}
