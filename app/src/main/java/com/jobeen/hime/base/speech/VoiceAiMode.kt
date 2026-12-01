// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

/**
 * 语音发 AI 的模式解析接口（E10 最小接口）。
 *
 * F12 已合入 #141：模式取 11 模式注册表 [com.jobeen.hime.data.ai.AssistantModes]，
 * 调用走 F12 引擎选择器（见 [com.jobeen.hime.data.ai.VoiceAiEngineChain]）。
 * 本接口仍是 E10 与模式体系之间的接线面：E10 只认这个形状，
 * 不直接依赖 F12 的面板状态。
 *
 * 接线现状（主线 e66ce1e）：
 * - [currentMode] 恒为 null：F12 没有「已进模式」的全局状态，
 *   模式只在助手面板内按次选，没有打码驻留的 armed 态可读；
 *   因此默认档（仅已进模式）恒只上屏。
 * - [defaultMode] 为 F12 默认模式（`ai;` 默认问答）。
 * - 未来若某单子补了驻留模式，提供 [VoiceAiModeSource] 实现并
 *   赋给 [VoiceToAi.modeSourceOverride]（启动时一次即可）；
 *   不发请求的模式（如文曲星那类只查不发的模式）一律返回 null，
 *   不要以一个模式对象占位——否则语音会真的发请求。
 */
data class VoiceAiMode(
    /** 模式触发码，如 `ai;`。 */
    val code: String,
    /** 模式显示名（状态提示用，如「AI 正在处理」里的名字）。 */
    val name: String,
    /** 模式自己的提示词；纠错提示词叠在它前面，不改动它本身。 */
    val systemPrompt: String,
)

interface VoiceAiModeSource {
    /** 当前已进入的 AI 模式；未进任何模式返回 null。进入后一直保持，直到显式退出。 */
    fun currentMode(): VoiceAiMode?

    /** 未进模式时「始终发」档落到的默认模式；无默认模式返回 null。 */
    fun defaultMode(): VoiceAiMode?
}

/**
 * 语音发 AI 的一次 AI 调用（E10 最小接口）。
 *
 * [systemPrompt] 是已叠好的提示词（纠错提示词＋模式提示词，
 * 见 [VoiceToAi.stackPrompt]），[userText] 是识别原文（截断后），
 * 两者分开发送，不混在一起。[timeoutMs] 是单次请求的超时
 * （连接＋读取），由「超时秒数」设置换算。
 *
 * 主线实现是 F12 引擎选择器
 * （[com.jobeen.hime.data.ai.VoiceAiEngineChain.caller]）：与助手
 * 面板同一套引擎（BYOK 云端优先、窄链旧端点兜底）；无可用引擎
 * 时不联网，返回失败。如需改走别的调用链，把实现赋给
 * [VoiceToAi.callerOverride] 即可，E10 不用改。
 */
fun interface VoiceAiCaller {
    suspend fun chat(systemPrompt: String, userText: String, timeoutMs: Int): Result<String>
}
