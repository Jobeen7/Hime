// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import com.jobeen.hime.data.ai.AiChatMessage
import kotlinx.serialization.Serializable

/**
 * AI 编辑面板的润色提示词（D06，移植对象见 来源仓-F 的 PromptPreset／
 * PromptSelectionModels：预设＋“跳过润色”候选；Hime 原生命名）。
 *
 * 润色不另起联网通道：提示词只拼成 [AiChatMessage] 交现有
 * [AiEditPolisher]（底层是 data/ai 的 AiChatClient）发送；未配端点
 * 时不联网（见 [AiEditPolisher] 的 Unavailable）。
 */
@Serializable
data class AiEditPromptPreset(
    val id: String,
    val title: String,
    val content: String,
    /** 内置预设不可删，用户自定义预设为 false。 */
    val builtin: Boolean = false,
)

/** “跳过润色”候选 id（来源仓-F 的 `candidate.skip_polish` 同义，Hime 原生命名）。 */
const val SKIP_POLISH_ID = "skip_polish"

/** 内置润色预设 id 前缀。 */
private const val BUILTIN_PREFIX = "builtin."

/** 默认润色预设：校对润色。 */
const val DEFAULT_POLISH_PRESET_ID = "${BUILTIN_PREFIX}proofread"

/** 内置润色预设（4 个）：校对润色／精简／正式／口语。 */
val BUILTIN_POLISH_PRESETS: List<AiEditPromptPreset> = listOf(
    AiEditPromptPreset(
        id = DEFAULT_POLISH_PRESET_ID,
        title = "校对润色",
        content = "你是中文校对助手。只输出润色后的文本，不要解释、不要加引号、不要补写内容。" +
            "修正语音识别的错字、漏字和不通顺处，保留原意、语气和口语节奏，不要扩写。" +
            "原文如下：\n{{input}}",
        builtin = true,
    ),
    AiEditPromptPreset(
        id = "${BUILTIN_PREFIX}concise",
        title = "精简",
        content = "你是中文编辑助手。把下面的文本改得更简洁，删掉重复和赘词，保留全部要点。" +
            "只输出改写后的文本，不要解释、不要加引号。原文如下：\n{{input}}",
        builtin = true,
    ),
    AiEditPromptPreset(
        id = "${BUILTIN_PREFIX}formal",
        title = "正式",
        content = "你是中文编辑助手。把下面的文本改成正式、得体的书面语，保留原意。" +
            "只输出改写后的文本，不要解释、不要加引号。原文如下：\n{{input}}",
        builtin = true,
    ),
    AiEditPromptPreset(
        id = "${BUILTIN_PREFIX}casual",
        title = "口语",
        content = "你是中文编辑助手。把下面的文本改成自然、轻松的口语，保留原意。" +
            "只输出改写后的文本，不要解释、不要加引号。原文如下：\n{{input}}",
        builtin = true,
    ),
)

/**
 * 润色提示词解析结果：要么一个预设，要么“跳过润色”（原文原样回填）。
 */
sealed interface PolishPresetResolution {
    data class Preset(val preset: AiEditPromptPreset) : PolishPresetResolution
    data object SkipPolish : PolishPresetResolution
}

/**
 * 解析用户选中的润色提示词（纯函数，可单测）：
 * 选了跳过 id → [PolishPresetResolution.SkipPolish]；选中 id 命中预设
 * （内置＋自定义）→ 该预设；id 为空／未知 → 默认预设（校对润色）。
 */
fun resolvePolishPreset(
    presets: List<AiEditPromptPreset>,
    selectedId: String?,
): PolishPresetResolution {
    if (selectedId == SKIP_POLISH_ID) return PolishPresetResolution.SkipPolish
    val all = presets.ifEmpty { BUILTIN_POLISH_PRESETS }
    val hit = selectedId?.takeIf { it.isNotBlank() }?.let { id -> all.firstOrNull { it.id == id } }
    val preset = hit ?: all.firstOrNull { it.id == DEFAULT_POLISH_PRESET_ID }
        ?: BUILTIN_POLISH_PRESETS.first()
    return PolishPresetResolution.Preset(preset)
}

/** 润色提示词里的原文占位。 */
const val POLISH_INPUT_PLACEHOLDER = "{{input}}"

/**
 * 把润色提示词拼成 Chat 消息（纯函数，可单测）：system 固定为“只输出
 * 润色后文本”的约束，user 为预设 content 里的 {{input}} 换成原文。
 * 预设 content 为空时退化为只发原文（不编造提示词）。
 */
fun buildPolishMessages(preset: AiEditPromptPreset, text: String): List<AiChatMessage> {
    val system = "你是一个中文文本润色助手。只输出润色后的文本本身，不要解释、" +
        "不要加引号或 markdown 包裹、不要补写原文没有的内容。"
    val user = preset.content.takeIf { it.isNotBlank() }
        ?.replace(POLISH_INPUT_PLACEHOLDER, text)
        ?: text
    return listOf(AiChatMessage("system", system), AiChatMessage("user", user))
}
