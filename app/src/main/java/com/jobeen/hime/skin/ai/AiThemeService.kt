// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.ai

import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.ai.EngineAvailability
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.merge.AiHttp
import com.jobeen.hime.data.merge.AiRealClient

/**
 * §3.2-2 AI 主题助手服务：BYOK 解析 → 非流式窄链 → 抽取/白名单解析。
 *
 * Key/模型/端点全部复用 Hime 现有 BYOK（[AiDataSource] 默认服务商 +
 * [com.jobeen.hime.data.ai.AiRepository] 解密 token，备份清 token）；
 * 缺失时不可用、不发请求；不内置任何 Key、端点、模型名。
 *
 * 传输走非流式窄链：[AiRealClient.UrlClient] + [AiHttp.withRetry]
 * （4xx 不重试，网络失败/5xx 最多重试 2 次）；请求体是
 * `stream:false、temperature:0.2、max_tokens:1800` 的整包 JSON。
 * 不复用 F12 文本助手的 `complete()` 清洗链（`cleanReply` 的 8000
 * 字符截断可能截断 1800 tokens 的 JSON）。
 */
class AiThemeService(
    private val repository: AiDataSource,
    private val httpClient: AiHttp.Client = AiRealClient.UrlClient(),
) {
    sealed interface GenerateResult {
        data class Ok(val parsed: AiThemeAssist.ParsedPatch) : GenerateResult
        data class Fail(
            val code: String,
            val message: String,
            val warnings: List<String> = emptyList(),
        ) : GenerateResult
    }

    private data class Resolved(val provider: AIProvider, val modelId: String, val token: String)

    private sealed interface ResolveOut {
        data class Ok(val resolved: Resolved) : ResolveOut
        data class Fail(val code: String, val message: String) : ResolveOut
    }

    private suspend fun resolve(): ResolveOut {
        val provider = repository.getDefaultProvider()
            ?: return ResolveOut.Fail("no_provider", "未配置 AI 服务商")
        if (!provider.isEnabled) {
            return ResolveOut.Fail("no_provider", "默认服务商未启用")
        }
        if (provider.apiToken.isBlank()) {
            return ResolveOut.Fail("missing_token", "请先在服务商设置里填写 API Token")
        }
        val modelId = provider.defaultModelId?.let { repository.getModelById(it)?.modelID }
            ?: repository.getModelsByProviderId(provider.id).firstOrNull { it.isEnabled }?.modelID
            ?: return ResolveOut.Fail("no_model", "服务商未配置模型")
        return ResolveOut.Ok(Resolved(provider, modelId, provider.apiToken))
    }

    /** 调用前先查；不可用时调用方不得发起网络请求。 */
    suspend fun availability(): EngineAvailability {
        return when (val out = resolve()) {
            is ResolveOut.Ok -> EngineAvailability.Available
            is ResolveOut.Fail -> EngineAvailability.Unavailable(out.code, out.message)
        }
    }

    /**
     * 生成主题补丁：失败分级——未配置不发请求；请求失败不写盘；
     * 回复无 JSON / JSON 不完整报错；解析后补丁为空报“没有可应用的修改”。
     */
    suspend fun generate(request: String, snapshotJson: String): GenerateResult {
        val trimmed = request.trim()
        if (trimmed.isEmpty()) {
            return GenerateResult.Fail("empty_input", "请先输入你想要的主题效果")
        }
        if (trimmed.length > MAX_REQUEST) {
            return GenerateResult.Fail("request_too_long", "需求不能超过 $MAX_REQUEST 字")
        }
        val resolved = when (val out = resolve()) {
            is ResolveOut.Fail -> return GenerateResult.Fail(out.code, out.message)
            is ResolveOut.Ok -> out.resolved
        }
        val userMessage = AiThemeAssist.userMessage(snapshotJson, trimmed)
        if (userMessage.length > AiThemeAssist.MAX_USER_MESSAGE_CHARS) {
            return GenerateResult.Fail("request_too_long", "当前外观快照过大，无法发送")
        }
        val body = AiRealClient.buildNonStreamingChatBody(
            prompt = userMessage,
            maxTokens = MAX_TOKENS,
            model = resolved.modelId,
            systemPrompt = AiThemeAssist.SYSTEM_PROMPT,
        )
        val req = AiHttp.Request(
            endpoint = endpointFor(resolved.provider),
            prompt = userMessage,
            maxTokens = MAX_TOKENS,
            model = resolved.modelId,
            apiToken = resolved.token,
            systemPrompt = AiThemeAssist.SYSTEM_PROMPT,
            requestBodyOverride = body,
        )
        // 快照可超 AiHttp.MAX_BODY（4000 字符），只校验传输准入（地址 + token 数），
        // 不按 prompt 长度拦：实际请求体已由调用方拼好并限长。
        AiHttp.validateTransport(req, com.jobeen.hime.base.net.CleartextPrefs.allowCleartext)?.let {
            return GenerateResult.Fail("invalid_endpoint", "AI 服务地址不合法")
        }
        val response = runCatching { AiHttp.withRetry(httpClient, req) }.getOrNull()
            ?: return GenerateResult.Fail("network", "网络请求失败")
        if (!response.ok) {
            return GenerateResult.Fail("http", "接口返回 ${response.code}")
        }
        val content = AiThemeAssist.extractReplyContent(response.text)
        if (content.isBlank()) {
            return GenerateResult.Fail("empty_result", "AI 没有返回内容")
        }
        val extracted = when (val e = AiThemeAssist.extractJson(content)) {
            is AiThemeAssist.ExtractResult.Ok -> e.value
            is AiThemeAssist.ExtractResult.Fail -> return when (e.reason) {
                "incomplete_json" -> GenerateResult.Fail("incomplete_json", "AI 返回的 JSON 不完整")
                else -> GenerateResult.Fail("no_json", "AI 没有返回 JSON，请重试或换一个模型")
            }
        }
        val parsed = AiThemeAssist.parseThemePatch(extracted)
        if (parsed.patch.isEmpty()) {
            return GenerateResult.Fail("no_changes", "没有可应用的修改", parsed.warnings)
        }
        return GenerateResult.Ok(parsed)
    }

    companion object {
        const val MAX_REQUEST = AiThemeAssist.MAX_REQUEST
        const val MAX_TOKENS = AiThemeAssist.MAX_TOKENS

        /** 端点 = baseURL + apiPath（UrlClient 再补 /chat/completions，不重复）。 */
        private fun endpointFor(provider: AIProvider): String {
            val base = provider.baseURL.trimEnd('/')
            val path = provider.apiPath.trim('/').let { if (it.isEmpty()) "" else "/$it" }
            return base + path
        }
    }
}
