/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import androidx.compose.runtime.Composable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * 助手对话层的工作区契约（F12 没有对应件，来源接口是唯一一套）。
 *
 * 对话层只管“问—读—提案—应用”这一段状态机，不直接改文件或布局：
 * 读是只读的、提案是脱离编辑器的预览，只有用户在面板里明确点
 * “应用”后，工作区自己的 [AssistantProposal.apply] 才执行。
 */
data class AssistantSnapshot(
    val target: String,
    val fingerprint: String,
    val context: JsonObject,
    /** 重开可能丢掉选中的检查键；绝对操作仍绑定完整来源。 */
    val recoveryFingerprint: String = fingerprint,
)

/** 一份已校验的提案。只有宿主回调能在用户确认后应用它。 */
data class AssistantProposal(
    val summary: String,
    val diff: String,
    /** Compose 预览（来源是 View，Hime 面板是 Compose，不双份 UI）。 */
    val preview: (@Composable () -> Unit)? = null,
    /** 可选的精确基准检查：撤销后重应用这份最后审阅的提案时用。 */
    val canReapply: (suspend () -> Boolean)? = null,
    val apply: suspend () -> String,
)

/** 通用对话层没有文件或布局的改动能力；改动只活在各工作区里。 */
interface AssistantWorkspace {
    /** 稳定历史命名空间；各路工作区绝不共用一份对话记录。 */
    val kind: String
    suspend fun capture(): AssistantSnapshot
    /** 恢复时不得为重建预览而提交可编辑控件。 */
    suspend fun captureForRestore(): AssistantSnapshot = capture()
    suspend fun isCurrent(snapshot: AssistantSnapshot): Boolean
    suspend fun systemPrompt(): String
    /** 只解释本工作区内的有界只读请求。 */
    suspend fun read(requests: JsonArray, snapshot: AssistantSnapshot): JsonObject
    /** 校验整份回复、构造脱离的预览，不写任何东西。 */
    suspend fun propose(response: JsonObject, snapshot: AssistantSnapshot): AssistantProposal?
}
