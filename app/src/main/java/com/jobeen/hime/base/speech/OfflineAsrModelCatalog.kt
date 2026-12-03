// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 离线 ASR 模型编目（纯数据，不触网络、不下载、不写盘）。
 *
 * 参照一站编目（8 模型）：条目只记录模型事实——架构、是否真流式、
 * 体积、内存占用、最低内存档、是否默认推荐、官方发布包地址
 * （k2-fsa/sherpa-onnx `asr-models` 发布下的 tar.bz2 资产）。
 * 编目本身不承诺可下载：某模型能否下载由
 * [AsrModelManager.download] 按“发布包布局已核对 + 发布摘要可得”
 * 逐项判定，未核对的架构一律不下载、不虚构文件布局（见
 * [CatalogModelFiles]）。8 个编目模型的布局均已核对。
 *
 * SLM（本地小语言模型）不在本编目内，那是 F12 的范围。
 */
enum class AsrModelArch {
    /** 流式 transducer（encoder/decoder/joiner + tokens.txt）。 */
    TRANSDUCER,

    /** 离线 Paraformer（encoder/decoder + tokens.txt，无 joiner）。 */
    PARAFORMER,

    /** 离线 SenseVoice（单个 model.onnx + tokens.txt）。 */
    SENSEVOICE,

    /** FireRedASR CTC：tokens.txt + model.int8.onnx（单文件模型）。 */
    FIRE_RED_CTC,

    /** FunASR Nano：三件 onnx + Qwen3-0.6B 分词目录，无 tokens.txt。 */
    FUNASR_NANO,

    /** Qwen3-ASR：conv_frontend/encoder/decoder + tokenizer 分词目录，无 tokens.txt。 */
    QWEN3_ASR,
}

enum class AsrTierGroup {
    /** 轻量快速档（低内存机可用）。 */
    COMPACT_FAST,

    /** 大而准档（8GB 偏紧，12GB+ 才推荐）。 */
    LARGE_ACCURATE,
}

/** 设备内存档（总内存分档，与编目 minRamMb 对照）。 */
enum class AsrRamTier(val label: String, val minTotalRamMb: Long) {
    LOW_6GB("4–6GB 档", 0L),
    MID_8GB("8GB 档", 7200L),
    HIGH_12GB_PLUS("12GB+ 档", 10500L),
}

enum class AsrRamCompatibility {
    RECOMMENDED,
    TIGHT,
    RISK_INSUFFICIENT,
}

data class OfflineAsrModelEntry(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val arch: AsrModelArch,
    val streaming: Boolean,
    val sizeBytes: Long,
    val approxRamMb: Int,
    val minRamMb: Int,
    val tier: AsrTierGroup,
    val isDefaultRecommended: Boolean = false,
    /** sherpa-onnx `asr-models` 发布包直链（tar.bz2）。 */
    val downloadUrl: String,
    /** 发布包资产名（downloadUrl 末段）。 */
    val archiveName: String,
    /** 识别语言：zh/en/ja/yue/ko 的子集（空＝未标注）。 */
    val languages: Set<String> = emptySet(),
)

object OfflineAsrModelCatalog {
    const val SHERPA_ASR_RELEASE_BASE_URL: String =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"

