// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.merge.AiHttp
import com.jobeen.hime.data.merge.AiRealClient
import com.jobeen.hime.data.merge.Assistant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import java.io.File

/**
 * F12 助手引擎层：BYOK 云端（主用）＋窄链旧端点（兼容）＋本地 LLM（接口与模型目录已接通，
 * 原生引擎缺失时诚实不可用）。
 *
 * 本地引擎前置核实（2026-12-01）：Hime 构建内无 llama.cpp 相关依赖与接线——
 * 唯一本地 AAR 是 sherpa-onnx（F11 离线语音），无 GGUF 推理库、无 JNI 桥。
 * 按任务要求不新增外部依赖、不随包带模型（用户自带导入／下载，与 E07 模型规则一致），
 * 因此本地引擎以“模型目录扫描＋诚实不可用”落地：[LocalLlmEngine] 能发现用户已导入的
 * `.gguf`，但 [LocalLlmEngine.availability] 恒为不可用，调用直接返回
 * `local_engine_missing`，绝不假装本地推理；有可用引擎时面板走 BYOK 云端。
 * 何时能真本地跑：待后续单独立项引入 llama.cpp 原生库并接 [LocalLlmEngine] 的推理后端。
 */
enum class EngineKind { BYOK_CLOUD, LEGACY_ENDPOINT, LOCAL_LLM }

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
 * 窄链旧端点引擎：复用既有窄链的传输形态（[AiHttp] 校验＋重试＋[AiRealClient.UrlClient]，
 * Chat Completions 兼容），请求体与旧 `runAssistantAsync` 完全一致——
 * `prompt` 为调用方拼好的整段文本（窄链触发时即 [Assistant.buildPrompt] 的输出），
 * `maxTokens` 固定 512。端点为空时 [availability] 即不可用，绝不联网。
 */
class LegacyEndpointEngine(
    private val endpoint: String,
    private val httpClient: AiHttp.Client = AiRealClient.UrlClient(),
) : AssistantEngine {
    override val kind: EngineKind = EngineKind.LEGACY_ENDPOINT

    override suspend fun availability(): EngineAvailability {
        val ep = endpoint.trim()
        if (ep.isEmpty()) return EngineAvailability.Unavailable("no_endpoint", "未配置助手端点")
        // 只校验端点准入（不拼真实 prompt、不联网）：探针 prompt 仅供校验。
        val probe = AiHttp.Request(ep, "probe", AiHttp.budget(512))
        if (AiHttp.validate(probe) != null) {
            return EngineAvailability.Unavailable("no_endpoint", "助手端点地址不合法")
        }
        return EngineAvailability.Available
    }

    /** 供单测：与窄链同一口径的请求构造（端点空／校验不过返回 null）。 */
    fun buildRequest(systemPrompt: String, userText: String): AiHttp.Request? {
        val ep = endpoint.trim()
        if (ep.isEmpty()) return null
        val prompt = listOf(systemPrompt.trim(), userText.trim())
            .filter { it.isNotEmpty() }.joinToString("\n")
        if (prompt.isBlank()) return null
        val req = AiHttp.Request(ep, prompt, AiHttp.budget(512))
        if (AiHttp.validate(req) != null) return null
        return req
    }

    override suspend fun complete(systemPrompt: String, userText: String): EngineResult {
        if (userText.isBlank()) return EngineResult.Fail("empty_input", "没有可发送的文字")
        val request = buildRequest(systemPrompt, userText)
            ?: return EngineResult.Fail("no_endpoint", "未配置助手端点")
        val response = runCatching { AiHttp.withRetry(httpClient, request) }.getOrNull()
            ?: return EngineResult.Fail("network", "网络请求失败")
        if (!response.ok) return EngineResult.Fail("http", "接口返回 ${response.code}")
        val cleaned = Assistant.cleanReply(response.text)
        if (cleaned.isBlank()) return EngineResult.Fail("empty_result", "没有生成结果")
        return EngineResult.Ok(cleaned)
    }
}

