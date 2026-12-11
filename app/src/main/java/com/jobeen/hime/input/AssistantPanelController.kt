// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.app.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.jobeen.hime.data.ai.AssistantEngineSelector
import com.jobeen.hime.base.speech.VoiceUndoLedger
import com.jobeen.hime.data.ai.AssistantModes
import com.jobeen.hime.data.ai.AssistantPanelState
import com.jobeen.hime.data.ai.AssistantPanelStateMachine
import com.jobeen.hime.data.ai.AssistantPrefs
import com.jobeen.hime.data.ai.AssistantTab
import com.jobeen.hime.data.ai.assistant.AssistantConversationState
import com.jobeen.hime.data.ai.assistant.AssistantGeneralWorkspace
import com.jobeen.hime.data.ai.edit.AiAssistantPanelHost
import com.jobeen.hime.data.ai.edit.AiEditPanelFlow
import com.jobeen.hime.data.ai.edit.AiEditPromptSelector
import com.jobeen.hime.data.ai.edit.AiEditPanelRegistry
import com.jobeen.hime.data.ai.edit.AiEditPhase
import com.jobeen.hime.data.ai.edit.AiEditPolisher
import com.jobeen.hime.data.ai.edit.AiEditPrefs
import com.jobeen.hime.data.ai.edit.AiEditSession
import com.jobeen.hime.data.ai.edit.BUILTIN_POLISH_PRESETS
import com.jobeen.hime.ui.aiedit.AiEditPanel
import com.jobeen.hime.data.ai.ByokCloudEngine
import com.jobeen.hime.data.ai.EngineResult
import com.jobeen.hime.data.ai.LegacyEndpointEngine
import com.jobeen.hime.data.ai.LocalLlmEngine
import com.jobeen.hime.data.ai.OfflineTranslator
import com.jobeen.hime.data.ai.OnlineTranslator
import com.jobeen.hime.data.ai.OkHttpTranslationHttp
import com.jobeen.hime.data.ai.TranslationResult
import com.jobeen.hime.data.ai.TranslationRouter
import com.jobeen.hime.data.ai.AiDataSource
import com.jobeen.hime.data.merge.Assistant
import com.jobeen.hime.input.panel.AssistantConversationPanel
import com.jobeen.hime.input.panel.AssistantPanelContent
import com.jobeen.hime.input.panel.AssistantPanelEvent
import com.jobeen.hime.skin.diag.DiagLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * F12 助手面板控制器：弹窗生命周期＋引擎调度＋结果回填。
 *
 * 挂载形态：弹窗经 [ImeInputMethodService.showDialog] 挂在键盘窗口 token 上；
 * 只处理显式传入的文字（触发词上下文／选中文字／面板输入），
 * 绝不读剪贴板、绝不读周围正文。
 *
 * 两条入口：
 * - 触发词（[showForTrigger]）：窄链命中后弹面板并立即开跑；窄链的
 *   旧端点优先（老配置行为不变），否则走 BYOK 云端；未配任何引擎时
 *   面板显示未配置态，绝不联网。确认上屏走 [commitText]；取消／
 *   失败／面板打不开时提交原文，不吞输入。
 * - 选中文字（[showForSelection]）：工具栏入口，选中文字预填进输入框，
 *   不跑自动任务，等用户点“运行”；取消只关面板，不提交任何文字。
 *
 * 回填守卫：触发词路径在结果到达与确认上屏时两次复检会话纪元
 *（[epochIsCurrent]），切框／切会话丢弃结果，杜绝错位上屏。
 */
