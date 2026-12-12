// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 输入路径路由决策（纯函数，不依赖 Android）：
 * 决定一次提交文本是否拦截、拦成哪类，其余一律透传。
 *
 * 窄拦截口径（与 KeyActionHandler 的接线一致）：
 * - 助手：仅当 AI 门控开启、密码字段已由调用方排除、且文本以明确
 *   触发起首（/summarize /translate /rewrite 或中文 总结/翻译/改写）
 *   并带非空上下文时拦截；触发词裸奔（无上下文）不拦。
 * - 外部回显/真 IPC：仅当外部门控开启、且文本以 "/external " 起首时走
 *   外部分支；其余不拦。默认端点未配置走编解码回显（PREVIEW 诚实化，
 *   见 [codecEcho]）；已配置端点走真实 Socket 握手 IPC（见 [externalIpc]），
 *   失败回退原文本。生产 KeyActionHandler 接线前不得对外宣称外部引擎全可用（D S1）。
 *
 * 决策函数本身不抛异常、不读配置；仅 [externalIpc] 在调用方显式传入已解析端点
 * 时发起网络请求，必须在非输入法热路径（异步 IO）上调用，异常一律回退原文本。
 */
object InputPathRouter {

    enum class RouteAction { PASS_THROUGH, ASSISTANT, EXTERNAL_CODEC, SCRIPT }

    data class RouteDecision(
        val action: RouteAction,
        val intent: Assistant.Intent = Assistant.Intent.UNKNOWN,
        val contextText: String = "",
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

    private const val SCRIPT_PREFIX = "/script "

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
     * 脚本仅当以 "/script " 起首且命令非空时拦截（/script 命令 参数），
     * 命令词只在 [ScriptExecutor] 白名单内；门控关一律透传。
     */
    fun decideCommit(
        text: String,
        aiEnabled: Boolean,
        externalEnabled: Boolean,
        scriptEnabled: Boolean,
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
            if (scriptEnabled) {
                val trimmed = text.trim()
                if (trimmed.startsWith(SCRIPT_PREFIX)) {
                    val payload = trimmed.removePrefix(SCRIPT_PREFIX).trim()
                    if (payload.isNotEmpty()) {
                        return RouteDecision(
                            RouteAction.SCRIPT,
                            payloadText = payload,
                        )
                    }
                }
            }
            PASS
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

    /**
     * 编解码回显：编码再解码的纯函数往返，非法／超长按 ExternalEngine 口径。
     * 不是真实引擎 IPC：无会话、无鉴权、无 librime 参与，输出恒为回显自身；不调用 EngineLink。
     * 调用方命中后须比较回显与载荷，不一致表示被截断，不得静默提交截断尾巴。
     */
    fun codecEcho(payload: String): String {
        return try {
            ExternalEngine.decode(ExternalEngine.encode(payload))
        } catch (_: Exception) {
            ""
        }
    }

    /** 解析可配置外部端点字面量（见 EngineLink.parseTarget）；空/非法返回 null，表示未配置。 */
    fun parseExternalEndpoint(raw: String?): EngineLink.Target? = EngineLink.parseTarget(raw)

    /**
     * 外部引擎调用入口（PREVIEW->真 IPC 可选）：
     * - target 为 null（默认未配置）：走 [codecEcho] 编解码回显，不建连、不冒充真 IPC。
     * - target 非 null：经 EngineLink 握手形态发真实 Socket 请求（超时/鉴权字段已在
     *   target 内）；请求失败或空应答一律回退 [payload] 原文本，绝不丢字、绝不写死密钥。
     * 本函数会联网，调用方必须在异步 IO 上调用，不得在输入法热路径同步调用。
     */
    fun externalIpc(
        payload: String,
        target: EngineLink.Target?,
        factory: EngineLink.SocketFactory = EngineLink.RealSocketFactory,
    ): String {
        return try {
            if (target == null) return codecEcho(payload)
            val reply = EngineLink.request(factory, target, payload)
            if (reply.isNullOrBlank()) payload else reply
        } catch (_: Exception) {
            payload
        }
    }

}