/** 本地模型目录扫描（纯文件逻辑，可单测）：只认用户自带导入的 `.gguf`，不下载、不随包。 */
object LocalModelCatalog {
    data class ModelFile(val name: String, val sizeBytes: Long)

    /** 扫描目录直属的 `.gguf` 文件（不递归子目录）；目录不存在／不是目录返回空表。 */
    fun scan(modelDir: File?): List<ModelFile> {
        val dir = modelDir ?: return emptyList()
        if (!dir.isDirectory) return emptyList()
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.lowercase().endsWith(".gguf") && it.length() > 0 }
            .sortedBy { it.name.lowercase() }
            .map { ModelFile(it.name, it.length()) }
    }

    /** 模型目录是否至少含一个可用权重文件。 */
    fun hasModel(modelDir: File?): Boolean = scan(modelDir).isNotEmpty()
}

/**
 * 本地 LLM 引擎（PREVIEW 门控，占位实现）：
 * 模型目录扫描已接通（[LocalModelCatalog]），但 Hime 构建内无 llama.cpp
 * 原生推理库，故 [availability] 恒为不可用、[complete] 恒返回
 * `local_engine_missing`，面板据此诚实提示“本地引擎未接入，请用云端”，
 * 绝不假装本地推理、绝不静默回落到编造文本。
 */
class LocalLlmEngine(
    private val modelDir: File?,
) : AssistantEngine {
    override val kind: EngineKind = EngineKind.LOCAL_LLM

    override suspend fun availability(): EngineAvailability = EngineAvailability.Unavailable(
        "local_engine_missing",
        "本机构建未含本地 LLM 推理库，本地模型暂不可用，请用云端服务商",
    )

    override suspend fun complete(systemPrompt: String, userText: String): EngineResult =
        EngineResult.Fail("local_engine_missing", "本机构建未含本地 LLM 推理库，本地模型暂不可用，请用云端服务商")

    /** 面板展示用：用户已导入的本地模型（只读目录，不联网）。 */
    fun importedModels(): List<LocalModelCatalog.ModelFile> = LocalModelCatalog.scan(modelDir)
}

/** 引擎偏好：云端优先／本地优先（本地不可用时面板诚实提示，不自动改偏好）。 */
enum class EnginePreference { CLOUD, LOCAL }

/**
 * 引擎选择（纯决策，可单测；不发起网络）：
 * - 偏好本地：本地可用则本地，否则云端可用则云端，否则旧端点可用则旧端点，否则不可用。
 * - 偏好云端：云端可用则云端，否则旧端点可用则旧端点，否则本地（本地恒不可用，
 *   仅作提示口径），否则不可用。
 * 旧端点只在云端未配时兜底，保证窄链触发的老配置行为不变。
 */
object AssistantEngineSelector {
    suspend fun select(
        preference: EnginePreference,
        byok: AssistantEngine,
        local: AssistantEngine,
        legacy: AssistantEngine,
    ): AssistantEngine? {
        val byokOk = byok.availability() is EngineAvailability.Available
        val localOk = local.availability() is EngineAvailability.Available
        val legacyOk = legacy.availability() is EngineAvailability.Available
        return when (preference) {
            EnginePreference.LOCAL -> when {
                localOk -> local
                byokOk -> byok
                legacyOk -> legacy
                else -> null
            }
            EnginePreference.CLOUD -> when {
                byokOk -> byok
                legacyOk -> legacy
                localOk -> local
                else -> null
            }
        }
    }

    /**
     * 无可用引擎时的稳定错误码（供面板映射文案）：按 BYOK → 旧端点 → 本地
     * 的顺序取第一个不可用原因——未配服务商时优先提示配服务商，
     * 而不是用本地引擎缺失掩盖未配置。
     */
    suspend fun unavailableCode(
        byok: AssistantEngine,
        local: AssistantEngine,
        legacy: AssistantEngine,
    ): String {
        val codes = listOf(byok, legacy, local).mapNotNull {
            (it.availability() as? EngineAvailability.Unavailable)?.code
        }
        return codes.firstOrNull() ?: "no_provider"
    }
}
