// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

/**
 * 语音指令编辑文本的用例（D06：选区／上次语音／全文三路目标＋语音指令＋
 * LLM 编辑＋回填；Hime
 * 原生命名，不碰 InputConnection——目标文本与指令文本由调用方
 * （F12 助手 UI／键盘侧）传入，编辑结果由调用方回填进编辑器，
 * 回填后调用方负责把结果记进回退账本 VoiceUndoLedger）。
 */
sealed interface AiEditOutcome {
    /** 编辑成功：[text] 为编辑后文本，[target] 为被改的目标。 */
    data class Edited(val text: String, val target: EditTarget) : AiEditOutcome

    /** 编辑失败：[code] 为 AiEditPolishResult 的 code／reason；原文未动。 */
    data class Failed(val code: String) : AiEditOutcome

    /** 无目标：选区、上次语音、全文三路都空。 */
    data object NoTarget : AiEditOutcome
}

class AiEditUseCase(
    private val polisher: AiEditPolisher,
    private val defaultToLastAsr: Boolean = true,
) {
    /**
     * 按语音指令编辑：先解析目标（选区＞上次语音＞全文），再调 LLM。
     * 目标为空 → [AiEditOutcome.NoTarget]；指令为空 → Failed
     * `empty_instruction`；LLM 失败／未配好 → Failed（原文未动，
     * 调用方原样保留目标文本）。
     */
    suspend fun editWithInstruction(
        selection: String?,
        lastAsrText: String?,
        fullText: String?,
        instruction: String,
    ): AiEditOutcome {
        val target = resolveEditTarget(selection, lastAsrText, fullText, defaultToLastAsr)
        if (target is EditTarget.None) return AiEditOutcome.NoTarget
        val original = when (target) {
            is EditTarget.Selection -> target.text
            is EditTarget.LastAsr -> target.text
            is EditTarget.FullText -> target.text
            is EditTarget.None -> return AiEditOutcome.NoTarget
        }
        return when (val result = polisher.polishInstruction(original, instruction)) {
            is AiEditPolishResult.Success -> AiEditOutcome.Edited(result.text, target)
            is AiEditPolishResult.Failed -> AiEditOutcome.Failed(result.code)
            is AiEditPolishResult.Unavailable -> AiEditOutcome.Failed(result.reason)
        }
    }
}

/**
 * 面板内的润色流程（D06 验收主链：识别后面板弹出→选提示词→润色→
 * 回填）：输入 [AiEditSession]，按选中提示词调 [AiEditPolisher]，
 * 返回推进后的会话。宿主按返回会话的 [AiEditSession.textToCommit]
 * 回填（Failed 态不回填，原文保留）。
 */
class AiEditPanelFlow(
    private val polisher: AiEditPolisher,
    private val selector: AiEditPromptSelector? = null,
    private val autoSelectEnabled: Boolean = false,
) {
    suspend fun polishSelected(
        session: AiEditSession,
        presets: List<AiEditPromptPreset>,
    ): AiEditSession {
        val started = session.startPolishing()
        if (started.phase != AiEditPhase.Polishing) return session
        // 自动选：仅当开关开、且用户本次未手动选过预设时跑分类；
        // 手动优先，分类失败回落手动预设（默认校对润色），永不阻塞润色。
        var selectedId = session.selectedPresetId
        if (autoSelectEnabled && selectedId == null && selector != null) {
            when (val result = selector.select(session.originalText)) {
                is PromptSelectionResult.Selected -> selectedId = result.presetId
                is PromptSelectionResult.SkipPolish ->
                    return started.selectPreset(SKIP_POLISH_ID)

                is PromptSelectionResult.Failed -> { /* 回落手动预设 */ }
            }
        }
        val resolution = resolvePolishPreset(presets, selectedId)
        val preset = when (resolution) {
            is PolishPresetResolution.Preset -> resolution.preset
            // 跳过润色：不发请求，停在 Polishing 待宿主按原文回填。
            is PolishPresetResolution.SkipPolish -> return started
        }
        return when (val result = polisher.polish(preset, session.originalText, resolution)) {
            is AiEditPolishResult.Success -> started.onPolished(result.text)
            is AiEditPolishResult.Failed -> started.onPolishFailed(result.code)
            is AiEditPolishResult.Unavailable -> started.onPolishFailed(result.reason)
        }
    }
}
