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

    private fun installParaformerOffline(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "model.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun installParaformerStreaming(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun installFireRed(dir: File) {
        dir.mkdirs()
        File(dir, "tokens.txt").writeText("a\n")
        File(dir, "model.int8.onnx").writeBytes(byteArrayOf(1))
    }

    private fun installFunAsr(dir: File) {
        dir.mkdirs()
        File(dir, "encoder_adaptor.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "embedding.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "llm.int8.onnx").writeBytes(byteArrayOf(1))
        val tok = File(dir, "Qwen3-0.6B").also { it.mkdirs() }
        File(tok, "tokenizer.json").writeText("{}")
        File(tok, "vocab.json").writeText("{}")
        File(tok, "merges.txt").writeText("")
    }

    private fun installQwen3(dir: File) {
        dir.mkdirs()
        File(dir, "conv_frontend.onnx").writeBytes(byteArrayOf(1))
        File(dir, "encoder.int8.onnx").writeBytes(byteArrayOf(1))
        File(dir, "decoder.int8.onnx").writeBytes(byteArrayOf(1))
        val tok = File(dir, "tokenizer").also { it.mkdirs() }
        File(tok, "vocab.json").writeText("{}")
        File(tok, "merges.txt").writeText("")
        File(tok, "tokenizer_config.json").writeText("{}")
    }

    private fun entry(id: String): OfflineAsrModelEntry =
        OfflineAsrModelCatalog.modelById(id)!!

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
        assertEquals(4, CatalogModelFiles.locate(transducer, entry("zipformer-bilingual"))?.size)
        val sense = File(root, "s").also { installSenseVoice(it) }
        assertEquals(2, CatalogModelFiles.locate(sense, entry("sensevoice-small"))?.size)
        val paraOffline = File(root, "p").also { installParaformerOffline(it) }
        assertEquals(2, CatalogModelFiles.locate(paraOffline, entry("paraformer-zh-small"))?.size)
        val paraStreaming = File(root, "ps").also { installParaformerStreaming(it) }
        assertEquals(3, CatalogModelFiles.locate(paraStreaming, entry("paraformer-streaming-zh-en"))?.size)
        // 离线包没有 encoder/decoder：流式口径判不完整；反之亦然。
        assertNull(CatalogModelFiles.locate(paraOffline, entry("paraformer-streaming-zh-en")))
        assertNull(CatalogModelFiles.locate(paraStreaming, entry("paraformer-zh-small")))
        val firered = File(root, "f").also { installFireRed(it) }
        assertEquals(2, CatalogModelFiles.locate(firered, entry("firered2-ctc-zh-en"))?.size)
        val funasr = File(root, "n").also { installFunAsr(it) }
        assertEquals(4, CatalogModelFiles.locate(funasr, entry("funasr-nano"))?.size)
        // FunASR 缺一个分词文件即不完整。
        File(funasr, "Qwen3-0.6B/merges.txt").delete()
        assertNull(CatalogModelFiles.locate(funasr, entry("funasr-nano")))
        val qwen = File(root, "q").also { installQwen3(it) }
        assertEquals(4, CatalogModelFiles.locate(qwen, entry("qwen3-asr-0-6b"))?.size)
        assertNull(CatalogModelFiles.locate(qwen, entry("firered2-ctc-zh-en")))
        // 发布包解压后文件在包名顶层目录下一层：递归定位照样找到。
        val nested = File(root, "stage/pkg").also { it.mkdirs() }
        installSenseVoice(nested)
        assertEquals(2, CatalogModelFiles.locate(File(root, "stage"), entry("sensevoice-small"))?.size)
        // 8 个编目模型的布局全部已核对。
        AsrModelArch.entries.forEach { assertTrue(CatalogModelFiles.isLayoutVerified(it)) }
    }

    @Test fun catalogExtractFilterKeepsOnlyNeededFiles() {
        val sense = entry("sensevoice-small")
        assertTrue(CatalogModelFiles.shouldExtract("pkg/model.int8.onnx", sense))
        assertTrue(CatalogModelFiles.shouldExtract("pkg/tokens.txt", sense))
        assertFalse(CatalogModelFiles.shouldExtract("pkg/test_wavs/1.wav", sense))
        assertFalse(CatalogModelFiles.shouldExtract("pkg/README.md", sense))
        val funasr = entry("funasr-nano")
        assertTrue(CatalogModelFiles.shouldExtract("pkg/llm.int8.onnx", funasr))
        assertTrue(CatalogModelFiles.shouldExtract("pkg/Qwen3-0.6B/tokenizer.json", funasr))
        assertFalse(CatalogModelFiles.shouldExtract("pkg/test_wavs/transcript.txt", funasr))
        val qwen = entry("qwen3-asr-0-6b")
        assertTrue(CatalogModelFiles.shouldExtract("pkg/conv_frontend.onnx", qwen))
        assertTrue(CatalogModelFiles.shouldExtract("pkg/tokenizer/merges.txt", qwen))
        assertFalse(CatalogModelFiles.shouldExtract("pkg/test_wavs/raokouling.wav", qwen))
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
        // 日/粤/韩今天没有可运行的编目模型：返回 null，不虚构可用。
        assertNull(manager.selectionForLanguage(AsrLanguage.JAPANESE))
        assertNull(manager.selectionForLanguage(AsrLanguage.KOREAN))
        // SenseVoice 装好后，日/粤/韩回退到它（编目里唯一支持这三语的模型）。
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        assertEquals("sensevoice-small", manager.selectionForLanguage(AsrLanguage.JAPANESE))
        assertEquals("sensevoice-small", manager.selectionForLanguage(AsrLanguage.CANTONESE))
        assertEquals("sensevoice-small", manager.selectionForLanguage(AsrLanguage.KOREAN))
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

    @Test fun managerSetModelRejectsNotReadyAndWrongLanguage() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        // 未下载：拒绝。
        try {
            manager.setModel("zipformer-bilingual", AsrLanguage.CHINESE)
            throw AssertionError("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
        }
        // SenseVoice 已下载：引擎分支已接，可以选上。
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        assertTrue(manager.isReady("sensevoice-small"))
        assertTrue(manager.isRunnable("sensevoice-small"))
        manager.setModel("sensevoice-small", AsrLanguage.CHINESE)
        assertEquals("sensevoice-small", manager.selectionForLanguage(AsrLanguage.CHINESE))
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
        // SenseVoice 已下载：定稿模型为它，分支已接，管线可执行。
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        val gated = manager.resolvePipeline("zipformer-bilingual", AsrLanguage.CHINESE, true)
        assertEquals("sensevoice-small", gated.finalizerModelId)
        assertTrue(gated.executable)
    }

    @Test fun managerActiveModelEntry() {
        val root = tempDir()
        val s = store(root)
        val manager = AsrModelManager(s)
        assertNull(manager.activeModelEntry())
        installSenseVoice(s.modelDirFor("sensevoice-small"))
        manager.setModel("sensevoice-small", AsrLanguage.CHINESE)
        assertEquals("sensevoice-small", manager.activeModelEntry()?.id)
    }

    @Test fun managerDownloadRejectsUnknownModel() {
        val root = tempDir()
        val manager = AsrModelManager(store(root))
        // 未知 id 在任何网络调用前返回（单测不断网）。
        val unknown = kotlinx.coroutines.runBlocking { manager.download("nope") }
        assertEquals(AsrModelManager.DownloadResult.UnknownModel, unknown)
        // 全部编目布局已核对：已核对的模型不再走 LayoutUnverified 门。
        AsrModelArch.entries.forEach { assertTrue(CatalogModelFiles.isLayoutVerified(it)) }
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

    // 二次校正把关：词模型文件

    private fun wordLmText(): String = listOf(
        "# 词模型",
        "1\t你\t-1.0",
        "1\t好\t-1.0",
        "1\t世\t-1.0",
        "1\t界\t-1.0",
        "1\t世界\t-1.0",
        "1\t我\t-1.0",
        "1\t觉\t-1.0",
        "1\t得\t-1.0",
        "1\t觉得\t-1.0",
        "1\t难\t-1.0",
        "1\t绷\t-1.0",
        "1\t难绷\t-1.0",
        "1\t南\t-1.0",
        "1\t崩\t-1.0",
        "2\t你 好\t-1.0",
        "2\t我 觉得\t-1.0",
        "3\t你 好 世界\t-1.0",
        "3\t我 觉得 难绷\t-1.0",
        "3\t我 觉得 南\t-5.0",
        "3\t觉得 南 崩\t-5.0",
    ).joinToString("\n")

    @Test fun forFilesReturnsNullWithoutWordModel() {
        // 空目录、只有无关文件时均为未装（无把关）。
        assertNull(SecondPassGate.forFiles(tempDir()))
        val other = tempDir().also { File(it, "other.txt").writeText("x") }
        assertNull(SecondPassGate.forFiles(other))
    }

    @Test fun forFilesReturnsNullOnMalformed() {
        // 缺字段、坏数字、词数不符、空文件、只有注释：均不半载。
        val badField = tempDir().also { File(it, "word-lm.txt").writeText("1\t你\n") }
        assertNull(SecondPassGate.forFiles(badField))
        val badNumber = tempDir().also { File(it, "word-lm.txt").writeText("1\t你\txx\n") }
        assertNull(SecondPassGate.forFiles(badNumber))
        val badCount = tempDir().also { File(it, "word-lm.txt").writeText("2\t你\t-1.0\n") }
        assertNull(SecondPassGate.forFiles(badCount))
        val empty = tempDir().also { File(it, "word-lm.txt").writeText("") }
        assertNull(SecondPassGate.forFiles(empty))
        val comments = tempDir().also { File(it, "word-lm.txt").writeText("# only\n\n") }
        assertNull(SecondPassGate.forFiles(comments))
    }

    @Test fun forFilesLoadsWordModelAndGates() {
        val dir = tempDir().also { File(it, "word-lm.txt").writeText(wordLmText()) }
        val gate = SecondPassGate.forFiles(dir)
        assertNotNull(gate)
        // 第二遍把“世”改成未登录的“是”：否决，换回第一遍。
        assertEquals("你好世界", gate!!.merge("你好世界", "你好是界"))
        // 第二遍把“南崩”改成成词的“难绷”：接受。
        assertEquals("我觉得难绷", gate.merge("我觉得南崩", "我觉得难绷"))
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

    // 引擎工厂：8 编目模型各有分支

    private fun built(id: String, dir: File, language: AsrLanguage? = null): EngineConfig? =
        OfflineAsrEngineFactory.build(entry(id), dir, language)

    @Test fun factoryBuildsTransducerOnline() {
        val dir = tempDir().also { installTransducer(it) }
        val online = built("zipformer-zh-14m", dir) as EngineConfig.Online
        val model = online.config.modelConfig
        assertEquals("greedy_search", online.config.decodingMethod)
        assertTrue(model.transducer!!.encoder.endsWith("encoder.int8.onnx"))
        assertTrue(model.transducer.decoder.endsWith("decoder.onnx"))
        assertTrue(model.transducer.joiner.endsWith("joiner.int8.onnx"))
        assertTrue(model.tokens.endsWith("tokens.txt"))
        // 未启用家族为空配置（模型路径为空），不是 null。
        assertTrue(model.paraformer.encoder.isEmpty() && model.paraformer.decoder.isEmpty())
    }

    @Test fun factoryBuildsStreamingParaformerOnline() {
        val dir = tempDir().also { installParaformerStreaming(it) }
        val online = built("paraformer-streaming-zh-en", dir) as EngineConfig.Online
        val model = online.config.modelConfig
        assertTrue(model.paraformer!!.encoder.endsWith("encoder.int8.onnx"))
        assertTrue(model.paraformer.decoder.endsWith("decoder.int8.onnx"))
        assertTrue(model.tokens.endsWith("tokens.txt"))
        assertTrue(
            model.transducer.encoder.isEmpty() &&
                model.transducer.decoder.isEmpty() &&
                model.transducer.joiner.isEmpty(),
        )
    }

    @Test fun factoryBuildsSenseVoiceOffline() {
        val dir = tempDir().also { installSenseVoice(it) }
        val offline = built("sensevoice-small", dir) as EngineConfig.Offline
        val model = offline.config.modelConfig
        assertEquals("greedy_search", offline.config.decodingMethod)
        assertTrue(model.senseVoice!!.model.endsWith("model.int8.onnx"))
        assertEquals("auto", model.senseVoice.language)
        assertTrue(model.senseVoice.useInverseTextNormalization)
        assertTrue(model.tokens.endsWith("tokens.txt"))
        // 指定语种时传该语种。
        val zh = built("sensevoice-small", dir, AsrLanguage.CHINESE) as EngineConfig.Offline
        assertEquals("zh", zh.config.modelConfig.senseVoice!!.language)
    }

    @Test fun factoryBuildsOfflineParaformer() {
        val dir = tempDir().also { installParaformerOffline(it) }
        val offline = built("paraformer-zh-small", dir) as EngineConfig.Offline
        assertTrue(offline.config.modelConfig.paraformer!!.model.endsWith("model.int8.onnx"))
        assertTrue(offline.config.modelConfig.tokens.endsWith("tokens.txt"))
    }

    @Test fun factoryBuildsFireRedCtcOffline() {
        val dir = tempDir().also { installFireRed(it) }
        val offline = built("firered2-ctc-zh-en", dir) as EngineConfig.Offline
        assertTrue(offline.config.modelConfig.fireRedAsrCtc!!.model.endsWith("model.int8.onnx"))
        assertTrue(offline.config.modelConfig.tokens.endsWith("tokens.txt"))
    }

    @Test fun factoryBuildsFunAsrNanoOffline() {
        val dir = tempDir().also { installFunAsr(it) }
        val offline = built("funasr-nano", dir) as EngineConfig.Offline
        val model = offline.config.modelConfig
        assertTrue(model.funasrNano!!.encoderAdaptor.endsWith("encoder_adaptor.int8.onnx"))
        assertTrue(model.funasrNano.embedding.endsWith("embedding.int8.onnx"))
        assertTrue(model.funasrNano.llm.endsWith("llm.int8.onnx"))
        assertTrue(model.funasrNano.tokenizer.endsWith("Qwen3-0.6B"))
        assertEquals("", model.funasrNano.language)
        assertTrue(model.funasrNano.itn)
        assertEquals("", model.tokens)
    }

    @Test fun factoryBuildsQwen3AsrOffline() {
        val dir = tempDir().also { installQwen3(it) }
        val offline = built("qwen3-asr-0-6b", dir) as EngineConfig.Offline
        val model = offline.config.modelConfig
        assertTrue(model.qwen3Asr!!.convFrontend.endsWith("conv_frontend.onnx"))
        assertTrue(model.qwen3Asr.encoder.endsWith("encoder.int8.onnx"))
        assertTrue(model.qwen3Asr.decoder.endsWith("decoder.int8.onnx"))
        assertTrue(model.qwen3Asr.tokenizer.endsWith("tokenizer"))
        assertEquals("", model.tokens)
    }

    @Test fun factoryIsOfflineModelMatchesBuild() {
        assertFalse(OfflineAsrEngineFactory.isOfflineModel(entry("zipformer-bilingual")))
        assertFalse(OfflineAsrEngineFactory.isOfflineModel(entry("paraformer-streaming-zh-en")))
        assertTrue(OfflineAsrEngineFactory.isOfflineModel(entry("paraformer-zh-small")))
        assertTrue(OfflineAsrEngineFactory.isOfflineModel(entry("sensevoice-small")))
        assertTrue(OfflineAsrEngineFactory.isOfflineModel(entry("firered2-ctc-zh-en")))
        assertTrue(OfflineAsrEngineFactory.isOfflineModel(entry("funasr-nano")))
        assertTrue(OfflineAsrEngineFactory.isOfflineModel(entry("qwen3-asr-0-6b")))
    }

    @Test fun factoryReturnsNullWhenIncomplete() {
        // SenseVoice 缺词表。
        val noTokens = tempDir().also {
            it.mkdirs()
            File(it, "model.int8.onnx").writeBytes(byteArrayOf(1))
        }
        assertNull(built("sensevoice-small", noTokens))
        // FunASR 缺分词目录。
        val noTokenizer = tempDir().also {
            it.mkdirs()
            File(it, "encoder_adaptor.int8.onnx").writeBytes(byteArrayOf(1))
            File(it, "embedding.int8.onnx").writeBytes(byteArrayOf(1))
            File(it, "llm.int8.onnx").writeBytes(byteArrayOf(1))
        }
        assertNull(built("funasr-nano", noTokenizer))
        // 空目录。
        assertNull(built("qwen3-asr-0-6b", tempDir()))
    }
}
