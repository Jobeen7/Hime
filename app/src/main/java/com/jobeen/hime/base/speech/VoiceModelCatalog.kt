// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 语音清单扩充（纯数据目录，不触网络）：在既有 sherpa-onnx 架构上
 * 扩展模型清单（SenseVoice / Paraformer 流式切换），并记录云端语音
 * 服务商端点与密钥提示。
 * 密钥加密存储由调用方负责：本目录只记录是否需要密钥、端点模板与安全提示；
 * 无密钥时 resolvePreset 返回 null 并提示，不发起网络请求。
 *
 * 单一可信源声明（2026-11-30 收尾）：唯一真实可下载资产是
 * ModelDownloader 钉死的 sherpa-onnx zipformer（k2-fsa/sherpa-onnx，
 * 见 ModelDownloader GITHUB_OWNER/GITHUB_REPO）；SenseVoice/Paraformer
 * 仅目录条目、无对应资产，绝不虚构下载。本目录不触网络、不下载、不写盘。
 *
 * 云端四项的真实识别由内置云插件执行（见 cloud/BuiltinPlugins），
 * 本目录只做服务商端点/密钥提示与插件页文案取数（presetForPlugin，
 * 被云端插件详情页调用），不发请求。
 */
data class VoiceModelEntry(
    val id: String,
    val label: String,
    val components: List<String>,
    val streaming: Boolean,
    val requiresTokens: Boolean,
)

data class VoicePresetTemplate(
    val id: String,
    val label: String,
    val endpointTemplate: String,
    val keyHint: String,
    val requiresKey: Boolean = true,
)

object VoiceModelCatalog {
    val MODELS: List<VoiceModelEntry> = listOf(
        VoiceModelEntry("zipformer-streaming", "Zipformer 流式（既有）", listOf("encoder", "decoder", "joiner"), true, true),
        VoiceModelEntry("sensevoice", "SenseVoice", listOf("encoder", "decoder", "joiner"), false, true),
        VoiceModelEntry("paraformer-streaming", "Paraformer 流式", listOf("encoder", "decoder", "joiner"), true, true),
    )

    val PRESETS: List<VoicePresetTemplate> = listOf(
        VoicePresetTemplate("qwen", "通义千问语音", "wss://dashscope.aliyuncs.com/api-ws/v1/inference", "DashScope API Key"),
        VoicePresetTemplate("doubao", "豆包语音", "wss://openspeech.bytedance.com/api/v3/sauc/bigmodel_async", "豆包 Access Key"),
        VoicePresetTemplate("openai", "OpenAI 语音", "wss://api.openai.com/v1/realtime", "OpenAI API Key"),
        VoicePresetTemplate("siliconflow", "SiliconFlow 语音", "https://api.siliconflow.cn/v1/audio/transcriptions", "SiliconFlow API Key"),
    )

    /** 内置云插件 id -> 预设（仅展示用；插件页详情文案取数口）。 */
    private val PRESET_BY_PLUGIN_ID = mapOf(
        "builtin.qwen" to "qwen",
        "builtin.doubao" to "doubao",
        "builtin.openai" to "openai",
        "builtin.siliconflow" to "siliconflow",
    )

    fun presetForPlugin(pluginId: String): VoicePresetTemplate? =
        PRESETS.firstOrNull { it.id == PRESET_BY_PLUGIN_ID[pluginId] }

    /**
     * 真实可下载子集：仅 zipformer-streaming 与 ModelDownloader
     * 单一可信源有实物对应；其余两项为目录占位，不可下载。
     */
    val DOWNLOADABLE_IDS: Set<String> = setOf("zipformer-streaming")

    fun isDownloadable(id: String): Boolean = id in DOWNLOADABLE_IDS

    fun downloadableModels(): List<VoiceModelEntry> = MODELS.filter { isDownloadable(it.id) }

    fun modelById(id: String): VoiceModelEntry? = MODELS.firstOrNull { it.id == id }

    /** 无密钥返回 null（调用方提示，不请求网络）；有非空密钥才返回预设。 */
    fun resolvePreset(id: String, key: String?): VoicePresetTemplate? {
        val p = PRESETS.firstOrNull { it.id == id } ?: return null
        val k = key?.trim()
        return if (p.requiresKey && (k == null || k.isEmpty())) null else p
    }

    /** SHA-256  hex 校验（空白/大小写不敏感），用于下载后验包。 */
    fun shaMatches(actualHex: String, expectedHex: String): Boolean =
        actualHex.trim().equals(expectedHex.trim(), ignoreCase = true) && expectedHex.trim().matches(Regex("[0-9a-fA-F]{64}"))

    fun safetyHint(): String = "无密钥时只提示，不请求网络；密钥勿明文落盘。"
}
