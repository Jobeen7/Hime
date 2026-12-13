// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.base.speech.cloud.PluginContract

/**
 * JS 按环节预算与统一 hosts 规则（纯常量与纯函数，不持有 Rhino 会话）。
 *
 * 为什么按环节拆：参考实现都不是二选一保短或保长，而是每个动作单独给预算——
 * 初始化、开始、音频、消息、结束、调用、回调各有其等待上限。把这些等待上限
 * 直接当成 Rhino 执行超时会把输入线程堵死，所以本表把两件事分开：
 * - 执行预算 [executionMs]：一次脚本回调在工作线程上能跑多久。语音宿主
 *   现有的 EVENT=50ms（音频/消息/关闭回调）、BACKGROUND=500ms（加载/开始/停止）
 *   原样保留，与语音宿主的常量经测试对齐，不得改动。
 * - 等待预算 [waitMs]：一个环节从发起等到完成的最长等待（含网络/IO），
 *   只用于异步等待上限，不能当作执行超时同步阻塞输入线程。
 *
 * 域名/hosts 取舍：两套宿主统一为精确匹配、无通配、归一化小写、
 * 非空且上限 32、去重；公网域名须形如带点 TLD（语音侧严格规则原样），
 * 另设内网白名单分支：localhost、IP 字面量（IPv4/IPv6）与无 TLD 单标签
 * 内网主机放行（M3）。语音能力门与采样率门只对语音扩展生效，
 * 工具栏扩展不强制语音门。
 */
object JsStagePolicy {

    enum class Stage {
        INIT,
        START,
        AUDIO,
        MESSAGE,
        STOP,
        CALL,
        CALLBACK,
        EVENT,
        BACKGROUND,
    }

    data class StageBudget(val stage: Stage, val executionMs: Long, val waitMs: Long)

    const val EVENT_EXEC_MS: Long = 50L
    const val BACKGROUND_EXEC_MS: Long = 500L

    const val INIT_WAIT_MS: Long = 2_000L
    const val START_WAIT_MS: Long = 10_000L
    const val AUDIO_WAIT_MS: Long = 3_000L
    const val MESSAGE_WAIT_MS: Long = 5_000L
    const val STOP_WAIT_MS: Long = 35_000L
    const val CALL_WAIT_MS: Long = 180_000L
    const val CALLBACK_WAIT_MS: Long = 5_000L

    const val MAX_HOSTS: Int = 32

    // 单源引用：不得在此复制第二份并靠单测对拍（D S7）。
    const val SUPPORTED_SAMPLE_RATE: Int =
        com.jobeen.hime.base.speech.cloud.SUPPORTED_SAMPLE_RATE
    const val CAPABILITY_VOICE_ASR: String = PluginContract.CAPABILITY_VOICE_ASR

    private val HOST_REGEX =
        Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*\\.[a-z]{2,}$")

    private val SINGLE_LABEL_REGEX =
        Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?$")

    private val BUDGETS: Map<Stage, StageBudget> = mapOf(
        Stage.INIT to StageBudget(Stage.INIT, BACKGROUND_EXEC_MS, INIT_WAIT_MS),
        Stage.START to StageBudget(Stage.START, BACKGROUND_EXEC_MS, START_WAIT_MS),
        Stage.AUDIO to StageBudget(Stage.AUDIO, EVENT_EXEC_MS, AUDIO_WAIT_MS),
        Stage.MESSAGE to StageBudget(Stage.MESSAGE, EVENT_EXEC_MS, MESSAGE_WAIT_MS),
        Stage.STOP to StageBudget(Stage.STOP, BACKGROUND_EXEC_MS, STOP_WAIT_MS),
        Stage.CALL to StageBudget(Stage.CALL, EVENT_EXEC_MS, CALL_WAIT_MS),
        Stage.CALLBACK to StageBudget(Stage.CALLBACK, EVENT_EXEC_MS, CALLBACK_WAIT_MS),
        Stage.EVENT to StageBudget(Stage.EVENT, EVENT_EXEC_MS, EVENT_EXEC_MS),
        Stage.BACKGROUND to StageBudget(Stage.BACKGROUND, BACKGROUND_EXEC_MS, BACKGROUND_EXEC_MS),
    )

