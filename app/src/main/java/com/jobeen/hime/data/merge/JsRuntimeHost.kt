// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * F16 原生 JS 工具栏扩展：JsRuntimeHost 权限/域名白名单、超时、启停与撤销栈（纯函数，真实 Rhino 调用由宿主承载）。
 *
 * 与语音宿主共用 [JsStagePolicy] 的按环节预算与统一 hosts 规则：域名精确匹配、
 * 无通配、非空、上限 32、去重，格式从严。timeoutMs 仍是工具栏同步执行上限
 *（100～5000ms），环节等待上限见 [JsStagePolicy]，不得把等待上限当执行超时。
 * 语音扩展（voiceExtension=true）另过语音能力门与采样率门；工具栏扩展不强制语音门。
 */
object JsRuntimeHost {
    const val MIN_TIMEOUT_MS = 100
    const val MAX_TIMEOUT_MS = 5000
    data class Manifest(
        val name: String,
        val version: String,
        val allowedDomains: List<String>,
        val timeoutMs: Int,
        val enabled: Boolean = true,
        val capabilities: List<String> = emptyList(),
        val sampleRate: Int = JsStagePolicy.SUPPORTED_SAMPLE_RATE,
        val voiceExtension: Boolean = false,
    )
    enum class Code { OK, DENIED, BAD_MANIFEST, TOO_MANY, TIMEOUT }
    data class Outcome(val code: Code, val value: String = "")

    fun validate(m: Manifest): String? {
        if (m.name.isBlank() || m.name.length > 64) return "name"
        if (m.version.isBlank() || m.version.length > 32) return "version"
        if (m.timeoutMs !in MIN_TIMEOUT_MS..MAX_TIMEOUT_MS) return "timeout"
        val hostsError = JsStagePolicy.validateHosts(m.allowedDomains)
        if (hostsError != null) return hostsError.lowercase()
        if (m.voiceExtension) {
            val voiceError = JsStagePolicy.validateVoiceGate(m.capabilities, m.sampleRate)
            if (voiceError != null) return voiceError.lowercase()
        }
        return null
    }
    fun canRequest(m: Manifest, host: String): Boolean {
        if (!m.enabled) return false
        return JsStagePolicy.canRequest(m.allowedDomains, host)
    }
    /** 环节执行预算（与语音宿主 EVENT/BACKGROUND 对齐，见 JsStagePolicy）。 */
    fun stageExecutionMs(stage: JsStagePolicy.Stage): Long = JsStagePolicy.executionMs(stage)

    /** 环节等待预算（异步等待上限，不得当执行超时同步阻塞）。 */
    fun stageWaitMs(stage: JsStagePolicy.Stage): Long = JsStagePolicy.waitMs(stage)

    fun runWithBudget(steps: Int, budget: Int): Outcome {
        if (steps < 0 || budget <= 0) return Outcome(Code.BAD_MANIFEST)
        if (steps > budget) return Outcome(Code.TOO_MANY)
        return Outcome(Code.OK, "steps=$steps")
    }
    class UndoStack {
        private val stack = ArrayDeque<String>()
        fun apply(original: String, replacement: String): String {
            stack.addLast(original)
            if (stack.size > 20) stack.removeFirst()
            return replacement
        }
        fun undo(current: String): String? = if (stack.isEmpty()) null else stack.removeLast()
        fun size(): Int = stack.size
    }
}
