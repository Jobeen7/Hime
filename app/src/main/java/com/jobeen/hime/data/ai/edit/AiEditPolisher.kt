// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import com.jobeen.hime.data.ai.AiChatClient
import com.jobeen.hime.data.ai.AiChatMessage
import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.ai.AiStreamEvent
import com.jobeen.hime.data.ai.OkHttpAiChatClient
import kotlinx.coroutines.CancellationException

/**
 * 识别结果的 LLM 润色执行器（D06）：只走现有 AI 客户端
 * （data/ai 的 [AiChatClient]），不另起联网通道、不新增依赖。
 *
 * 服务商／模型解析与 [com.jobeen.hime.data.ai.AiInstructionRunner]
 * 同口径：指令无绑定服务商时取默认服务商、默认模型取服务商的
 * defaultModelId、否则取该服务商首个启用模型；解析不到时返回
 * [AiEditPolishResult.Unavailable] 且**不发任何请求**（未配端点不联网）。
 */
sealed interface AiEditPolishResult {
    /** 润色成功：[text] 为润色后文本，[elapsedMs] 为请求耗时。 */
    data class Success(val text: String, val elapsedMs: Long) : AiEditPolishResult

    /** 请求发出后失败：[code] 为 AiStreamEvent.Error 的 code（见 AiChatClient）。 */
    data class Failed(val code: String) : AiEditPolishResult

    /** 未配好就别发请求：`no_provider`（无默认服务商）／`no_model`（服务商无可用模型）。 */
    data class Unavailable(val reason: String) : AiEditPolishResult
}

class AiEditPolisher(
    private val source: AiDataSource,
    private val client: AiChatClient = OkHttpAiChatClient(),
) {
    /**
     * 用 [preset] 润色 [text]：流式事件收集成整段文本返回。
     * 选“跳过润色”时不发请求，直接回原文（[AiEditPolishResult.Success]，
     * elapsedMs=0）；空文本直接报 [AiEditPolishResult.Failed]`empty_input`。
     */
    suspend fun polish(
        preset: AiEditPromptPreset,
        text: String,
        resolution: PolishPresetResolution = PolishPresetResolution.Preset(preset),
    ): AiEditPolishResult {
        if (resolution is PolishPresetResolution.SkipPolish) {
            return AiEditPolishResult.Success(text, 0L)
        }
        if (text.isBlank()) return AiEditPolishResult.Failed("empty_input")
        return runChat(buildPolishMessages(preset, text), text.length)
    }

    /**
     * 按语音指令编辑文本：
     * [instruction] 是语音识别出的“怎么改”（如“改正式一点”），
     * [original] 是待改的目标文本。指令拼进 user 消息、原文附后，模型
     * 只输出编辑后的文本。
     */
    suspend fun polishInstruction(original: String, instruction: String): AiEditPolishResult {
        if (original.isBlank()) return AiEditPolishResult.Failed("empty_input")
        if (instruction.isBlank()) return AiEditPolishResult.Failed("empty_instruction")
        val messages = listOf(
            AiChatMessage(
                "system",
                "你是一个中文文本编辑助手。按用户指令编辑下面的原文，只输出编辑后的文本本身，" +
                    "不要解释、不要加引号或 markdown 包裹、不要补写原文没有的内容。",
            ),
            AiChatMessage("user", "指令：$instruction\n原文：\n$original"),
        )
        return runChat(messages, original.length)
    }

    /** 服务商／模型解析＋流式收集的共用路径（未配好时不发请求）。 */
    private suspend fun runChat(
        messages: List<AiChatMessage>,
        inputChars: Int,
    ): AiEditPolishResult {
        // 已停用的默认服务商不发请求（停用即撤销该端点的使用）。
        val provider = source.getDefaultProvider()?.takeIf { it.isEnabled }
            ?: return AiEditPolishResult.Unavailable("no_provider")
        val modelId = provider.defaultModelId
            ?.let { source.getModelById(it)?.takeIf { m -> m.isEnabled }?.modelID }
            ?: source.getModelsByProviderId(provider.id).firstOrNull { it.isEnabled }?.modelID
            ?: return AiEditPolishResult.Unavailable("no_model")
        val startedMs = System.currentTimeMillis()
        // 输出长度上限：与输入成比例封顶，流式累积时即判定，
        // 超限立即停收（取消流），不把兆级文本攒完再丢。
        val maxOutputChars = maxOf(MIN_MAX_OUTPUT_CHARS, inputChars * 4)
        val out = StringBuilder()
        try {
            client.stream(provider, modelId, messages).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> {
                        out.append(event.text)
                        if (out.length > maxOutputChars) {
                            throw OutputTooLongException()
                        }
                    }
                    is AiStreamEvent.Error ->
                        throw StreamFailedException(event.code.ifBlank { "network" })
                    else -> Unit
                }
            }
        } catch (e: OutputTooLongException) {
            return AiEditPolishResult.Failed("response_limit")
        } catch (e: StreamFailedException) {
            return AiEditPolishResult.Failed(e.code)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return AiEditPolishResult.Failed("network")
        }
        val polished = out.toString().trim()
        if (polished.isBlank()) return AiEditPolishResult.Failed("empty_result")
        return AiEditPolishResult.Success(polished, System.currentTimeMillis() - startedMs)
    }

    private class OutputTooLongException : Exception()
    private class StreamFailedException(val code: String) : Exception()

    private companion object {
        /** 润色输出的最小长度上限（与输入长度 4 倍取大者）。 */
        const val MIN_MAX_OUTPUT_CHARS = 8192
    }
}