    fun budget(stage: Stage): StageBudget = BUDGETS.getValue(stage)

    fun executionMs(stage: Stage): Long = budget(stage).executionMs

    fun waitMs(stage: Stage): Long = budget(stage).waitMs

    fun allBudgets(): List<StageBudget> = Stage.entries.map { budget(it) }

    fun normalizeHost(host: String): String = host.trim().lowercase()

    /** 内网白名单分支：localhost、IP 字面量、无 TLD 单标签内网主机。 */
    fun isIntranetHost(host: String): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        if (h == "localhost") return true
        // IPv4 字面量：只认回环/RFC1918/链路本地，公网 IP 走 https——
        // 否则明文 http 可把 Bearer 密钥发到任意公网地址。
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it.all { c -> c.isDigit() } && it.length <= 3 }) {
            val a = parts[0].toInt(); val b = parts[1].toInt()
            return a == 127 || a == 10 || (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) || (a == 169 && b == 254)
        }
        // IPv6 字面量：只认 ::1 回环、fe80::/10 链路本地、fc00::/7 唯一本地。
        if (h.contains(':') && h.matches(Regex("^[0-9a-f:]+$"))) {
            if (h == "::1") return true
            val first = h.substringBefore(':').toIntOrNull(16) ?: return false
            return first in 0xfe80..0xfebf || first in 0xfc00..0xfdff
        }
        // 无 TLD 单标签内网主机（如局域网设备主机名）
        if (SINGLE_LABEL_REGEX.matches(h)) return true
        return false
    }

    /**
     * 明文 HTTP 可达的本地地址：localhost、单标签内网主机名、回环/
     * 私有/链路本地/CGNAT IPv4、回环/唯一本地/链路本地 IPv6。
     * 公网 IP 字面量不在内——它只是字面量，不等于内网。
     */
    fun isPrivateOrLocalHost(host: String): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty()) return false
        if (h == "localhost" || SINGLE_LABEL_REGEX.matches(h)) return true
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { it.length <= 3 && it.all { c -> c.isDigit() } }) {
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            val (a, b) = octets[0] to octets[1]
            return a == 127 || a == 10 || (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) || (a == 169 && b == 254) ||
                (a == 100 && b in 64..127)
        }
        if (h.contains(':') && h.matches(Regex("^[0-9a-f:]+$"))) {
            if (h == "::1") return true
            val first = h.substringBefore(':').toIntOrNull(16) ?: return false
            return first in 0xfc00..0xfdff || first in 0xfe80..0xfebf
        }
        return false
    }

    fun isExactHost(host: String): Boolean =
        isIntranetHost(host) || HOST_REGEX.matches(normalizeHost(host))

    /**
     * 统一 hosts 校验；返回 null 表示通过，否则返回原因码。
     * 空、超限、重复、通配、格式错误一律拒绝；localhost/IP/单标签
     * 内网走白名单分支（见 [isIntranetHost]）。
     */
    fun validateHosts(hosts: List<String>): String? {
        if (hosts.isEmpty()) return "NO_HOSTS"
        if (hosts.size > MAX_HOSTS) return "HOSTS_TOO_MANY"
        val normalized = hosts.map { normalizeHost(it) }
        if (normalized.any { it.startsWith("*") }) return "HOSTS_WILDCARD_DENIED"
        if (normalized.toSet().size != normalized.size) return "HOSTS_DUPLICATE"
        if (normalized.any { it.isEmpty() || !isExactHost(it) }) return "HOSTS_FORMAT"
        return null
    }

    /** 精确匹配：大小写不敏感，子域不自动包含父域，父域不自动包含子域。 */
    fun canRequest(hosts: List<String>, host: String): Boolean {
        val h = normalizeHost(host)
        if (h.isEmpty() || h.startsWith("*")) return false
        return hosts.any { normalizeHost(it) == h }
    }

    /** 语音扩展的门：必须声明语音能力，采样率必须为支持值。 */
    fun validateVoiceGate(capabilities: List<String>, sampleRate: Int): String? {
        if (!capabilities.contains(CAPABILITY_VOICE_ASR)) return "NO_VOICE_FEATURE"
        if (sampleRate != SUPPORTED_SAMPLE_RATE) return "UNSUPPORTED_SAMPLE_RATE"
        return null
    }
}
