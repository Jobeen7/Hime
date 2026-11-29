// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 输入路径路由决策（纯函数，不依赖 Android）：
 * 决定一次提交文本／键序是否拦截、拦成哪类，其余一律透传。
 *
 * 窄拦截口径（与 KeyActionListener 的接线一致）：
 * - 助手：仅当 AI 门控开启、密码字段已由调用方排除、且文本以明确
 *   触发起首（/summarize /translate /rewrite 或中文 总结/翻译/改写）
 *   并带非空上下文时拦截；触发词裸奔（无上下文）不拦。
 * - 外部引擎：仅当外部门控开启、且文本以 "/external " 起首时走
 *   编解码连接器分支；其余不拦。
 * - 多语言：仅作路由标记。当前没有可切换的第二引擎实例，
 *   标记命中时调用方仍透传原输入（见 KeyActionListener 注释），
 *   绝不改变默认中文路径。
 *
 * 任何异常由调用方隔离，本对象自身不抛异常、不联网、不读配置。
 */
object InputPathRouter {

    enum class RouteAction { PASS_THROUGH, ASSISTANT, EXTERNAL_CODEC, MULTILANG_FLAG }

    data class RouteDecision(
        val action: RouteAction,
        val intent: Assistant.Intent = Assistant.Intent.UNKNOWN,
        val contextText: String = "",
        val engineId: String = MultilangEngine.DEFAULT_ENGINE,
        val payloadText: String = "",
    )

    private val PASS = RouteDecision(RouteAction.PASS_THROUGH)

    // 助手触发表：斜杠命令与中文触发词。顺序即优先级，互不重叠。
    private val ASSISTANT_TRIGGERS = listOf(
        "/summarize" to Assistant.Intent.SUMMARIZE,
        "/translate" to Assistant.Intent.TRANSLATE,
        "/rewrite" to Assistant.Intent.REWRITE,
        "总结" to Assistant.Intent.SUMMARIZE,
        "翻译" to Assistant.Intent.TRANSLATE,
        "改写" to Assistant.Intent.REWRITE,
    )

    private const val EXTERNAL_PREFIX = "/external "

    /**
     * 解析助手触发：返回 (意图, 上下文) 或 null（未命中／上下文为空）。
     * 斜杠命令要求触发词后为空格或行尾（避免 /summarizeX 误命中）；
     * 中文触发词后直接跟上下文（可带空格／冒号分隔）。
     */
    fun parseAssistantTrigger(raw: String): Pair<Assistant.Intent, String>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        for ((trigger, intent) in ASSISTANT_TRIGGERS) {
            if (!text.startsWith(trigger)) continue
            val rest = text.removePrefix(trigger)
            val isSlash = trigger.startsWith("/")
            if (isSlash && rest.isNotEmpty() && !rest.first().isWhitespace()) continue
            val context = rest.trim().trimStart(':', '：', ' ').trim()
            if (context.isEmpty()) return null
            return intent to context
        }
        return null
    }

    /**
     * 提交文本决策。三个门控由调用方按 MergeFeatureGate 现值传入，
     * 本函数不读门控自身，保证纯函数可测。
     */
    fun decideCommit(
        text: String,
        aiEnabled: Boolean,
        externalEnabled: Boolean,
        multilangEnabled: Boolean,
    ): RouteDecision {
        return try {
            if (aiEnabled) {
                val hit = parseAssistantTrigger(text)
                if (hit != null) {
                    return RouteDecision(
                        RouteAction.ASSISTANT,
                        intent = hit.first,
                        contextText = hit.second,
                        payloadText = text,
                    )
                }
            }
            if (externalEnabled) {
                val trimmed = text.trim()
                if (trimmed.startsWith(EXTERNAL_PREFIX)) {
                    val payload = trimmed.removePrefix(EXTERNAL_PREFIX).trim()
                    if (payload.isNotEmpty()) {
                        return RouteDecision(
                            RouteAction.EXTERNAL_CODEC,
                            payloadText = payload,
                        )
                    }
                }
            }
            if (multilangEnabled) {
                val engineId = MultilangEngine.route(text.trim())
                if (engineId != MultilangEngine.DEFAULT_ENGINE &&
                    engineId != "latin"
                ) {
                    return RouteDecision(
                        RouteAction.MULTILANG_FLAG,
                        engineId = engineId,
                        payloadText = text,
                    )
                }
            }
            PASS
        } catch (_: Exception) {
            PASS
        }
    }

    /**
     * 键序决策：仅多语言标记。拼音字母序列走默认引擎（latin 不标记），
     * 只有假名／韩文／注音／粤语拼音等非默认脚本才标记；
     * 标记不改变分发（无第二引擎实例可切），调用方透传原键序。
     */
    fun decideSequence(sequence: String, multilangEnabled: Boolean): RouteDecision {
        return try {
            if (!multilangEnabled || sequence.isBlank()) return PASS
            val engineId = MultilangEngine.route(sequence)
            if (engineId == MultilangEngine.DEFAULT_ENGINE || engineId == "latin") {
                PASS
            } else {
                RouteDecision(
                    RouteAction.MULTILANG_FLAG,
                    engineId = engineId,
                    payloadText = sequence,
                )
            }
        } catch (_: Exception) {
            PASS
        }
    }

    /**
     * 构造助手网络请求；未配置（端点为空）或校验不过返回 null，
     * 调用方见到 null 必须透传、绝不发起网络调用。
     * maxTokens 取 AiHttp.budget 的固定中间值，不由输入文本决定。
     */
    fun buildAssistantRequest(
        intent: Assistant.Intent,
        contextText: String,
        endpoint: String,
    ): AiHttp.Request? {
        return try {
            val ep = endpoint.trim()
            if (ep.isEmpty()) return null
            val prompt = Assistant.buildPrompt(intent, contextText)
            if (prompt.isBlank()) return null
            val req = AiHttp.Request(ep, prompt, AiHttp.budget(512))
            if (AiHttp.validate(req) != null) return null
            req
        } catch (_: Exception) {
            null
        }
    }

    /** 外部引擎连接器往返：编码再解码，非法／超长按 ExternalEngine 口径。 */
    fun externalRoundTrip(payload: String): String {
        return try {
            ExternalEngine.decode(ExternalEngine.encode(payload))
        } catch (_: Exception) {
            ""
        }
    }
}
