// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

/**
 * AI 编辑面板的会话状态机（D06，纯逻辑，可单测；移植对象见 来源仓-F 的
 * KeyboardState.AiEditListening＋AiEditPanelController 的面板显隐）。
 *
 * 面板本身是独立组件（见 ui/aiedit/AiEditPanel.kt），挂在 F12 的助手
 * UI 下（挂载契约见 AiAssistantPanelHost.kt）；本状态机只管“识别→
 * 润色→回填”这一段的状态流转，不碰 View、不碰网络、不碰输入连接。
 *
 * 流转：Idle → Listening（语音指令采集中）→ Editing（识别文本已
 * 到、面板弹出待选提示词）→ Polishing（润色请求在途）→ Done（已回
 * 填）／Failed（失败、原文保留在编辑器里）；任何一步取消回 Idle。
 */
sealed interface AiEditPhase {
    /** 空闲：面板未弹出。 */
    data object Idle : AiEditPhase

    /** 语音指令采集中：正在录“怎么改这段文字”的指令。 */
    data object Listening : AiEditPhase

    /** 面板已弹出：待用户选润色提示词／点润色。 */
    data object Editing : AiEditPhase

    /** 润色请求在途。 */
    data object Polishing : AiEditPhase

    /** 已回填：润色文本已写入编辑器。 */
    data object Done : AiEditPhase

    /** 失败：原文未动，[AiEditSession.errorCode] 记原因。 */
    data object Failed : AiEditPhase
}

/**
 * 一次 AI 编辑会话：[originalText] 是待编辑的目标文本（选区／上一次
 * 语音上屏段／全文，见 [resolveEditTarget]）；[recognizedText] 是
 * 语音识别刚回来的文本（面板弹出的触发源）；[instructionText] 是
 * 语音指令识别出的“怎么改”（有指令才进 Listening→Editing 的指令
 * 编辑支，没有则走识别后直接润色支）；[polishedText] 是润色结果。
 */
data class AiEditSession(
    val originalText: String,
    val recognizedText: String? = null,
    val instructionText: String? = null,
    val selectedPresetId: String? = null,
    val polishedText: String? = null,
    val phase: AiEditPhase = AiEditPhase.Idle,
    val errorCode: String? = null,
) {
    companion object {
        /** 语音识别刚回来、面板弹出的会话：目标＝识别文本本身。 */
        fun forRecognized(recognizedText: String): AiEditSession =
            AiEditSession(
                originalText = recognizedText,
                recognizedText = recognizedText,
                phase = AiEditPhase.Editing,
            )

        /** 语音指令编辑的会话：目标是待改文本，指令稍后由识别补上。 */
        fun forVoiceInstruction(targetText: String): AiEditSession =
            AiEditSession(originalText = targetText, phase = AiEditPhase.Listening)
    }

    /** 识别文本已到、进入面板待选提示词。 */
    fun onRecognized(text: String): AiEditSession = copy(
        recognizedText = text,
        phase = AiEditPhase.Editing,
        errorCode = null,
    )

    /** 语音指令识别完成：指令文本记下，进入面板。 */
    fun onInstructionRecognized(text: String): AiEditSession = copy(
        instructionText = text,
        phase = AiEditPhase.Editing,
        errorCode = null,
    )

    /** 用户选了润色提示词（选“跳过润色”时 id 为 [SKIP_POLISH_ID]）。 */
    fun selectPreset(presetId: String): AiEditSession =
        copy(selectedPresetId = presetId, errorCode = null)

    /** 开始润色：只有 Editing 态能进 Polishing，其余态原样返回。 */
    fun startPolishing(): AiEditSession =
        if (phase == AiEditPhase.Editing) copy(phase = AiEditPhase.Polishing, errorCode = null)
        else this

    /** 润色成功：结果记下，停在 Polishing 待宿主回填（宿主回填后调 [applied]）。 */
    fun onPolished(text: String): AiEditSession =
        if (phase == AiEditPhase.Polishing) copy(polishedText = text) else this

    /** 润色失败：原文未动，原因记 [errorCode]。 */
    fun onPolishFailed(code: String): AiEditSession =
        copy(phase = AiEditPhase.Failed, errorCode = code)

    /** 宿主已把润色文本回填进编辑器。 */
    fun applied(): AiEditSession =
        if (phase == AiEditPhase.Polishing) copy(phase = AiEditPhase.Done) else this

    /** 取消／关闭面板：回空闲（原文未动）。 */
    fun dismissed(): AiEditSession =
        copy(phase = AiEditPhase.Idle, polishedText = null, errorCode = null)

    /**
     * 回填文本：润色成功取润色结果；选了“跳过润色”取原文；其余取原文。
     * 宿主按此回填——失败态不回填（调用方先查 [phase]）。
     */
    fun textToCommit(): String = when {
        selectedPresetId == SKIP_POLISH_ID -> originalText
        polishedText != null -> polishedText
        else -> originalText
    }
}

/** 编辑目标的解析结果（来源仓-F AiEditUseCase 的三路目标：选区／上次语音／全文）。 */
sealed interface EditTarget {
    /** 目标是当前选区。 */
    data class Selection(val text: String) : EditTarget

    /** 目标是上一段语音上屏文本（默认取上次语音时）。 */
    data class LastAsr(val text: String) : EditTarget

    /** 目标是当前输入框全文。 */
    data class FullText(val text: String) : EditTarget

    /** 无目标：三路都空。 */
    data object None : EditTarget
}

/**
 * 解析语音指令编辑的目标文本（纯函数，可单测）：
 * 选区非空 → 选区；否则默认取上次语音（[defaultToLastAsr]）且有上次
 * 文本 → 上次语音；否则全文非空 → 全文；三路都空 → [EditTarget.None]。
 */
fun resolveEditTarget(
    selection: String?,
    lastAsrText: String?,
    fullText: String?,
    defaultToLastAsr: Boolean = true,
): EditTarget {
    if (!selection.isNullOrBlank()) return EditTarget.Selection(selection)
    if (defaultToLastAsr && !lastAsrText.isNullOrBlank()) return EditTarget.LastAsr(lastAsrText)
    if (!fullText.isNullOrBlank()) return EditTarget.FullText(fullText)
    return EditTarget.None
}
