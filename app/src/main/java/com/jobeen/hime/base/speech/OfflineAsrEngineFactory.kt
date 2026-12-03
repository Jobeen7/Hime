// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineFireRedAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineFunAsrNanoModelConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OfflineQwen3AsrModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineParaformerModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File

/**
 * F11 离线模型引擎分支：按编目条目搭识别器配置（纯函数，不触 native、
 * 不建识别器、不读偏好）。
 *
 * 分支（文件布局见 [CatalogModelFiles.locate]，定位不到即返回 null）：
 * - 流式 transducer：在线识别器 + transducer 三件套。
 * - 流式 paraformer：在线识别器 + paraformer encoder/decoder。
 * - 离线 paraformer：离线识别器 + 单文件模型。
 * - SenseVoice：离线识别器 + 单文件模型，语言未指定时传 `auto`
 *  （模型自判语种，覆盖编目五语）。
 * - FireRed2-CTC：离线识别器 + CTC 单文件模型。
 * - FunASR Nano：离线识别器 + 三件 onnx + 分词目录；语言未指定
 *   时传空串（上游默认值，模型自判语种），不传词表路径。
 * - Qwen3-ASR：离线识别器 + 前端/编码器/解码器 + 分词目录，
 *   不传词表路径。
 *
 * 只建配置、不建识别器：建识别器调 native（[com.k2fsa.sherpa.onnx.OfflineRecognizer] /
 * [com.k2fsa.sherpa.onnx.OnlineRecognizer]），由服务端在 :speech
 * 进程内做；配置本身可单测（见 F11VoiceListTest）。
 */
sealed interface EngineConfig {
    data class Online(val config: OnlineRecognizerConfig) : EngineConfig
    data class Offline(val config: OfflineRecognizerConfig) : EngineConfig
}

object OfflineAsrEngineFactory {