    val MODELS: List<OfflineAsrModelEntry> = listOf(
        OfflineAsrModelEntry(
            id = "zipformer-zh-14m",
            displayName = "极致迷你流式（Zipformer 14M）",
            subtitle = "体积最小、几乎零内存压力；纯中文真逐字流式，适合 4GB 老机",
            arch = AsrModelArch.TRANSDUCER,
            streaming = true,
            sizeBytes = 54_316_000L,
            approxRamMb = 120,
            minRamMb = 0,
            tier = AsrTierGroup.COMPACT_FAST,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23-mobile.tar.bz2",
            archiveName = "sherpa-onnx-streaming-zipformer-zh-14M-2023-02-23-mobile.tar.bz2",
            languages = setOf("zh"),
        ),
        OfflineAsrModelEntry(
            id = "paraformer-zh-small",
            displayName = "超轻中文（Paraformer Small）",
            subtitle = "单文件约 78MB、中文准流式转写稳健，4–6GB 机型极低负担",
            arch = AsrModelArch.PARAFORMER,
            streaming = false,
            sizeBytes = 77_909_000L,
            approxRamMb = 220,
            minRamMb = 0,
            tier = AsrTierGroup.COMPACT_FAST,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
            archiveName = "sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2",
            languages = setOf("zh"),
        ),
        OfflineAsrModelEntry(
            id = "zipformer-bilingual",
            displayName = "双语流式热词版（Zipformer 中英）",
            subtitle = "中英双语真流式模型，边说边出字",
            arch = AsrModelArch.TRANSDUCER,
            streaming = true,
            sizeBytes = 346_974_000L,
            approxRamMb = 360,
            minRamMb = 0,
            tier = AsrTierGroup.COMPACT_FAST,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-streaming-zipformer-bilingual-zh-en-2023-02-20-mobile.tar.bz2",
            archiveName = "sherpa-onnx-streaming-zipformer-bilingual-zh-en-2023-02-20-mobile.tar.bz2",
            languages = setOf("zh", "en"),
        ),
        OfflineAsrModelEntry(
            id = "sensevoice-small",
            displayName = "默认均衡推荐（SenseVoice Small）",
            subtitle = "6GB/8GB 默认推荐：非自回归极速，支持中/粤/英/日/韩多语与自动标点",
            arch = AsrModelArch.SENSEVOICE,
            streaming = false,
            sizeBytes = 163_002_883L,
            approxRamMb = 420,
            minRamMb = 0,
            tier = AsrTierGroup.COMPACT_FAST,
            isDefaultRecommended = true,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            archiveName = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            languages = setOf("zh", "yue", "en", "ja", "ko"),
        ),
        OfflineAsrModelEntry(
            id = "paraformer-streaming-zh-en",
            displayName = "双语流式（Paraformer 中英）",
            subtitle = "中英混读真逐字流式体验顺滑（官方完整流式包，含中英双语权重）",
            arch = AsrModelArch.PARAFORMER,
            streaming = true,
            sizeBytes = 1_047_318_000L,
            approxRamMb = 450,
            minRamMb = 0,
            tier = AsrTierGroup.COMPACT_FAST,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-streaming-paraformer-bilingual-zh-en.tar.bz2",
            archiveName = "sherpa-onnx-streaming-paraformer-bilingual-zh-en.tar.bz2",
            languages = setOf("zh", "en"),
        ),
        OfflineAsrModelEntry(
            id = "firered2-ctc-zh-en",
            displayName = "方言口音增强（FireRedASR2-CTC）",
            subtitle = "非自回归 CTC 架构，中英与方言口音识别强，适合 8GB+ 机型",
            arch = AsrModelArch.FIRE_RED_CTC,
            streaming = false,
            sizeBytes = 520_513_000L,
            approxRamMb = 700,
            minRamMb = 7200,
            tier = AsrTierGroup.LARGE_ACCURATE,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25.tar.bz2",
            archiveName = "sherpa-onnx-fire-red-asr2-ctc-zh_en-int8-2026-02-25.tar.bz2",
            languages = setOf("zh", "en"),
        ),
        OfflineAsrModelEntry(
            id = "funasr-nano",
            displayName = "精准多方言大模型（FunASR Nano）",
            subtitle = "12GB+ 旗舰推荐（8GB 偏紧）：覆盖 7 大方言组与 26 种口音及上下文标点",
            arch = AsrModelArch.FUNASR_NANO,
            streaming = false,
            sizeBytes = 841_692_000L,
            approxRamMb = 1250,
            minRamMb = 7200,
            tier = AsrTierGroup.LARGE_ACCURATE,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-funasr-nano-int8-2025-12-30.tar.bz2",
            archiveName = "sherpa-onnx-funasr-nano-int8-2025-12-30.tar.bz2",
            languages = setOf("zh", "en"),
        ),
        OfflineAsrModelEntry(
            id = "qwen3-asr-0-6b",
            displayName = "千问语音大模型（Qwen3-ASR-0.6B）",
            subtitle = "复杂长句与中英混读语义理解强，仅推荐 12GB+ 旗舰机尝鲜",
            arch = AsrModelArch.QWEN3_ASR,
            streaming = false,
            sizeBytes = 878_706_000L,
            approxRamMb = 1400,
            minRamMb = 10500,
            tier = AsrTierGroup.LARGE_ACCURATE,
            downloadUrl = "$SHERPA_ASR_RELEASE_BASE_URL/sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2",
            archiveName = "sherpa-onnx-qwen3-asr-0.6B-int8-2026-03-25.tar.bz2",
            languages = setOf("zh", "en"),
        ),
    )

    fun modelById(id: String): OfflineAsrModelEntry? = MODELS.firstOrNull { it.id == id }

    fun ramTierFromTotalMb(totalRamMb: Long): AsrRamTier = when {
        totalRamMb >= AsrRamTier.HIGH_12GB_PLUS.minTotalRamMb -> AsrRamTier.HIGH_12GB_PLUS
        totalRamMb >= AsrRamTier.MID_8GB.minTotalRamMb -> AsrRamTier.MID_8GB
        else -> AsrRamTier.LOW_6GB
    }

    fun compatibilityFor(model: OfflineAsrModelEntry, ramTier: AsrRamTier): AsrRamCompatibility {
        if (ramTier.minTotalRamMb < model.minRamMb.toLong()) return AsrRamCompatibility.RISK_INSUFFICIENT
        if (ramTier == AsrRamTier.MID_8GB && model.tier == AsrTierGroup.LARGE_ACCURATE) {
            return AsrRamCompatibility.TIGHT
        }
        return AsrRamCompatibility.RECOMMENDED
    }
}
