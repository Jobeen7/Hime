// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import com.jobeen.hime.data.database.AIConversation
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.database.AIMessage
import com.jobeen.hime.data.database.AIProvider
import com.jobeen.hime.data.database.AIProviderModel
import com.jobeen.hime.data.database.AISystemPrompt
import com.jobeen.hime.data.database.AIUserPrompt

/** AI 备份数据包（7 表全量；纯数据类，不碰 org.json，可主机单测）。 */
data class AiBackupData(
    val providers: List<AIProvider> = emptyList(),
    val models: List<AIProviderModel> = emptyList(),
    val systemPrompts: List<AISystemPrompt> = emptyList(),
    val userPrompts: List<AIUserPrompt> = emptyList(),
    val instructions: List<AIInstruction> = emptyList(),
    val conversations: List<AIConversation> = emptyList(),
    val messages: List<AIMessage> = emptyList(),
)

/**
 * AI 备份编解码的 token 规则（WO52 9.1，凭据红线）：
 *
 * - 导出：[forExport] 把全部服务商 `apiToken` 清空；BackupManager
 *   的 JSON 层据此**不写 `apiToken` 键**（备份文件里既无 token 值，
 *   也无该键名）。
 * - 还原：[providerForRestore] 强制 `apiToken = ""`——即使外来
 *   备份文件里带了 token 字段也丢弃；写回时本机 token 只在
 *   端点未变时保留（[retainedToken]），端点被备份改掉则留空
 *   待重新填写，绝不把本机 token 挂到新端点上。
 * - 备份清单（manifest）含 AI 计数键（L-32；旧清单无这些键时
 *   校验跳过，不判损坏）。
 *
 * org.json 的读写只在 BackupManager 里做 plumbing（Android 侧，
 * 不进主机单测）；token 规则本身全在这一层，可单测。
 */
object AiBackupCodec {

    /** 导出前脱敏：服务商 token 一律清空。 */
    fun forExport(data: AiBackupData): AiBackupData =
        data.copy(providers = data.providers.map { it.copy(apiToken = "") })

    /** 还原时强制清空 token（外来备份带 token 也丢弃）。 */
    fun providerForRestore(provider: AIProvider): AIProvider =
        provider.copy(apiToken = "")

    /**
     * 还原时本机 token 的保留判定：只在还原出的端点与本机同
     * id 服务商的端点完全一致（scheme/host/有效端口组成的
     * origin ＋ apiPath）时才保留本机 token。只按 id 保留会
     * 让外来备份把本机 token 挂到攻击者端点上，下一次 AI
     * 调用即把 token 与提示词一并送出。端点变了就留空，
     * 由用户为新端点重新填写。
     */
    fun retainedToken(restored: AIProvider, local: AIProvider?): String {
        if (local == null || local.id != restored.id) return ""
        if (local.apiToken.isEmpty()) return ""
        val sameEndpoint = originOf(restored.baseURL) != null &&
            originOf(restored.baseURL) == originOf(local.baseURL) &&
            restored.apiPath.trim('/') == local.apiPath.trim('/')
        return if (sameEndpoint) local.apiToken else ""
    }

    /** 还原行＋本机行 → 可落盘行（token 按 [retainedToken] 判定）。 */
    fun providerForRestore(restored: AIProvider, local: AIProvider?): AIProvider =
        restored.copy(apiToken = retainedToken(restored, local))

    private fun originOf(baseURL: String): String? {
        val uri = runCatching { java.net.URI(baseURL.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (uri.userInfo != null) return null
        val port = when {
            uri.port != -1 -> uri.port
            scheme == "https" -> 443
            scheme == "http" -> 80
            else -> return null
        }
        // baseURL 的路径部分同样是端点身份的一部分（请求 URL
        // 由 baseURL＋apiPath 拼成），一并纳入比对。
        val path = uri.path.orEmpty().trimEnd('/')
        return "$scheme://$host:$port$path"
    }
}
