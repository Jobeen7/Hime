// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

/**
 * F12 助手面板状态机（纯函数，可单测；不碰 Android、不联网）。
 *
 * 零读屏原则：
 * 面板只处理用户在面板输入框里 typed／粘贴的文字，或调用方显式传入的
 * 选中文字；绝不读剪贴板、绝不读周围正文、绝不读聊天记录。
 * 回填守卫：结果只在焦点 token 与当前 token 一致时才允许上屏
 *（与 token 思想一致），过期结果丢弃不脏写。
 */
enum class AssistantTab { HELP_WRITE, ASK_AI, TRANSLATE }

enum class AssistantPhase { IDLE, WORKING, PREVIEW, ERROR }

data class AssistantPanelState(
    val tab: AssistantTab = AssistantTab.HELP_WRITE,
    /** 帮写页签当前模式（WRITE 类）。 */
    val writeModeId: String = AssistantModes.HELP_WRITE_DEFAULT_MODE_ID,
    /** 问 AI 页签当前模式（ASK 类）。 */
    val askModeId: String = AssistantModes.DEFAULT_MODE_ID,
    val input: String = "",
    /** 翻译页签：服务商 id（在线 5 家／ai，见 [TranslationRouter]）。 */
    val vendorId: String = TranslationVendor.MICROSOFT.id,
    val sourceLang: String = "auto",
    val targetLang: String = "en",
    val phase: AssistantPhase = AssistantPhase.IDLE,
    val result: String = "",
    /** 失败稳定码（no_provider／missing_token／no_model／no_endpoint／network／http／
     * empty_result／empty_input／invalid_input／local_engine_missing）。 */
    val errorCode: String? = null,
    val errorMessage: String = "",
    /** 在线翻译一次性提示是否已展示过（面板创建时从偏好读入）。 */
    val translateOnlineNoticeShown: Boolean = false,
    /** 焦点 token：创建面板时由调用方传入；上屏前复检。 */
    val focusToken: Long = 0L,
) {
    /** 当前页签正在用的模式（翻译页签无模式，返回 null）。 */
    fun currentMode(): AssistantModes.Mode? = when (tab) {
        AssistantTab.HELP_WRITE -> AssistantModes.byId(writeModeId)
        AssistantTab.ASK_AI -> AssistantModes.byId(askModeId)
        AssistantTab.TRANSLATE -> null
    }
}

object AssistantPanelStateMachine {
    const val MAX_INPUT = 4000

    /**
     * VA-N1：新面板从上次模式起（调用方从 [AssistantPrefs] 读回
     * getLastWriteMode/getLastAskMode 后传入；无历史时即常量默认）。
     * 传入的 id 须是注册表内对应种类的模式，否则回落常量默认
     * （偏好里存量 id 可能在版本更替后失效，不因此建坏状态）。
     * 状态机本身保持纯函数，不碰 Android、不读偏好。
     */
    fun initial(
        tab: AssistantTab,
        input: String = "",
        focusToken: Long = 0L,
        vendorId: String = TranslationVendor.MICROSOFT.id,
        sourceLang: String = "auto",
        targetLang: String = "en",
        writeModeId: String = AssistantModes.HELP_WRITE_DEFAULT_MODE_ID,
        askModeId: String = AssistantModes.DEFAULT_MODE_ID,
    ): AssistantPanelState = AssistantPanelState(
        tab = tab,
        writeModeId = validModeId(writeModeId, AssistantModes.Kind.WRITE)
            ?: AssistantModes.HELP_WRITE_DEFAULT_MODE_ID,
        askModeId = validModeId(askModeId, AssistantModes.Kind.ASK)
            ?: AssistantModes.DEFAULT_MODE_ID,
        input = input.take(MAX_INPUT),
        focusToken = focusToken,
        // 存量偏好可能指向已删的离线翻译，未知 id 回落默认在线服务商。
        vendorId = vendorId.takeIf { id -> TranslationRouter.VENDOR_OPTIONS.any { it.first == id } }
            ?: TranslationVendor.MICROSOFT.id,
        sourceLang = sourceLang,
        targetLang = targetLang,
    )

