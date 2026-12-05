/* SPDX-License-Identifier: LGPL-2.1-or-later */

package com.jobeen.hime.data.ai.assistant

import com.jobeen.hime.data.ai.AssistantModes
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 常驻对话的通用工作区（S1）。
 *
 * 三路常驻模式（ask／write／translate）各一个实例，kind 即模式
 * 种类的历史命名空间。只讲解、不读文件、不提案、不改动：
 * 模型要读参考时回空结果、要提案时回 null，面板只展示回复。
 * 布局（S2）与 Rime（S3）工作区实现同一 [AssistantWorkspace]
 * 契约，各带自己的读与提案，不与这里并存第二套对话层。
 */
class AssistantGeneralWorkspace(
    private val mode: AssistantModes.Mode,
) : AssistantWorkspace {
    override val kind: String = when (mode.kind) {
        AssistantModes.Kind.ASK -> "ask"
        AssistantModes.Kind.WRITE -> "write"
        AssistantModes.Kind.TRANSLATE -> "translate"
    }

    override suspend fun capture(): AssistantSnapshot = AssistantSnapshot(
        target = "assistant:$kind",
        fingerprint = "general",
        context = buildJsonObject {
            put("kind", kind)
            put("mode", mode.id)
        },
    )

    override suspend fun isCurrent(snapshot: AssistantSnapshot): Boolean =
        snapshot.target == "assistant:$kind"

    override suspend fun systemPrompt(): String = mode.systemPrompt

    override suspend fun read(requests: JsonArray, snapshot: AssistantSnapshot): JsonObject =
        buildJsonObject {
            put("error", "reads not supported in general conversation")
        }

    override suspend fun propose(response: JsonObject, snapshot: AssistantSnapshot): AssistantProposal? = null
}
