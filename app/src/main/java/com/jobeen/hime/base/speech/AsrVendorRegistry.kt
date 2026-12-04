// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * D03 ASR 供应商矩阵（纯数据登记 + 可用性判定，不触网络、不加载引擎）：
 * 21 项登记完整（云端 14 + 本地 7），每项一个插件预设／本地模型预设。
 *
 * 接入现状（只认 Hime 自有实现，不搬对方标签）：
 * - 已接 6 项云端：经内置云插件走既有插件链路（见 BuiltinPlugins）——
 *   volc→builtin.doubao、dashscope→builtin.nls／builtin.qwen、
 *   tencent→builtin.tencent、openai→builtin.openai、
 *   siliconflow→builtin.siliconflow。内置插件为 WebSocket 流式实现，
 *   故这 6 项记 FILE + STREAMING 能力；其余云端项能力未知，
 *   在接通前一律不写能力，不冒充可用。
 * - 本地 7 项：只记 LOCAL 种类与模型 id，不记流式／文件能力——
 *   Hime 内无对应引擎，见 AsrLocalModelCatalog（下载源未核对，
 *   一律不可下载）。
 * - Hime 自有离线引擎（zipformer 流式）不在 21 项内，仍走既有
 *   本地行（voiceProviderRows 的 local 行），不进本表、不混进计数。
 *
 * 可用性口径（availability）：AVAILABLE 只表示“插件已装且密钥齐全”
 * 或“本地模型已就绪”，不等同“真机逐家识别已跑通”——逐供应商
 * 真机识别待全部施工完成后的统一验证，在此之前不得把 PREVIEW
 * 提升为 READY。
 *
 * 供应商 id 与展示名只出现在本配置层：Hime 侧路由／选择一律用
 * id，不用品牌名作类名；aliases 只收历史兼容 id（大小写不敏感），
 * 未知 id 返回 null，不静默回落到任一供应商。
 */
enum class AsrVendorKind { CLOUD, LOCAL }

enum class AsrVendorAvailability {
    AVAILABLE,
    NEEDS_KEY,
    NOT_CONNECTED,
    MODEL_NOT_DOWNLOADED,
}

enum class AsrVendorCapability { FILE, STREAMING, LOCAL }

data class AsrVendorDescriptor(
    val id: String,
    val aliases: Set<String> = emptySet(),
    val label: String,
    val kind: AsrVendorKind,
    val order: Int,
    /** 云端项：能接通本供应商的内置插件 id（空＝Hime 未接）；本地项为空。 */
    val pluginIds: List<String> = emptyList(),
    /** 本地项：本地模型 id；云端项为空。 */
    val localModelId: String? = null,
    /** 只记 Hime 自有实现已证明的能力；未接供应商为空集，不写能力。 */
    val capabilities: Set<AsrVendorCapability> = emptySet(),
) {
    val allIds: Set<String> get() = setOf(id) + aliases
}

data class AsrVendorRow(
    val id: String,
    val label: String,
    val kind: AsrVendorKind,
    val availability: AsrVendorAvailability,
    val order: Int,
)

object AsrVendorRegistry {
    private val streamingFile: Set<AsrVendorCapability> =
        setOf(AsrVendorCapability.FILE, AsrVendorCapability.STREAMING)
    private val localOnly: Set<AsrVendorCapability> = setOf(AsrVendorCapability.LOCAL)

