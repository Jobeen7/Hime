// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F11 语音清单扩充：编目／存储／切换流／内存压力／纠错／二次校正／本地兜底。 */
class F11VoiceListTest {

    private class MapAsrPrefs : AsrPrefs {
        private val strings = HashMap<String, String?>()
        private val bools = HashMap<String, Boolean>()
        override fun getString(key: String): String? = strings[key]
        override fun putString(key: String, value: String?) {
            strings[key] = value
        }

        override fun getBoolean(key: String, default: Boolean): Boolean = bools[key] ?: default
        override fun putBoolean(key: String, value: Boolean) {
            bools[key] = value
        }

        override fun contains(key: String): Boolean = strings.containsKey(key) || bools.containsKey(key)
    }

    private fun tempDir(): File = Files.createTempDirectory("f11-test").toFile()

    private fun installTransducer(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.onnx").writeBytes(byteArrayOf(1))
        File(dir, "joiner.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun installSenseVoice(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "model.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun installParaformer(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun store(root: File): AsrModelStore {
        val legacy = File(root, "speech").also { it.mkdirs() }
        return AsrModelStore(root, legacy, MapAsrPrefs())
    }

    // 编目

    @Test fun catalogHasEightModelsWithUniqueIds() {
        assertEquals(8, OfflineAsrModelCatalog.MODELS.size)
        assertEquals(8, OfflineAsrModelCatalog.MODELS.map { it.id }.toSet().size)
    }

    @Test fun catalogUrlsAreRealSherpaReleaseAssets() {
        OfflineAsrModelCatalog.MODELS.forEach { entry ->
            assertTrue(entry.downloadUrl.startsWith(OfflineAsrModelCatalog.SHERPA_ASR_RELEASE_BASE_URL + "/"))
            assertTrue(entry.downloadUrl.endsWith(".tar.bz2"))
            assertEquals(entry.downloadUrl.substringAfterLast('/'), entry.archiveName)
        }
    }

    @Test fun catalogDefaultIsSenseVoiceSmall() {
        val defaults = OfflineAsrModelCatalog.MODELS.filter { it.isDefaultRecommended }
        assertEquals(listOf("sensevoice-small"), defaults.map { it.id })
    }

    @Test fun catalogRamCompatibility() {
        val qwen = OfflineAsrModelCatalog.modelById("qwen3-asr-0-6b")!!
        assertEquals(
            AsrRamCompatibility.RISK_INSUFFICIENT,
            OfflineAsrModelCatalog.compatibilityFor(qwen, AsrRamTier.LOW_6GB),
        )
        // 8GB 档下限 7200 < qwen3 最低 10500：先判内存不足，不是 TIGHT。
        assertEquals(
            AsrRamCompatibility.RISK_INSUFFICIENT,
            OfflineAsrModelCatalog.compatibilityFor(qwen, AsrRamTier.MID_8GB),
        )
        assertEquals(
            AsrRamCompatibility.RECOMMENDED,
            OfflineAsrModelCatalog.compatibilityFor(qwen, AsrRamTier.HIGH_12GB_PLUS),
        )
        // TIGHT 只落在“最低内存够档、但属大而准档”的模型上。
        val firered = OfflineAsrModelCatalog.modelById("firered2-ctc-zh-en")!!
        assertEquals(
            AsrRamCompatibility.TIGHT,
            OfflineAsrModelCatalog.compatibilityFor(firered, AsrRamTier.MID_8GB),
        )
        assertEquals(
            AsrRamCompatibility.RECOMMENDED,
            OfflineAsrModelCatalog.compatibilityFor(firered, AsrRamTier.HIGH_12GB_PLUS),
        )
        assertEquals(AsrRamTier.MID_8GB, OfflineAsrModelCatalog.ramTierFromTotalMb(8000L))
        assertNull(OfflineAsrModelCatalog.modelById("nope"))
    }

    // 文件布局

    @Test fun catalogFilesLocatePerArch() {
        val root = tempDir()
        val transducer = File(root, "t").also { installTransducer(it) }
        assertEquals(4, CatalogModelFiles.locate(transducer, AsrModelArch.TRANSDUCER)?.size)
        val sense = File(root, "s").also { installSenseVoice(it) }
        assertEquals(2, CatalogModelFiles.locate(sense, AsrModelArch.SENSEVOICE)?.size)
        val para = File(root, "p").also { installParaformer(it) }
        assertEquals(3, CatalogModelFiles.locate(para, AsrModelArch.PARAFORMER)?.size)
        // Paraformer 缺 joiner：transducer 口径判不完整。
        assertNull(CatalogModelFiles.locate(para, AsrModelArch.TRANSDUCER))
        // 布局未核对的架构一律 null，不虚构就绪。
        assertNull(CatalogModelFiles.locate(transducer, AsrModelArch.FIRE_RED_CTC))
        assertNull(CatalogModelFiles.locate(transducer, AsrModelArch.FUNASR_NANO))
        assertNull(CatalogModelFiles.locate(transducer, AsrModelArch.QWEN3_ASR))
        assertFalse(CatalogModelFiles.isLayoutVerified(AsrModelArch.QWEN3_ASR))
        assertTrue(CatalogModelFiles.isLayoutVerified(AsrModelArch.SENSEVOICE))
    }

    // 存储：就绪／卸载／选择

    @Test fun storeReadyAndUninstall() {
        val root = tempDir()
        val s = store(root)
        assertFalse(s.isReady("zipformer-bilingual"))
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        assertTrue(s.isReady("zipformer-bilingual"))
        assertEquals(listOf("zipformer-bilingual"), s.installedIds())
        assertTrue(s.uninstall("zipformer-bilingual"))
        assertFalse(s.isReady("zipformer-bilingual"))
        assertFalse(s.uninstall("zipformer-bilingual"))
        assertFalse(s.isReady("nope"))
        // legacy 目录就绪判定走既有 transducer 口径。
        assertFalse(s.isLegacyReady())
        installTransducer(File(root, "speech"))
        assertTrue(s.isLegacyReady())
    }

    @Test fun storeCheckModelDistinguishesMissingAndCorrupt() {
        val root = tempDir()
        val s = store(root)
        // 未下载／未知 id／布局未核对：MISSING。
        assertEquals(AsrModelCheck.MISSING, s.checkModel("zipformer-bilingual"))
        assertEquals(AsrModelCheck.MISSING, s.checkModel("nope"))
        assertEquals(AsrModelCheck.MISSING, s.checkModel("qwen3-asr-0-6b"))
        // 完整：READY。
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        assertEquals(AsrModelCheck.READY, s.checkModel("zipformer-bilingual"))
        assertEquals(listOf("zipformer-bilingual"), s.installedIds())
        // 任一应有文件为空（中断下载残留）：INTEGRITY_ERROR，
        // 不再列为已安装、不可选。
        File(s.modelDirFor("zipformer-bilingual"), "decoder.onnx").writeBytes(byteArrayOf())
        assertEquals(AsrModelCheck.INTEGRITY_ERROR, s.checkModel("zipformer-bilingual"))
        assertFalse(s.isReady("zipformer-bilingual"))
        assertEquals(emptyList<String>(), s.installedIds())
    }

    @Test fun storeCorruptedMarkRoundTripAndUninstallClears() {
        val root = tempDir()
        val s = store(root)
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        assertTrue(s.isReady("zipformer-bilingual"))
        s.markModelCorrupted("zipformer-bilingual")
        assertTrue(s.isMarkedCorrupted("zipformer-bilingual"))
        assertEquals(listOf("zipformer-bilingual"), s.corruptedIds())
        assertEquals(AsrModelCheck.INTEGRITY_ERROR, s.checkModel("zipformer-bilingual"))
        assertFalse(s.isReady("zipformer-bilingual"))
        assertEquals(emptyList<String>(), s.installedIds())
        s.clearCorrupted("zipformer-bilingual")
        assertFalse(s.isMarkedCorrupted("zipformer-bilingual"))
        assertEquals(emptyList<String>(), s.corruptedIds())
        assertTrue(s.isReady("zipformer-bilingual"))
        // 卸载同时清标记。
        s.markModelCorrupted("zipformer-bilingual")
        assertTrue(s.uninstall("zipformer-bilingual"))
        assertFalse(s.isMarkedCorrupted("zipformer-bilingual"))
    }

    @Test fun storeCleanupRemovesOrphansAndPartFilesKeepsKnown() {
        val root = tempDir()
        val s = store(root)
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        val modelsRoot = File(root, AsrModelStore.STORE_DIR_NAME)
        File(modelsRoot, "not-a-model").also { it.mkdirs() }
        File(modelsRoot, "zipformer-bilingual.tmp").also { it.mkdirs() }
        File(modelsRoot, "leftover.old").also { it.mkdirs() }
        // 未知零散文件不动（只清目录与明确的临时项）。
        File(modelsRoot, "notes.txt").writeText("keep")
        val removed = s.cleanupOrphansAndPartFiles()
        assertEquals(
            listOf("leftover.old", "not-a-model", "zipformer-bilingual.tmp"),
            removed.sorted(),
        )
        assertTrue(s.isReady("zipformer-bilingual"))
        assertTrue(File(modelsRoot, "notes.txt").isFile)
        assertFalse(File(modelsRoot, "not-a-model").exists())
        // 空模型根／无孤儿时返回空，不抛错。
        assertEquals(emptyList<String>(), s.cleanupOrphansAndPartFiles())
    }

    @Test fun storeSelectionPersists() {
        val root = tempDir()
        val prefs = MapAsrPrefs()
        val s = AsrModelStore(root, File(root, "speech"), prefs)
        assertNull(s.getSelectedModelId())
        s.setSelectedModelId("zipformer-bilingual")
        assertEquals("zipformer-bilingual", s.getSelectedModelId())
        s.setSelectedModelId(AsrLanguage.ENGLISH, "zipformer-bilingual")
        assertEquals("zipformer-bilingual", s.getSelectedModelId(AsrLanguage.ENGLISH))
        s.setRefinementEnabled(AsrLanguage.CHINESE, true)
        assertTrue(s.isRefinementEnabled(AsrLanguage.CHINESE))
        assertFalse(s.isRefinementEnabled(AsrLanguage.ENGLISH))
    }

    // 管理：按语言选模型／切换／管线声明

    @Test fun managerSelectionFallsBackPerLanguage() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        assertNull(manager.selectionForLanguage(AsrLanguage.CHINESE))
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        assertEquals("zipformer-bilingual", manager.selectionForLanguage(AsrLanguage.CHINESE))
        assertEquals("zipformer-bilingual", manager.selectionForLanguage(AsrLanguage.ENGLISH))
        // 日语今天没有可运行的编目模型：返回 null，不虚构可用。
        assertNull(manager.selectionForLanguage(AsrLanguage.JAPANESE))
        assertNull(manager.selectionForLanguage(AsrLanguage.KOREAN))
    }

    @Test fun managerSelectionPrefersReadyRunnablePreferred() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        installTransducer(s.modelDirFor("zipformer-zh-14m"))
        manager.setModel("zipformer-zh-14m", AsrLanguage.CHINESE)
        assertEquals("zipformer-zh-14m", manager.selectionForLanguage(AsrLanguage.CHINESE))
        // 英文未选过：回退链给双语模型（中文已选不影响英文）。
        assertEquals("zipformer-bilingual", manager.selectionForLanguage(AsrLanguage.ENGLISH))
    }

    @Test fun managerSetModelRejectsNotReadyAndNotRunnable() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        // 未下载：拒绝。
        try {
            manager.setModel("zipformer-bilingual", AsrLanguage.CHINESE)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        // SenseVoice 已下载但引擎分支未接：拒绝选上。
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        assertTrue(manager.isReady("sensevoice-small"))
        assertFalse(manager.isRunnable("sensevoice-small"))
        try {
            manager.setModel("sensevoice-small", AsrLanguage.CHINESE)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        // 语言不支持：拒绝。
        installTransducer(s.modelDirFor("zipformer-zh-14m"))
        try {
            manager.setModel("zipformer-zh-14m", AsrLanguage.ENGLISH)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun managerActiveDirUsesSelectedModel() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        manager.setModel("zipformer-bilingual", AsrLanguage.CHINESE)
        assertEquals(s.modelDirFor("zipformer-bilingual"), manager.activeModelDir())
    }

    @Test fun managerPipelineDeclaresPreviewAndFinalizer() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        installTransducer(s.modelDirFor("zipformer-bilingual"))
        val plain = manager.resolvePipeline("zipformer-bilingual", AsrLanguage.CHINESE, false)
        assertEquals("zipformer-bilingual", plain.previewModelId)
        assertEquals("zipformer-bilingual", plain.finalizerModelId)
        assertFalse(plain.wholeSentence)
        assertTrue(plain.executable)
        // 开二次校正但 SenseVoice 未下载：定稿模型回落主模型，不冒充。
        manager.setRefinementEnabled(true, AsrLanguage.CHINESE)
        val noFinalizer = manager.resolvePipeline("zipformer-bilingual", AsrLanguage.CHINESE, true)
        assertEquals("zipformer-bilingual", noFinalizer.finalizerModelId)
        assertTrue(noFinalizer.wholeSentence)
        // SenseVoice 已下载：定稿模型为它，但它不可运行，管线不可执行。
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        val gated = manager.resolvePipeline("zipformer-bilingual", AsrLanguage.CHINESE, true)
        assertEquals("sensevoice-small", gated.finalizerModelId)
        assertFalse(gated.executable)
    }

    @Test fun managerDownloadRefusesUnverifiedLayout() {
        val root = tempDir()
        val manager = AsrModelManager(store(root))
        // 布局未核对的架构不发起下载（单测不断网：只断言前置判定）。
        // 注意：download 是 suspend，此处用 runBlocking 测前置分支即可
        // （LayoutUnverified 在任何网络调用前返回）。
        val result = kotlinx.coroutines.runBlocking { manager.download("qwen3-asr-0-6b") }
        assertEquals(AsrModelManager.DownloadResult.LayoutUnverified, result)
        val unknown = kotlinx.coroutines.runBlocking { manager.download("nope") }
        assertEquals(AsrModelManager.DownloadResult.UnknownModel, unknown)
    }

    // 内存压力

    @Test fun memoryPressureThresholds() {
        assertTrue(AsrMemoryPressure.isTight(100L, 1000L, 8000L, true))
        assertTrue(AsrMemoryPressure.isTight(1500L, 1000L, 8000L, false))
        assertTrue(AsrMemoryPressure.isTight(500L, 100L, 8000L, false))
        assertFalse(AsrMemoryPressure.isTight(4000L, 1000L, 8000L, false))
        assertFalse(AsrMemoryPressure.isTight(4000L, 0L, 0L, false))
        // 会话进行中不释放。
        assertFalse(
            AsrMemoryPressure.shouldReleaseOnKeyboardHidden(true, 100L, 1000L, 8000L, true),
        )
        assertTrue(
            AsrMemoryPressure.shouldReleaseOnKeyboardHidden(false, 100L, 1000L, 8000L, true),
        )
    }

    // 语音纠错词表

    @Test fun correctionsApplyLongestMatchFirst() {
        val rules = VoiceCorrections.of("南崩 难绷\n塞伯朋克 赛博朋克\ncat 猫")
        assertEquals(3, rules.size)
        assertEquals("我觉得难绷", rules.apply("我觉得南崩"))
        assertEquals("赛博朋克很好", rules.apply("塞伯朋克很好"))
        // 英文只在整词处替换。
        assertEquals("猫 category", rules.apply("cat category"))
        assertEquals("category", rules.apply("category"))
        // 换上去的字不再参与匹配：A→B、B→C 不连成 A→C。
        val chain = VoiceCorrections.of("甲 乙\n乙 丙")
        assertEquals("乙", chain.apply("甲"))
        // 空行/无分隔/自反行忽略。
        val sparse = VoiceCorrections.of("\n无分隔\n同 同\n")
        assertEquals(0, sparse.size)
        assertEquals("原文", sparse.apply("原文"))
    }

    // 二次校正把关

    private class FakeWordModel(
        private val words: Map<String, Int>,
        private val uni: Map<Int, Double>,
        private val bi: Map<Pair<Int, Int>, Double>,
        private val tri: Map<Triple<Int, Int, Int>, Double>,
    ) : WordLanguageModel {
        override fun id(word: String): Int = words[word] ?: -1
        override fun unigram(wordId: Int): Double = uni[wordId] ?: -9.0
        override fun bigram(prevId: Int, wordId: Int): Double = bi[prevId to wordId] ?: -9.0
        override fun trigram(prev2Id: Int, prevId: Int, wordId: Int): Double =
            tri[Triple(prev2Id, prevId, wordId)] ?: -9.0
    }

    private fun fakeModel(): WordLanguageModel {
        val words = mapOf(
            "你" to 1, "好" to 2, "世" to 3, "界" to 4, "世界" to 5,
            "我" to 6, "觉" to 7, "得" to 8, "觉得" to 9,
            "难" to 10, "绷" to 11, "难绷" to 12, "南" to 13, "崩" to 14,
        )
        return FakeWordModel(
            words = words,
            uni = mapOf(1 to -1.0, 2 to -1.0, 5 to -1.0, 6 to -1.0, 9 to -1.0, 12 to -1.0),
            bi = mapOf((1 to 2) to -1.0, (6 to 9) to -1.0),
            tri = mapOf(
                Triple(1, 2, 5) to -1.0,
                Triple(6, 9, 12) to -1.0,
                Triple(6, 9, 13) to -5.0,
                Triple(9, 13, 14) to -5.0,
            ),
        )
    }

    @Test fun gateVetoesBadSecondPassChange() {
        val gate = SecondPassGate(fakeModel())
        // 第二遍把“世”改成未登录的“是”：否决，换回第一遍。
        assertEquals("你好世界", gate.merge("你好世界", "你好是界"))
    }

    @Test fun gateAcceptsGoodSecondPassChange() {
        val gate = SecondPassGate(fakeModel())
        // 第二遍把“南崩”改成成词的“难绷”：接受。
        assertEquals("我觉得难绷", gate.merge("我觉得南崩", "我觉得难绷"))
    }

    @Test fun gatePassesThroughWithoutModelOrBlank() {
        val gate = SecondPassGate(null)
        assertEquals("第二遍", gate.merge("第一遍", "第二遍"))
        val withModel = SecondPassGate(fakeModel())
        assertEquals("第二遍", withModel.merge("", "第二遍"))
        assertEquals("", withModel.merge("第一遍", ""))
        assertEquals("第二遍", withModel.merge("第一遍", "第二遍"))
        // 数字改动照旧采用第二遍。
        assertEquals("明天4点", withModel.merge("明天3点", "明天4点"))
    }

    @Test fun finalizerChainsCorrectionsThenGate() {
        val corrections = VoiceCorrections.of("南崩 难绷")
        // 无把关模型时：只过词表。
        assertEquals(
            "我觉得难绷",
            SpeechFinalizer.finalize("我觉得南崩", "我觉得南崩", corrections, null),
        )
        assertEquals("我觉得南崩", SpeechFinalizer.finalizePartial("我觉得南崩", null))
        assertEquals("我觉得难绷", SpeechFinalizer.finalizePartial("我觉得南崩", corrections))
        // 有把关模型时：词表后再过把关。
        val gate = SecondPassGate(fakeModel())
        assertEquals(
            "你好世界",
            SpeechFinalizer.finalize("你好世界", "你好是界", null, gate),
        )
    }

    // 本地兜底 + 后端描述

    @Test fun routerLocalFallback() {
        val ready = setOf("zipformer-bilingual")
        val isReadyAndRunnable: (String) -> Boolean = { it in ready }
        assertEquals(
            "zipformer-bilingual",
            AsrEngineRouter.resolveLocalFallback("zipformer-bilingual", AsrLanguage.CHINESE, isReadyAndRunnable),
        )
        assertEquals(
            "zipformer-bilingual",
            AsrEngineRouter.resolveLocalFallback("zipformer-zh-14m", AsrLanguage.CHINESE, isReadyAndRunnable),
        )
        assertNull(
            AsrEngineRouter.resolveLocalFallback(null, AsrLanguage.JAPANESE, isReadyAndRunnable),
        )
        assertNull(
            AsrEngineRouter.resolveLocalFallback("zipformer-zh-14m", AsrLanguage.CHINESE) { false },
        )
    }

    @Test fun localBackendDescriptor() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        installTransducer(File(root, "speech"))
        val described = LocalAsrBackend.describe(manager, s)
        assertEquals("local-offline", described.backendId)
        assertTrue(described.available)
        assertTrue(described.supportedLanguages.contains(AsrLanguage.CHINESE))
        assertTrue(described.supportedLanguages.contains(AsrLanguage.ENGLISH))
        assertNull(described.activeModelId)
    }
}
