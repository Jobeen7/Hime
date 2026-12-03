// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import com.jobeen.hime.base.speech.SpeechUiBridge

/**
 * AI 编辑面板的挂载契约（D06）。
 *
 * 背景：F12（助手 UI）已合入；宿主待实现 [AiAssistantPanelHost]
 * 并 register（按 N04 排期）。本批不猜 F12 的实现形状、不在
 * 分支里复写一份助手 UI。面板做成独立组件
 * （ui/aiedit/AiEditPanel.kt＋本包的状态机／润色器／历史重跑），
 * 挂在 F12 的助手 UI 下，挂载点就是这里：
 *
 * 1. [AiAssistantPanelHost]：F12 的助手 UI 实现此接口（渲染面板、
 *    回填进编辑器、回填后记回退账本），调 [AiEditPanelRegistry.register]
 *    登记；面板关闭／助手 UI 销毁时调 [AiEditPanelRegistry.unregister]。
 * 2. [AiEditPanelRegistry]：面板入口注册点。登记后，语音识别结算
 *    落屏时 [SpeechUiBridge.onRecognizedText] 被触发，注册表把识别
 *    文本包成 [AiEditSession.forRecognized] 交给 host 弹面板；未登记
 *    时桥上无回调，识别链零行为变化（文本照常上屏）。
 * 3. 润色执行：host 内用 [AiEditPolisher]＋[AiEditPanelFlow]（本包
 *    已提供，host 自备 AiDataSource／AiChatClient 实例——与
 *    AiSettingsScreen 取仓库的方式一致，不由注册表代建）；回填文本
 *    取会话的 [AiEditSession.textToCommit]，回填失败／取消时原文
 *    不动；回填成功后 host 把回填文本记进 VoiceUndoLedger（与
 *    SherpaSpeechClient 的登记口径一致），以便 `qq/` 退回。
 * 4. 面板总开关：host 在 register 前查 [AiEditPrefs.isPanelEnabled]，
 *    关了就不登记；识别后不弹面板，识别文本照常上屏。
 * 5. 语音指令编辑入口（BiBi 的 AiEditListening 支）：F12 在助手 UI
 *    里放入口，点后调 [AiEditPanelRegistry.openVoiceEdit]（目标文本
 *    由 host 按 [resolveEditTarget] 解析：选区＞上次语音
 *    [com.jobeen.hime.base.speech.VoiceUndoLedger.lastCommittedSegment]
 *    ＞全文），指令识别回来后 host 调会话的
 *    [AiEditSession.onInstructionRecognized] 再走 [AiEditUseCase]。
 */
interface AiAssistantPanelHost {
    /** 弹 AI 编辑面板（会话已是 Editing 态，含识别文本与目标文本）。 */
    fun showAiEditPanel(session: AiEditSession)

    /** 收 AI 编辑面板。 */
    fun hideAiEditPanel()
}

object AiEditPanelRegistry {
    private var host: AiAssistantPanelHost? = null

    /** 强持桥回调（SpeechUiBridge 的槽位是弱引用，见 WeakProperty）。 */
    private var recognizedCallback: ((String) -> Unit)? = null

    /**
     * 登记面板宿主（F12 的助手 UI 在创建时调一次）：此后语音识别
     * 结算落屏即触发弹面板。重复登记以后一次为准。
     */
    fun register(host: AiAssistantPanelHost) {
        this.host = host
        val callback: (String) -> Unit = { text -> showForRecognized(text) }
        recognizedCallback = callback
        SpeechUiBridge.onRecognizedText = callback
    }

    /** 注销面板宿主：桥回调一并清掉，识别链恢复无面板形态。 */
    fun unregister() {
        host = null
        recognizedCallback = null
        SpeechUiBridge.onRecognizedText = null
    }

    fun currentHost(): AiAssistantPanelHost? = host

    /**
     * 识别文本已结算落屏：有宿主时弹面板并返回 true；无宿主返回
     * false（调用方不做任何事，文本已在编辑器里）。
     */
    fun showForRecognized(text: String): Boolean {
        val host = host ?: return false
        if (text.isBlank()) return false
        host.showAiEditPanel(AiEditSession.forRecognized(text))
        return true
    }

    /** 语音指令编辑入口：有宿主时以目标文本弹 Listening 态面板。 */
    fun openVoiceEdit(targetText: String): Boolean {
        val host = host ?: return false
        if (targetText.isBlank()) return false
        host.showAiEditPanel(AiEditSession.forVoiceInstruction(targetText))
        return true
    }

    fun hide() {
        host?.hideAiEditPanel()
    }
}