    /**
     * 按条目搭识别器配置；[dir] 内文件不完整返回 null（调用方回退
     * 到既有单模型，不虚构可用）。[language] 只影响 SenseVoice 与
     * FunASR Nano 的语种参数，null＝自判语种。
     */
    fun build(
        entry: OfflineAsrModelEntry,
        dir: File,
        language: AsrLanguage? = null,
    ): EngineConfig? {
        val files = CatalogModelFiles.locate(dir, entry) ?: return null
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val feat = FeatureConfig(sampleRate = SpeechIpc.SAMPLE_RATE, featureDim = 80)
        return when (entry.arch) {
            AsrModelArch.TRANSDUCER -> {
                val tokens = tokensFile(files) ?: return null
                val encoder = onnx(files, "encoder") ?: return null
                val decoder = onnx(files, "decoder") ?: return null
                val joiner = onnx(files, "joiner") ?: return null
                val modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        joiner = joiner.absolutePath,
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = threads,
                    debug = false,
                    provider = "cpu",
                    modelType = "",
                )
                EngineConfig.Online(
                    OnlineRecognizerConfig(
                        featConfig = feat,
                        modelConfig = modelConfig,
                        decodingMethod = "greedy_search",
                        enableEndpoint = false,
                    ),
                )
            }
            AsrModelArch.PARAFORMER -> {
                val tokens = tokensFile(files) ?: return null
                if (entry.streaming) {
                    val encoder = onnx(files, "encoder") ?: return null
                    val decoder = onnx(files, "decoder") ?: return null
                    val modelConfig = OnlineModelConfig(
                        paraformer = OnlineParaformerModelConfig(
                            encoder = encoder.absolutePath,
                            decoder = decoder.absolutePath,
                        ),
                        tokens = tokens.absolutePath,
                        numThreads = threads,
                        debug = false,
                        provider = "cpu",
                        modelType = "",
                    )
                    EngineConfig.Online(
                        OnlineRecognizerConfig(
                            featConfig = feat,
                            modelConfig = modelConfig,
                            decodingMethod = "greedy_search",
                            enableEndpoint = false,
                        ),
                    )
                } else {
                    val model = onnx(files, "model") ?: return null
                    EngineConfig.Offline(
                        offlineConfig(
                            tokens = tokens.absolutePath,
                            paraformer = OfflineParaformerModelConfig(model = model.absolutePath),
                            threads = threads,
                            feat = feat,
                        ),
                    )
                }
            }
            AsrModelArch.SENSEVOICE -> {
                val tokens = tokensFile(files) ?: return null
                val model = onnx(files, "model") ?: return null
                EngineConfig.Offline(
                    offlineConfig(
                        tokens = tokens.absolutePath,
                        senseVoice = OfflineSenseVoiceModelConfig(
                            model = model.absolutePath,
                            language = language?.id ?: "auto",
                            useInverseTextNormalization = true,
                        ),
                        threads = threads,
                        feat = feat,
                    ),
                )
            }
            AsrModelArch.FIRE_RED_CTC -> {
                val tokens = tokensFile(files) ?: return null
                val model = onnx(files, "model") ?: return null
                EngineConfig.Offline(
                    offlineConfig(
                        tokens = tokens.absolutePath,
                        fireRedAsrCtc = OfflineFireRedAsrCtcModelConfig(model = model.absolutePath),
                        threads = threads,
                        feat = feat,
                    ),
                )
            }
            AsrModelArch.FUNASR_NANO -> {
                val encoderAdaptor = onnx(files, "encoder_adaptor") ?: return null
                val embedding = onnx(files, "embedding") ?: return null
                val llm = onnx(files, "llm") ?: return null
                val tokenizer = files.firstOrNull { it.isDirectory } ?: return null
                EngineConfig.Offline(
                    offlineConfig(
                        tokens = "",
                        funasrNano = OfflineFunAsrNanoModelConfig(
                            encoderAdaptor = encoderAdaptor.absolutePath,
                            llm = llm.absolutePath,
                            embedding = embedding.absolutePath,
                            tokenizer = tokenizer.absolutePath,
                            language = language?.id ?: "",
                            itn = true,
                        ),
                        threads = threads,
                        feat = feat,
                    ),
                )
            }
            AsrModelArch.QWEN3_ASR -> {
                val convFrontend = onnx(files, "conv_frontend") ?: return null
                val encoder = onnx(files, "encoder") ?: return null
                val decoder = onnx(files, "decoder") ?: return null
                val tokenizer = files.firstOrNull { it.isDirectory } ?: return null
                EngineConfig.Offline(
                    offlineConfig(
                        tokens = "",
                        qwen3Asr = OfflineQwen3AsrModelConfig(
                            convFrontend = convFrontend.absolutePath,
                            encoder = encoder.absolutePath,
                            decoder = decoder.absolutePath,
                            tokenizer = tokenizer.absolutePath,
                        ),
                        threads = threads,
                        feat = feat,
                    ),
                )
            }
        }
    }

    /**
     * 编目条目是否走离线识别器（[build] 返回 [EngineConfig.Offline]
     * 的充要条件）：流式 transducer / 流式 paraformer 走在线识别器，
     * 其余离线架构走离线识别器。纯判定、不读文件。
     */
    fun isOfflineModel(entry: OfflineAsrModelEntry): Boolean = when (entry.arch) {
        AsrModelArch.TRANSDUCER -> false
        AsrModelArch.PARAFORMER -> !entry.streaming
        AsrModelArch.SENSEVOICE,
        AsrModelArch.FIRE_RED_CTC,
        AsrModelArch.FUNASR_NANO,
        AsrModelArch.QWEN3_ASR,
        -> true
    }

    /**
     * 离线配置的家族子项是非空的（空配置即未启用该家族，以模型路径
     * 为空判定），故此处默认值取各家族的空配置，不传 null。
     */
    private fun offlineConfig(
        tokens: String,
        threads: Int,
        feat: FeatureConfig,
        paraformer: OfflineParaformerModelConfig = OfflineParaformerModelConfig(),
        senseVoice: OfflineSenseVoiceModelConfig = OfflineSenseVoiceModelConfig(),
        fireRedAsrCtc: OfflineFireRedAsrCtcModelConfig = OfflineFireRedAsrCtcModelConfig(),
        funasrNano: OfflineFunAsrNanoModelConfig = OfflineFunAsrNanoModelConfig(),
        qwen3Asr: OfflineQwen3AsrModelConfig = OfflineQwen3AsrModelConfig(),
    ): OfflineRecognizerConfig = OfflineRecognizerConfig(
        featConfig = feat,
        modelConfig = OfflineModelConfig(
            paraformer = paraformer,
            senseVoice = senseVoice,
            funasrNano = funasrNano,
            qwen3Asr = qwen3Asr,
            fireRedAsrCtc = fireRedAsrCtc,
            tokens = tokens,
            numThreads = threads,
            debug = false,
            provider = "cpu",
            modelType = "",
        ),
        decodingMethod = "greedy_search",
    )

    private fun tokensFile(files: List<File>): File? =
        files.firstOrNull { it.isFile && it.name.equals("tokens.txt", ignoreCase = true) }

    /**
     * 按组件干名找 .onnx 文件：干名须整段吻合（`encoder.int8` 认
     * `encoder`，`encoder_adaptor.int8` 不认），多候选时优先取 int8。
     */
    private fun onnx(files: List<File>, stem: String): File? {
        val candidates = files.filter {
            it.isFile && it.extension.equals("onnx", ignoreCase = true) &&
                (it.nameWithoutExtension == stem ||
                    it.nameWithoutExtension.startsWith("$stem."))
        }
        return candidates.firstOrNull {
            it.nameWithoutExtension.contains("int8", ignoreCase = true)
        } ?: candidates.firstOrNull()
    }
}
