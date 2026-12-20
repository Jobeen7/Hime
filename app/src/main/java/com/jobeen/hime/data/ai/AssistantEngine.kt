// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.merge.Assistant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect

/**
 * F12 助手引擎层：BYOK 云端（连接只认服务商一份）。
 *
 */
enum class EngineKind { BYOK_CLOUD }

/** 引擎调用结果：成功带清洗后正文；失败带稳定错误码（供面板映射文案），不抛异常。 */
sealed interface EngineResult {
    data class Ok(val text: String) : EngineResult
    data class Fail(val code: String, val message: String = "") : EngineResult
}

/** 引擎可用性：调用前先查；不可用时调用方不得发起网络请求。 */
sealed interface EngineAvailability {
    data object Available : EngineAvailability
    data class Unavailable(val code: String, val message: String = "") : EngineAvailability
}

interface AssistantEngine {
    val kind: EngineKind
    suspend fun availability(): EngineAvailability
    suspend fun complete(systemPrompt: String, userText: String): EngineResult
}

/**
 * BYOK 云端引擎：走 Hime 已有的 [AiChatClient]（OpenAI 兼容 SSE）＋
 * [AiDataSource] 的默认服务商／模型（token 经 [AiRepository] 解密）。
 * 未配服务商／模型／token 时 [availability] 即不可用，[complete] 不发请求。
 */
class ByokCloudEngine(
    private val repository: AiDataSource,
    private val client: AiChatClient = OkHttpAiChatClient(),
) : AssistantEngine {
    override val kind: EngineKind = EngineKind.BYOK_CLOUD

    private data class Resolved(val provider: com.jobeen.hime.data.database.AIProvider, val modelId: String)

    /**
     * 一次解析（VA-M2：原 resolve() 与 resolvedProvider() 两遍同款解析
     * 的唯一实现；一次 Room 查询，失败码与成功结果同路返回，
     * [availability] 与 [complete] 共用）。
     */
    private sealed interface ResolveOutcome {
        data class Ok(val resolved: Resolved) : ResolveOutcome
        data class Fail(val code: String, val message: String = "") : ResolveOutcome
    }

    private suspend fun resolveOnce(): ResolveOutcome {
        val provider = repository.getDefaultProvider()
            ?: return ResolveOutcome.Fail("no_provider", "未配置 AI 服务商")
        if (!provider.isEnabled) return ResolveOutcome.Fail("no_provider", "默认服务商未启用")
        if (provider.apiToken.isBlank()) return ResolveOutcome.Fail("missing_token", "请先在服务商设置里填写 API Token")
        val modelId = provider.defaultModelId?.let { repository.getModelById(it)?.modelID }
            ?: repository.getModelsByProviderId(provider.id).firstOrNull { it.isEnabled }?.modelID
            ?: return ResolveOutcome.Fail("no_model", "服务商未配置模型")
        return ResolveOutcome.Ok(Resolved(provider, modelId))
    }

    override suspend fun availability(): EngineAvailability {
        return when (val outcome = resolveOnce()) {
            is ResolveOutcome.Ok -> EngineAvailability.Available
            is ResolveOutcome.Fail -> EngineAvailability.Unavailable(outcome.code, outcome.message)
        }
    }

    override suspend fun complete(systemPrompt: String, userText: String): EngineResult {
        val text = userText.trim()
        if (text.isEmpty()) return EngineResult.Fail("empty_input", "没有可发送的文字")
        val resolved = when (val outcome = resolveOnce()) {
            is ResolveOutcome.Fail -> return EngineResult.Fail(outcome.code, outcome.message)
            is ResolveOutcome.Ok -> outcome.resolved
        }
        val messages = buildList {
            if (systemPrompt.isNotBlank()) add(AiChatMessage("system", systemPrompt.trim()))
            add(AiChatMessage("user", text))
        }
        val acc = StringBuilder()
        var error: AiStreamEvent.Error? = null
        try {
            client.stream(resolved.provider, resolved.modelId, messages).collect { event ->
                when (event) {
                    is AiStreamEvent.Delta -> acc.append(event.text)
                    is AiStreamEvent.Error -> error = event
                    is AiStreamEvent.Done -> Unit
                    is AiStreamEvent.Usage -> Unit
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return EngineResult.Fail("network", e.message.orEmpty())
        }
        // error 是流收集闭包赋值的局部量，取局部量后判空再用。
        val streamError = error
        if (streamError != null) return EngineResult.Fail(streamError.code, streamError.message)
        val cleaned = Assistant.cleanReply(acc.toString())
        if (cleaned.isBlank()) return EngineResult.Fail("empty_result", "没有生成结果")
        return EngineResult.Ok(cleaned)
    }
}

/**
 * 引擎选择：构建内无本地 LLM 推理库，不再保留恒不可用的本地占位引擎；
 * 只按云端可用性选择，不可用时返回稳定错误码。
 */
object AssistantEngineSelector {
    suspend fun select(byok: AssistantEngine): AssistantEngine? =
        byok.takeIf { it.availability() is EngineAvailability.Available }

    suspend fun unavailableCode(byok: AssistantEngine): String =
        (byok.availability() as? EngineAvailability.Unavailable)?.code ?: "no_provider"
}