    private fun validModeId(modeId: String, kind: AssistantModes.Kind): String? {
        val mode = AssistantModes.byId(modeId) ?: return null
        return if (mode.kind == kind) modeId else null
    }

    fun selectTab(state: AssistantPanelState, tab: AssistantTab): AssistantPanelState {
        if (state.tab == tab) return state
        // 切页签即放弃在途结果：不把帮写的结果带进翻译页。
        return state.copy(tab = tab, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    fun selectWriteMode(state: AssistantPanelState, modeId: String): AssistantPanelState {
        val mode = AssistantModes.byId(modeId) ?: return state
        if (mode.kind != AssistantModes.Kind.WRITE) return state
        if (state.writeModeId == modeId) return state
        return state.copy(writeModeId = modeId, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    fun selectAskMode(state: AssistantPanelState, modeId: String): AssistantPanelState {
        val mode = AssistantModes.byId(modeId) ?: return state
        if (mode.kind != AssistantModes.Kind.ASK) return state
        if (state.askModeId == modeId) return state
        return state.copy(askModeId = modeId, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    fun setInput(state: AssistantPanelState, input: String): AssistantPanelState {
        val taken = input.take(MAX_INPUT)
        if (taken == state.input) return state
        return state.copy(input = taken, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    fun selectVendor(state: AssistantPanelState, vendorId: String): AssistantPanelState {
        val known = TranslationRouter.VENDOR_OPTIONS.any { it.first == vendorId }
        if (!known || state.vendorId == vendorId) return state
        return state.copy(vendorId = vendorId, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    fun selectLanguages(state: AssistantPanelState, source: String, target: String): AssistantPanelState {
        if (!TranslationLanguages.isSupported(source) || !TranslationLanguages.isSupported(target)) return state
        if (state.sourceLang == source && state.targetLang == target) return state
        return state.copy(sourceLang = source, targetLang = target, phase = AssistantPhase.IDLE, result = "", errorCode = null, errorMessage = "")
    }

    /** 输入校验：通过返回 null，否则返回错误码。 */
    fun validate(state: AssistantPanelState): String? {
        if (state.input.isBlank()) return "empty_input"
        if (state.tab == AssistantTab.TRANSLATE) {
            TranslationProtocol.validate(state.input, state.sourceLang, state.targetLang)?.let { return "invalid_input" }
        }
        return null
    }

    fun beginRun(state: AssistantPanelState): AssistantPanelState =
        state.copy(phase = AssistantPhase.WORKING, result = "", errorCode = null, errorMessage = "")

    fun applyResult(state: AssistantPanelState, result: String): AssistantPanelState {
        val cleaned = result.trim()
        if (cleaned.isEmpty()) {
            return state.copy(phase = AssistantPhase.ERROR, result = "", errorCode = "empty_result", errorMessage = "没有生成结果")
        }
        return state.copy(phase = AssistantPhase.PREVIEW, result = cleaned, errorCode = null, errorMessage = "")
    }

    fun applyError(state: AssistantPanelState, code: String, message: String = ""): AssistantPanelState =
        state.copy(phase = AssistantPhase.ERROR, result = "", errorCode = code, errorMessage = message)

    /**
     * 确认上屏：仅当处于 PREVIEW 且焦点 token 与当前一致时返回结果；
     * 否则返回 null（调用方不提交、不丢字）。
     */
    fun confirmInsert(state: AssistantPanelState, currentFocusToken: Long): String? {
        if (state.phase != AssistantPhase.PREVIEW) return null
        if (state.focusToken != currentFocusToken) return null
        if (state.result.isBlank()) return null
        return state.result
    }
}
