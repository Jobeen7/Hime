// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import com.jobeen.hime.base.speech.VoiceAiCaller
import com.jobeen.hime.base.speech.VoiceAiMode
import com.jobeen.hime.base.speech.VoiceAiModeSource

/**
 * 语音发 AI 的主线窄链实现（E10）。
 *
 * 主线尚无 AI 模式体系：当前模式恒为 null（没有任何模式可进），
 * 默认模式是通用处理模式（触发词窄链的 UNKNOWN 意图同款提示词
 * 「请处理下面文本：」）。因此主线上的三档表现：
 * - 仅已进 AI 模式（默认）：永不发，只上屏；
 * - 始终发：发给默认模式（须 AI 门控开＋已配端点，否则同样只上屏）；
 * - 从不发：只上屏。
 *
 * F12 合入后（11 模式＋助手 UI），本文件的 modes 实现由 F12 的
 * 模式注册表取代：调用方改赋 [com.jobeen.hime.base.speech.VoiceToAi.modeSourceOverride]，
 * 本文件只留 caller（或一并改走助手 UI 的调用链，见
 * [com.jobeen.hime.base.speech.VoiceToAi.callerOverride]）。
 *
 * 调用走与触发词助手同一条 AiHttp 路径：未配端点时不联网
 * （[buildRequest] 返回 null → [Result.failure]）；单次调用、
 * 超时由「超时秒数」设置换算后交给 UrlClient（连接＋读取各
 * 以该值为限），不重试——语音是交互路径，超时设置必须 bound
 * 住等待时间（与 runAssistantAsync 的 withRetry 不同，后者
 * 是触发词提交路径）。
 */
object VoiceAiNarrowChain {

    /** 默认模式的触发码（方案卡口径：未进模式时「始终发」落到 `ai;`）。 */
    const val DEFAULT_MODE_CODE = "ai;"

    /** 默认模式的通用提示词（与 [Assistant.buildPrompt] 的 UNKNOWN 意图同款）。 */
    const val DEFAULT_MODE_PROMPT = "请处理下面文本："

    fun modes(context: Context): VoiceAiModeSource = NarrowChainVoiceAiModes(
        aiEnabled = MergeFeatureGate.isEnabled(MergeFeatureGate.Feature.AI_ASSISTANT),
        endpointConfigured = MergeWiring.assistantEndpoint(context).isNotEmpty(),
    )

    fun caller(context: Context): VoiceAiCaller =
        NarrowChainVoiceAiCaller(MergeWiring.assistantEndpoint(context))

    /**
     * 主线模式源：当前模式恒为 null（主线无模式体系）；默认模式
     * 只在 AI 门控开＋已配端点时存在——任一不满足即 null，调用方
     * 退回只上屏，绝不联网。
     */
    class NarrowChainVoiceAiModes(
        private val aiEnabled: Boolean,
        private val endpointConfigured: Boolean,
    ) : VoiceAiModeSource {
        override fun currentMode(): VoiceAiMode? = null

        override fun defaultMode(): VoiceAiMode? =
            if (aiEnabled && endpointConfigured) {
                VoiceAiMode(DEFAULT_MODE_CODE, "AI", DEFAULT_MODE_PROMPT)
            } else {
                null
            }
    }

    /**
     * 窄链调用器：端点在构造时解析（调用方按次取现值，不缓存旧端点）。
     * [clientFactory] 供单测注入假客户端；生产用带超时的 UrlClient。
     */
    class NarrowChainVoiceAiCaller(
        private val endpoint: String,
        private val clientFactory: (timeoutMs: Int) -> AiHttp.Client =
            { timeoutMs -> AiRealClient.UrlClient(timeoutMs) },
    ) : VoiceAiCaller {
        override suspend fun chat(
            systemPrompt: String,
            userText: String,
            timeoutMs: Int,
        ): Result<String> {
            val request = buildRequest(endpoint, systemPrompt, userText)
                ?: return Result.failure(IllegalStateException("AI 未配置"))
            val response = runCatching { clientFactory(timeoutMs).send(request) }
                .getOrElse { e -> return Result.failure(e) }
            if (!response.ok) {
                val reason = if (response.code != 0) "HTTP ${response.code}" else "网络错误"
                return Result.failure(IllegalStateException("AI 请求失败（$reason）"))
            }
            return Result.success(Assistant.cleanReply(response.text))
        }
    }

    /**
     * 构造一次语音 AI 请求（纯函数）：端点为空／用户文本为空／
     * 校验不过返回 null，调用方见到 null 必须只上屏、绝不联网。
     * 提示词走独立的 system 消息（[AiHttp.Request.systemPrompt]），
     * 识别原文单独作 user 消息，不与提示词混在一起。
     */
    fun buildRequest(
        endpoint: String,
        systemPrompt: String,
        userText: String,
    ): AiHttp.Request? {
        return try {
            val ep = endpoint.trim()
            if (ep.isEmpty()) return null
            if (userText.isBlank()) return null
            val req = AiHttp.Request(
                endpoint = ep,
                prompt = userText,
                maxTokens = AiHttp.budget(512),
                systemPrompt = systemPrompt.trim(),
            )
            if (AiHttp.validate(req) != null) null else req
        } catch (_: Exception) {
            null
        }
    }
}
