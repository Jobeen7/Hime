// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.secfix

import com.jobeen.hime.base.speech.AsrModelCheck
import com.jobeen.hime.base.speech.AsrModelStore
import com.jobeen.hime.base.speech.AsrPrefs
import com.jobeen.hime.base.speech.FinalTextNormalizer
import com.jobeen.hime.base.speech.OfflineAsrModelCatalog
import com.jobeen.hime.base.speech.SecondPassGate
import com.jobeen.hime.base.speech.WordLanguageModel
import com.jobeen.hime.base.speech.deleteWithoutFollowingSymlinks
import com.jobeen.hime.base.speech.isSafeArchiveName
import com.jobeen.hime.base.speech.selectSpeechModelAsset
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** A 组：编目模型已验证标记、symlink 安全删除、资产名、文本上限。 */
class AModelSpeechTest {

    private class FakePrefs : AsrPrefs {
        val map = LinkedHashMap<String, Any>()
        override fun getString(key: String): String? = map[key] as? String
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun getBoolean(key: String, default: Boolean): Boolean =
            map[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
        override fun contains(key: String): Boolean = map.containsKey(key)
    }

    @Test
    fun catalogModel_layoutOnlyWithoutVerifiedMark_isNotReady() {
        val root = Files.createTempDirectory("a-asr-store").toFile()
        val store = AsrModelStore(root, File(root, "legacy"), FakePrefs())
        val entry = OfflineAsrModelCatalog.MODELS.first()
        // 无文件：MISSING（不是损坏）。
        assertEquals(AsrModelCheck.MISSING, store.checkModel(entry.id))
        assertFalse(store.isVerifiedDownload(entry.id))
        store.markVerifiedDownload(entry.id)
        assertTrue(store.isVerifiedDownload(entry.id))
        // 有标记但无文件仍是 MISSING，不冒充就绪。
        assertEquals(AsrModelCheck.MISSING, store.checkModel(entry.id))
        store.clearVerifiedDownload(entry.id)
        assertFalse(store.isVerifiedDownload(entry.id))
    }

    @Test
    fun deleteWithoutFollowingSymlinks_keepsLinkTarget() {
        val root = Files.createTempDirectory("a-symlink").toFile()
        val outside = File(root, "outside").apply { mkdirs() }
        val victim = File(outside, "keep.txt").apply { writeText("keep") }
        val modelDir = File(root, "model").apply { mkdirs() }
        val link = File(modelDir, "linked")
        val created = runCatching {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        }.isSuccess
        assumeTrue(created)
        deleteWithoutFollowingSymlinks(modelDir)
        assertFalse(modelDir.exists())
        assertTrue(victim.exists())
        assertEquals("keep", victim.readText())
    }

    @Test
    fun cleanupOrphans_symlinkedOrphan_keepsTarget() {
        val root = Files.createTempDirectory("a-asr-cleanup").toFile()
        val outside = File(root, "outside").apply { mkdirs() }
        val victim = File(outside, "keep.txt").apply { writeText("keep") }
        val storeRoot = File(root, "speech-models").apply { mkdirs() }
        val link = File(storeRoot, "orphan-link")
        val created = runCatching {
            Files.createSymbolicLink(link.toPath(), outside.toPath())
        }.isSuccess
        assumeTrue(created)
        val store = AsrModelStore(root, File(root, "legacy"), FakePrefs())
        store.cleanupOrphansAndPartFiles()
        assertTrue(victim.exists())
        assertFalse(Files.isSymbolicLink(link.toPath()))
    }

    @Test
    fun archiveName_pathTraversalRejectedAndNotSelected() {
        assertFalse(isSafeArchiveName("../evil.tar.bz2"))
        assertFalse(isSafeArchiveName("a/b.tar.bz2"))
        assertFalse(isSafeArchiveName("a\\b.tar.bz2"))
        assertFalse(isSafeArchiveName(".."))
        assertTrue(isSafeArchiveName("model-2024-01-01.tar.bz2"))
        val prefix =
            "sherpa-onnx-x-asr-160ms-streaming-zipformer-transducer-zh-en-punct-int8-"
        assertNull(selectSpeechModelAsset(listOf("../${prefix}2025-01-01.tar.bz2")))
        assertEquals(
            "${prefix}2024-01-01.tar.bz2",
            selectSpeechModelAsset(
                listOf(
                    "../${prefix}2025-01-01.tar.bz2",
                    "${prefix}2024-01-01.tar.bz2",
                ),
            ),
        )
    }

    @Test
    fun secondPassGate_overlongText_returnsSecondUngated() {
        val model = object : WordLanguageModel {
            override fun id(word: String): Int = 1
            override fun unigram(wordId: Int): Double = 0.0
            override fun bigram(prevId: Int, wordId: Int): Double = 0.0
            override fun trigram(prev2Id: Int, prevId: Int, wordId: Int): Double = 0.0
        }
        val first = "甲".repeat(2000)
        val second = "乙".repeat(2000)
        assertEquals(second, SecondPassGate(model).merge(first, second))
    }

    @Test
    fun finalTextNormalizer_longNoPunctuation_completesAndKeepsText() {
        val text = "这是一个没有标点的长句子吧" + "继续说下去".repeat(2000)
        val out = FinalTextNormalizer.addPunctuation(text)
        assertTrue(out.startsWith("这是一个没有标点的长句子吧"))
        assertTrue(out.length >= text.length)
    }
}
