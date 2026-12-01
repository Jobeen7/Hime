// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

/**
 * 语音发 AI 的模式解析接口（E10 最小接口）。
 *
 * 主线尚无 AI 模式体系（F12 并行施工中，11 模式＋助手 UI 未合
 * 入），本接口是 E10 与 F12 之间的接线面：E10 只认这个形状，
 * 不猜 F12 的实现。
 *
 * 接线方式（合入时由总控做）：
 * - F12 合入后，提供一个 [VoiceAiModeSource] 的实现，把 11 模式
 *   注册表接进来：[currentMode] 返回当前已进入的模式（未进任何
 *   模式返回 null），[defaultMode] 返回默认模式（`ai;` 对应的
 *   那一个）。
 * - 把实现赋给 [VoiceToAi.modeSourceOverride]（启动时一次即可，
 *   如在服务创建处）；未设置时 E10 用窄链默认
 *   （[com.jobeen.hime.data.merge.VoiceAiNarrowChain.modes]：
 *   当前模式恒为 null、默认模式为通用处理模式）。
 * - 不发请求的模式（如文曲星那类只查不发的模式）一律返回 null，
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
 * 主线实现是窄链
 * （[com.jobeen.hime.data.merge.VoiceAiNarrowChain.caller]）：
 * 与触发词助手同一条 AiHttp 路径（未配端点时不联网，返回失败）。
 * F12 合入后如需改走助手 UI 的调用链，把实现赋给
 * [VoiceToAi.callerOverride] 即可，E10 不用改。
 */
fun interface VoiceAiCaller {
    suspend fun chat(systemPrompt: String, userText: String, timeoutMs: Int): Result<String>
}