    val descriptors: List<AsrVendorDescriptor> = listOf(
        AsrVendorDescriptor(
            id = "siliconflow", label = "SiliconFlow", kind = AsrVendorKind.CLOUD, order = 0,
            pluginIds = listOf("builtin.siliconflow"), capabilities = streamingFile,
        ),
        AsrVendorDescriptor(
            id = "volc", label = "豆包", kind = AsrVendorKind.CLOUD, order = 1,
            pluginIds = listOf("builtin.doubao"), capabilities = streamingFile,
        ),
        AsrVendorDescriptor(
            id = "elevenlabs", label = "ElevenLabs", kind = AsrVendorKind.CLOUD, order = 2,
        ),
        AsrVendorDescriptor(
            id = "openai", label = "OpenAI", kind = AsrVendorKind.CLOUD, order = 3,
            pluginIds = listOf("builtin.openai"), capabilities = streamingFile,
        ),
        AsrVendorDescriptor(
            id = "openrouter", aliases = setOf("open_router"), label = "OpenRouter",
            kind = AsrVendorKind.CLOUD, order = 4,
        ),
        AsrVendorDescriptor(
            id = "dashscope", label = "阿里云", kind = AsrVendorKind.CLOUD, order = 5,
            // 阿里云语音两端同属一个供应商：NLS 与通义千问 ASR 均走阿里云
            // 语音端点，任一插件已装且密钥齐全即算接通。
            pluginIds = listOf("builtin.nls", "builtin.qwen"), capabilities = streamingFile,
        ),
        AsrVendorDescriptor(
            id = "deepseek", label = "DeepSeek", kind = AsrVendorKind.CLOUD, order = 6,
        ),
        AsrVendorDescriptor(
            id = "gemini", label = "Gemini", kind = AsrVendorKind.CLOUD, order = 7,
        ),
        AsrVendorDescriptor(
            id = "mimo", aliases = setOf("mimo_asr"), label = "MiMo",
            kind = AsrVendorKind.CLOUD, order = 8,
        ),
        AsrVendorDescriptor(
            id = "tencent", label = "腾讯", kind = AsrVendorKind.CLOUD, order = 9,
            pluginIds = listOf("builtin.tencent"), capabilities = streamingFile,
        ),
        AsrVendorDescriptor(
            id = "soniox", label = "Soniox", kind = AsrVendorKind.CLOUD, order = 10,
        ),
        AsrVendorDescriptor(
            id = "stepaudio", aliases = setOf("step_audio", "stepfun"), label = "StepAudio",
            kind = AsrVendorKind.CLOUD, order = 11,
        ),
        AsrVendorDescriptor(
            id = "zhipu", label = "智谱", kind = AsrVendorKind.CLOUD, order = 12,
        ),
        AsrVendorDescriptor(
            id = "cohere", label = "Cohere", kind = AsrVendorKind.CLOUD, order = 13,
        ),
        AsrVendorDescriptor(
            id = "sensevoice", label = "SenseVoice", kind = AsrVendorKind.LOCAL, order = 14,
            // 本地 7 项只存 vendorId → localModelId 映射（见 AsrLocalModelCatalog），
            // 不另存模型条目；模型事实唯一事实源是 OfflineAsrModelCatalog。
            localModelId = "sensevoice", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "funasr_nano", aliases = setOf("funasr"), label = "FunASR Nano",
            kind = AsrVendorKind.LOCAL, order = 15,
            localModelId = "funasr_nano", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "qwen3_asr", aliases = setOf("qwen_asr", "qwen3asr"), label = "Qwen3-ASR",
            kind = AsrVendorKind.LOCAL, order = 16,
            localModelId = "qwen3_asr", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "parakeet", aliases = setOf("nemo_parakeet"), label = "Parakeet",
            kind = AsrVendorKind.LOCAL, order = 17,
            localModelId = "parakeet", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "giga_am", aliases = setOf("gigaam"), label = "GigaAm",
            kind = AsrVendorKind.LOCAL, order = 18,
            localModelId = "giga_am", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "firered_asr", aliases = setOf("telespeech"), label = "FireRedASR",
            kind = AsrVendorKind.LOCAL, order = 19,
            localModelId = "firered_asr", capabilities = localOnly,
        ),
        AsrVendorDescriptor(
            id = "x_asr", aliases = setOf("x-asr", "paraformer"), label = "X-ASR",
            kind = AsrVendorKind.LOCAL, order = 20,
            localModelId = "x_asr", capabilities = localOnly,
        ),
    )

