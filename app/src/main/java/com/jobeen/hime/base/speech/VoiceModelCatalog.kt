// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 云端语音预设目录（纯数据目录，不触网络）：只记录云端语音
 * 服务商端点与密钥提示。
 * 密钥加密存储由调用方负责：本目录只记录是否需要密钥、端点模板与安全提示；
 * 无密钥时 resolvePreset 返回 null 并提示，不发起网络请求。
 *
 * 离线模型编目不在此：唯一事实源是 [OfflineAsrModelCatalog]
 * （可下载与否由 [AsrModelManager.download] 按“发布包布局已核对
 * + 发布摘要可得”逐项判定）。本目录过去那份离线 MODELS 常量
 * 是它的过时重复（条目 components 与事实不符），已删除，不再
 * 保留两份编目。
 *
 * 云端四项的真实识别由内置云插件执行（见 cloud/BuiltinPlugins），
 * 本目录只做服务商端点/密钥提示与插件页文案取数（presetForPlugin，
 * 被云端插件详情页调用），不发请求。
 */
data class VoicePresetTemplate(
    val id: String,
    val label: String,
    val endpointTemplate: String,
    val keyHint: String,
    val requiresKey: Boolean = true,
)

object VoiceModelCatalog {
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