class AssistantPanelController(
    private val service: ImeInputMethodService,
    private val scope: CoroutineScope,
    private val repository: AiDataSource,
    /** 窄链旧端点（MergeWiring.assistantEndpoint），空＝未配置。 */
    private val legacyEndpoint: () -> String,
    /** 结果／原文回填（触发词路径走 KeyActionHandler.commitOrPair，选中路径走面板 listener）。 */
    private val commitText: (String) -> Unit,
    private val onlineTranslator: OnlineTranslator = OnlineTranslator(OkHttpTranslationHttp()),
) : AiAssistantPanelHost {
    private var dialog: AlertDialog? = null
    private var runJob: Job? = null
    private var stateHolder: MutableState<AssistantPanelState>? = null

    /** 多轮对话持有者（按 kind 分：ask／write／translate），控制器存活期常驻，历史随之常驻。 */
    private val conversationStates = mutableMapOf<String, AssistantConversationState>()
    /** 切进多轮对话前最后一次 F12 面板状态，用于“返回”。 */
    private var lastF12State: AssistantPanelState? = null

    /** 语音编辑面板（D06 宿主实现）：会话持有者与弹窗。 */
    private var editSessionHolder: MutableState<AiEditSession>? = null
    private var editDialog: AlertDialog? = null
    private var editPolishJob: Job? = null

    init {
        // D06：恒注册为语音编辑宿主；面板总开关在弹出时复查
        // （设置页切换即时生效，不必等服务重建）。最后一次注册胜出。
        // 控制器无 destroy 钩子——服务存活期即注册期。
        AiEditPanelRegistry.register(this)
    }

    /** 触发词上下文（确认上屏时复检纪元用）；选中路径为空。 */
    private var triggerOriginal: String? = null
    private var epochIsCurrent: ((Long) -> Boolean)? = null

    /** 面板能否弹出：键盘窗口 token 缺失时 showDialog 会静默放弃，调用方据此走直填回退。 */
    fun canShow(): Boolean = service.canShowDialog()

    /**
     * 触发词入口：弹面板并立即按窄链意图开跑。
     * 返回 false 表示面板没能弹出（调用方走旧直填路径）。
     */
    fun showForTrigger(
        intent: Assistant.Intent,
        contextText: String,
        originalText: String,
        epochCapture: () -> Long,
        epochIsCurrent: (Long) -> Boolean,
    ): Boolean {
        if (!canShow()) return false
        val mode = AssistantModes.forNarrowIntent(intent)
        val tab = if (intent == Assistant.Intent.TRANSLATE) AssistantTab.TRANSLATE else AssistantTab.HELP_WRITE
        val state = AssistantPanelStateMachine.initial(
            tab = tab,
            input = contextText,
            focusToken = epochCapture(),
            // VA-N1：从上次模式起；触发词意图的模式在下方 .copy 里覆盖。
            writeModeId = AssistantPrefs.getLastWriteMode(service),
            askModeId = AssistantPrefs.getLastAskMode(service),
        ).let {
            // 翻译意图进翻译页签（源自动、目标中文）；其余意图进帮写页签并选中对应模式。
            if (tab == AssistantTab.TRANSLATE) {
                it.copy(sourceLang = "auto", targetLang = "zh-Hans")
            } else {
                it.copy(writeModeId = mode.id)
            }
        }
        triggerOriginal = originalText
        this.epochIsCurrent = epochIsCurrent
        show(state)
        run(state, preferLegacyFirst = true)
        return true
    }

    /** 选中文字入口：预填输入框，不自动开跑；取消只关面板。 */
    fun showForSelection(selectedText: String, tab: AssistantTab = AssistantTab.HELP_WRITE): Boolean {
        if (!canShow()) return false
        triggerOriginal = null
        epochIsCurrent = null
        val state = AssistantPanelStateMachine.initial(
            tab = tab,
            input = selectedText,
            focusToken = 0L,
            // VA-N1：从上次模式起（无历史时 AssistantPrefs 即回常量默认）。
            writeModeId = AssistantPrefs.getLastWriteMode(service),
            askModeId = AssistantPrefs.getLastAskMode(service),
        )
        show(state)
        return true
    }

    /** 关闭面板并取消在途任务（离态收口／新面板顶替时调）。 */
    fun cancel() {
        runJob?.cancel()
        runJob = null
        val old = dialog
        dialog = null
        stateHolder = null
        old?.dismiss()
    }

    /** 切进多轮对话：F12 面板状态留着，同一弹窗换内容，返回即恢复。 */
    fun showConversation() {
        val current = stateHolder?.value ?: return
        lastF12State = current
        val mode = when (current.tab) {
            AssistantTab.HELP_WRITE ->
                AssistantModes.byId(current.writeModeId)
                    ?: AssistantModes.helpWriteDefaultMode()
            AssistantTab.ASK_AI ->
                AssistantModes.byId(current.askModeId)
                    ?: AssistantModes.defaultMode()
            AssistantTab.TRANSLATE -> AssistantModes.aiTranslateModeFor(current.targetLang)
        }
        val workspace = AssistantGeneralWorkspace(mode)
        val holder = conversationStates.getOrPut(workspace.kind) {
            AssistantConversationState.create(service, scope, workspace)
        }
        cancel()
        val composeView = ComposeView(service).apply {
            setContent {
                MaterialTheme {
                    AssistantConversationPanel(holder, onBack = { backToAssistant() })
                }
            }
        }
        val created = AlertDialog.Builder(service).setView(composeView).setCancelable(true).create()
        dialog = created
        service.showDialog(created, onDismiss = { if (dialog === created) cancel() })
    }

    private fun backToAssistant() {
        val state = lastF12State ?: return
        cancel()
        show(state)
    }

    // ---- D06 语音编辑宿主（AiAssistantPanelHost）----

    override fun showAiEditPanel(session: AiEditSession) {
        // 面板总开关关时不弹面板，识别文本照常上屏（设置页即时切换）。
        if (!AiEditPrefs.isPanelEnabled(service)) return
        if (!canShow()) return
        editPolishJob?.cancel()
        val holder = mutableStateOf(session)
        editSessionHolder = holder
        val flow = AiEditPanelFlow(
            AiEditPolisher(repository),
            AiEditPromptSelector(repository),
            AiEditPrefs.isAutoSelectPreset(service),
        )
        val composeView = ComposeView(service).apply {
            setContent {
                MaterialTheme {
                    AiEditPanel(
                        session = holder.value,
                        presets = BUILTIN_POLISH_PRESETS,
                        onPresetSelected = { id -> holder.value = holder.value.selectPreset(id) },
                        onPolish = {
                            val started = holder.value.startPolishing()
                            holder.value = started
                            editPolishJob?.cancel()
                            editPolishJob = scope.launch {
                                holder.value = flow.polishSelected(started, BUILTIN_POLISH_PRESETS)
                            }
                        },
                        onApply = { text -> applyEditResult(holder.value, text) },
                        onDismiss = { hideAiEditPanel() },
                    )
                }
            }
        }
        val created = AlertDialog.Builder(service).setView(composeView).setCancelable(true).create()
        editDialog = created
        service.showDialog(created, onDismiss = {
            if (editDialog === created) {
                editDialog = null
                editSessionHolder = null
            }
        })
    }

    override fun hideAiEditPanel() {
        editPolishJob?.cancel()
        editPolishJob = null
        val old = editDialog
        editDialog = null
        editSessionHolder = null
        old?.dismiss()
    }

    /**
     * 语音编辑回填（守卫替换）：先核对目标文本仍在原处再替换，
     * 目标移位／选区已变时不动编辑器；成功后记入撤销账本。
     */
    private fun applyEditResult(session: AiEditSession, text: String) {
        if (session.phase == AiEditPhase.Failed) return
        val original = session.originalText
        val ic = service.currentInputConnection
        val selected = try {
            ic?.getSelectedText(0)?.toString()
        } catch (_: Exception) {
            null
        }
        val before = try {
            ic?.getTextBeforeCursor(original.length, 0)?.toString()
        } catch (_: Exception) {
            null
        }
        val replaced = when {
            ic == null -> false
            selected != null && selected == original -> {
                // 选区目标：commitText 直接替换选区。
                commitText(text)
                true
            }
            before == original -> {
                ic.deleteSurroundingText(original.length, 0)
                commitText(text)
                true
            }
            else -> false
        }
        if (replaced) {
            VoiceUndoLedger.recordCommittedSegment(text)
            editSessionHolder?.value = session.applied()
        }
        hideAiEditPanel()
    }

    private fun show(initial: AssistantPanelState) {
        cancel()
        // P1-3：在线翻译一次性提示的已展示状态随面板创建读入。
        val holder = mutableStateOf(
            initial.copy(
                translateOnlineNoticeShown = runCatching {
                    AssistantPrefs.isTranslateOnlineNoticeShown(service)
                }.getOrDefault(false),
            ),
        )
        stateHolder = holder
        val composeView = ComposeView(service).apply {
            setContent {
                MaterialTheme {
                    AssistantPanelContent(
                        state = holder.value,
                        onEvent = { event -> handleEvent(event) },
                    )
                }
            }
        }
        val created = AlertDialog.Builder(service)
            .setView(composeView)
            .setCancelable(true)
            .create()
        dialog = created
        service.showDialog(created, onDismiss = {
            if (dialog === created) cancel()
        })
    }

    private fun update(transform: (AssistantPanelState) -> AssistantPanelState) {
        val holder = stateHolder ?: return
        holder.value = transform(holder.value)
    }

    private fun handleEvent(event: AssistantPanelEvent) {
        when (event) {
            is AssistantPanelEvent.SelectTab -> {
                update { AssistantPanelStateMachine.selectTab(it, event.tab) }
            }
            is AssistantPanelEvent.SelectWriteMode -> {
                update { AssistantPanelStateMachine.selectWriteMode(it, event.modeId) }
                persistModes()
            }
            is AssistantPanelEvent.SelectAskMode -> {
                update { AssistantPanelStateMachine.selectAskMode(it, event.modeId) }
                persistModes()
            }
            is AssistantPanelEvent.SetInput -> {
                update { AssistantPanelStateMachine.setInput(it, event.text) }
            }
            is AssistantPanelEvent.SelectVendor -> {
                update { AssistantPanelStateMachine.selectVendor(it, event.vendorId) }
                runCatching {
                    AssistantPrefs.setTranslateVendor(service, stateHolder?.value?.vendorId.orEmpty())
                }
            }
            AssistantPanelEvent.DismissTranslateNotice -> {
                // P1-3：在线翻译一次性提示已读，记偏好后本面板即隐藏。
                runCatching { AssistantPrefs.setTranslateOnlineNoticeShown(service) }
                update { it.copy(translateOnlineNoticeShown = true) }
            }
            is AssistantPanelEvent.SelectLanguages -> {
                update { AssistantPanelStateMachine.selectLanguages(it, event.source, event.target) }
                runCatching {
                    val s = stateHolder?.value ?: return@runCatching
                    AssistantPrefs.setTranslateLanguages(service, s.sourceLang, s.targetLang)
                }
            }
            AssistantPanelEvent.Run -> {
                val state = stateHolder?.value ?: return
                run(state, preferLegacyFirst = false)
            }
            AssistantPanelEvent.ConfirmInsert -> confirmInsert()
            AssistantPanelEvent.OpenConversation -> showConversation()
            AssistantPanelEvent.Cancel -> cancelWithFallback()
        }
    }

    private fun persistModes() {
        runCatching {
            val s = stateHolder?.value ?: return@runCatching
            AssistantPrefs.setLastWriteMode(service, s.writeModeId)
            AssistantPrefs.setLastAskMode(service, s.askModeId)
        }
    }

    /** 确认上屏：token／纪元复检通过才提交，否则丢弃不脏写。 */
    private fun confirmInsert() {
        val state = stateHolder?.value ?: return
        val epochCheck = epochIsCurrent
        if (epochCheck != null && !epochCheck(state.focusToken)) {
            DiagLog.w("assistant", "panel_stale_dropped", emptyMap())
            cancel()
            return
        }
        val text = AssistantPanelStateMachine.confirmInsert(state, state.focusToken) ?: return
        // 触发词路径：确认后原文已被结果替代，不再补提交原文。
        triggerOriginal = null
        cancel()
        commitText(text)
    }

    /**
     * 取消：触发词路径提交原文（不吞输入，与旧失败回退一致）；
     * 选中路径只关面板。
     */
    private fun cancelWithFallback() {
        val original = triggerOriginal
        triggerOriginal = null
        cancel()
        if (original != null) commitText(original)
    }

    private fun run(state: AssistantPanelState, preferLegacyFirst: Boolean) {
        val errorCode = AssistantPanelStateMachine.validate(state)
        if (errorCode != null) {
            update { AssistantPanelStateMachine.applyError(it, errorCode) }
            return
        }
        runJob?.cancel()
        update { AssistantPanelStateMachine.beginRun(it) }
        val snapshot = stateHolder?.value ?: state
        runJob = scope.launch {
            val outcome = withContext(Dispatchers.IO) { execute(snapshot, preferLegacyFirst) }
            // 结果到达时复检纪元：触发词路径切框／切会话丢弃，不弹过期预览。
            val check = epochIsCurrent
            if (check != null && !check(snapshot.focusToken)) {
                DiagLog.w("assistant", "panel_stale_dropped", emptyMap())
                cancel()
                return@launch
            }
            update {
                when (outcome) {
                    is RunOutcome.Engine -> when (val r = outcome.result) {
                        is EngineResult.Ok -> AssistantPanelStateMachine.applyResult(it, r.text)
                        is EngineResult.Fail -> AssistantPanelStateMachine.applyError(it, r.code, r.message)
                    }
                    is RunOutcome.Translation -> when (val r = outcome.result) {
                        is TranslationResult.Ok -> AssistantPanelStateMachine.applyResult(it, r.text)
                        is TranslationResult.Fail -> AssistantPanelStateMachine.applyError(it, r.code, r.message)
                    }
                }
            }
        }
    }

    private suspend fun execute(
        state: AssistantPanelState,
        preferLegacyFirst: Boolean,
    ): RunOutcome {
        return when (state.tab) {
            AssistantTab.HELP_WRITE, AssistantTab.ASK_AI -> {
                // 默认模式 id 在注册表内必存在；万一查无则走与引擎
                // 缺失同一条失败回落，不崩溃。
                val mode = state.currentMode() ?: AssistantModes.byId(AssistantModes.DEFAULT_MODE_ID)
                    ?: return RunOutcome.Engine(
                        EngineResult.Fail(unavailableCode(), ""),
                    )
                val engine = selectEngine(preferLegacyFirst) ?: return RunOutcome.Engine(
                    EngineResult.Fail(unavailableCode(), ""),
                )
                RunOutcome.Engine(engine.complete(mode.systemPrompt, state.input))
            }
            AssistantTab.TRANSLATE -> when (TranslationRouter.resolve(state.vendorId)) {
                TranslationRouter.Route.OFFLINE -> {
                    // F12b：支持的设备上首次离线翻译前把引擎换成 Foxlet
                    //（幂等；不支持的设备保持短语手册，不初始化 Foxlet）。
                    OfflineTranslator.ensureFoxletEngine(service)
                    RunOutcome.Translation(
                        OfflineTranslator.translate(state.input, state.sourceLang, state.targetLang),
                    )
                }
                TranslationRouter.Route.AI -> {
                    val engine = selectEngine(preferLegacyFirst) ?: return RunOutcome.Engine(
                        EngineResult.Fail(unavailableCode(), ""),
                    )
                    val systemPrompt = AssistantModes.aiTranslateSystemPrompt(state.targetLang)
                    RunOutcome.Engine(engine.complete(systemPrompt, state.input))
                }
                TranslationRouter.Route.ONLINE ->
                    RunOutcome.Translation(
                        onlineTranslator.translate(state.vendorId, state.input, state.sourceLang, state.targetLang),
                    )
            }
        }
    }

    private suspend fun selectEngine(preferLegacyFirst: Boolean): com.jobeen.hime.data.ai.AssistantEngine? {
        val byok = ByokCloudEngine(repository)
        val local = LocalLlmEngine(AssistantPrefs.getLocalModelDir(service))
        val legacy = LegacyEndpointEngine(legacyEndpoint())
        if (preferLegacyFirst) {
            if (legacy.availability() is com.jobeen.hime.data.ai.EngineAvailability.Available) return legacy
        }
        val preference = runCatching { AssistantPrefs.getEnginePreference(service) }
            .getOrDefault(com.jobeen.hime.data.ai.EnginePreference.CLOUD)
        return AssistantEngineSelector.select(preference, byok, local, legacy)
    }

    private suspend fun unavailableCode(): String {
        val byok = ByokCloudEngine(repository)
        val local = LocalLlmEngine(AssistantPrefs.getLocalModelDir(service))
        val legacy = LegacyEndpointEngine(legacyEndpoint())
        return AssistantEngineSelector.unavailableCode(byok, local, legacy)
    }

    /** execute 的返回：引擎结果与翻译结果二选一。 */
    private sealed interface RunOutcome {
        data class Engine(val result: EngineResult) : RunOutcome
        data class Translation(val result: TranslationResult) : RunOutcome
    }
}