    private val descriptorById: Map<String, AsrVendorDescriptor> =
        descriptors.flatMap { d -> d.allIds.map { it.lowercase() to d } }.toMap()

    fun ordered(): List<AsrVendorDescriptor> = descriptors.sortedBy { it.order }

    fun cloudVendors(): List<AsrVendorDescriptor> =
        ordered().filter { it.kind == AsrVendorKind.CLOUD }

    fun localVendors(): List<AsrVendorDescriptor> =
        ordered().filter { it.kind == AsrVendorKind.LOCAL }

    /** id／历史兼容 id 查表（大小写不敏感）；未知返回 null，不回落。 */
    fun findById(id: String?): AsrVendorDescriptor? =
        id?.lowercase()?.let { descriptorById[it] }

    /**
     * 单项可用性（纯函数）：
     * - 云端：无映射插件已装 → NOT_CONNECTED；有已装且至少一个密钥齐全 →
     *   AVAILABLE；已装的映射插件全缺密钥 → NEEDS_KEY。
     * - 本地：模型 id 在 [readyLocalModelIds] 内 → AVAILABLE，否则
     *   MODEL_NOT_DOWNLOADED（下载源未核对前调用方应传空集）。
     */
    fun availability(
        descriptor: AsrVendorDescriptor,
        installedPluginIds: Set<String>,
        secretsMissingPluginIds: Set<String>,
        readyLocalModelIds: Set<String>,
    ): AsrVendorAvailability = when (descriptor.kind) {
        AsrVendorKind.CLOUD -> {
            val installed = descriptor.pluginIds.filter { it in installedPluginIds }
            when {
                installed.isEmpty() -> AsrVendorAvailability.NOT_CONNECTED
                installed.any { it !in secretsMissingPluginIds } ->
                    AsrVendorAvailability.AVAILABLE
                else -> AsrVendorAvailability.NEEDS_KEY
            }
        }
        AsrVendorKind.LOCAL -> {
            val modelId = descriptor.localModelId
            if (modelId != null && modelId in readyLocalModelIds) {
                AsrVendorAvailability.AVAILABLE
            } else {
                AsrVendorAvailability.MODEL_NOT_DOWNLOADED
            }
        }
    }

    /** 全部 21 项的行（含可用性），按 order 排序，供设置页矩阵取数。 */
    fun vendorRows(
        installedPluginIds: Set<String>,
        secretsMissingPluginIds: Set<String>,
        readyLocalModelIds: Set<String>,
    ): List<AsrVendorRow> = ordered().map { d ->
        AsrVendorRow(
            id = d.id,
            label = d.label,
            kind = d.kind,
            availability = availability(d, installedPluginIds, secretsMissingPluginIds, readyLocalModelIds),
            order = d.order,
        )
    }

    /** 已接通（AVAILABLE）的供应商 id 集合。 */
    fun connectedVendorIds(
        installedPluginIds: Set<String>,
        secretsMissingPluginIds: Set<String>,
        readyLocalModelIds: Set<String>,
    ): Set<String> = vendorRows(installedPluginIds, secretsMissingPluginIds, readyLocalModelIds)
        .filter { it.availability == AsrVendorAvailability.AVAILABLE }
        .map { it.id }
        .toSet()

    /** 未接通的供应商行（NOT_CONNECTED／MODEL_NOT_DOWNLOADED）：设置页
     * 以“未接入”展示，不可点选、不冒充可用。 */
    fun unconnectedRows(
        installedPluginIds: Set<String>,
        secretsMissingPluginIds: Set<String>,
        readyLocalModelIds: Set<String>,
    ): List<AsrVendorRow> = vendorRows(installedPluginIds, secretsMissingPluginIds, readyLocalModelIds)
        .filter {
            it.availability == AsrVendorAvailability.NOT_CONNECTED ||
                it.availability == AsrVendorAvailability.MODEL_NOT_DOWNLOADED
        }
}
