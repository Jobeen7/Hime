package com.jobeen.hime.input.panel

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager as SystemClipboardManager
import android.content.Context
import com.jobeen.hime.R
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.ai.AiInstructionContext
import com.jobeen.hime.data.ai.AiInstructionRunner
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.ai.AiStreamEvent
import com.jobeen.hime.data.database.AIInstruction
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.database.ClipboardGroup
import com.jobeen.hime.data.clipboard.ClipboardCapsule
import com.jobeen.hime.data.clipboard.ClipboardSuggestionTimeout
import com.jobeen.hime.data.manager.ClipboardManager
import com.jobeen.hime.data.clipboard.sync.ClipExtractEngine
import com.jobeen.hime.data.clipboard.sync.ClipExtractMatch
import com.jobeen.hime.data.merge.ClipboardChunker
import com.jobeen.hime.data.manager.PhraseManager
import com.jobeen.hime.data.manager.takeCodePoints
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.data.manager.RareCharPolicy
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.data.EngineMessage.Candidate
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.input.AssistantPanelController
import com.jobeen.hime.input.InputFieldKey
import com.jobeen.hime.input.InputKeyGate
import com.jobeen.hime.input.isSensitiveInputType
import com.jobeen.hime.input.panel.component.CandidateGridView
import com.jobeen.hime.input.panel.component.ClipboardView
import com.jobeen.hime.input.panel.component.ClipboardTab
import com.jobeen.hime.input.panel.component.CommandPanelView
import com.jobeen.hime.input.panel.component.ConfirmOverlay
import com.jobeen.hime.input.panel.component.PerformancePanelView
import com.jobeen.hime.input.panel.component.TextEditView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.component.MenuGridView
import com.jobeen.hime.input.panel.ComposingRenderer
import com.jobeen.hime.input.panel.state.ComposingStateRender
import com.jobeen.hime.input.panel.state.CommandPanelStateRender
import com.jobeen.hime.input.panel.state.CopyStateRender
import com.jobeen.hime.input.panel.state.IdleStateRender
import com.jobeen.hime.input.panel.toolbar.ToolbarRenderer
import com.jobeen.hime.input.panel.toolbar.ToolbarRendererResources
import com.jobeen.hime.input.panel.state.IStateRender
import com.jobeen.hime.input.panel.state.MenuStateRender
import com.jobeen.hime.input.panel.state.PerformanceStateRender
import com.jobeen.hime.input.panel.state.ClipboardStateRender
import com.jobeen.hime.input.panel.state.PredictionStateRender
import com.jobeen.hime.input.panel.state.StateRenderContext
import com.jobeen.hime.input.panel.state.TextEditingStateRender
import com.jobeen.hime.base.util.appScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** 显示模式展开/收起动作（纯决策）。 */
internal enum class DisplayModeAction { NONE, EXPAND, COLLAPSE }

/**
 * 候选显示模式策略（纯函数）：纵向=组字自动展开网格，手动收起
 * 后本轮组字不强制展开；切回水平只收模式自动展开的，不收用户
 * 手动展开的；预测候选不触碰。
 */
internal object CandidateDisplayModePolicy {
    fun decide(
        vertical: Boolean,
        predictions: Boolean,
        expandedByMode: Boolean,
        userCollapsed: Boolean,
    ): DisplayModeAction = when {
        predictions -> DisplayModeAction.NONE
        vertical && !userCollapsed -> DisplayModeAction.EXPAND
        !vertical && expandedByMode -> DisplayModeAction.COLLAPSE
        else -> DisplayModeAction.NONE
    }
}

class KawaiiPanel(
    val context: Context,
    var listener: PanelListener? = null,
) : IPanel {

    /** 当前批次已从引擎加载的候选原始条数（字形过滤前），与 total 同口径 */
    private var rawCandidateLoaded: Int = 0

    /**
     * 候选表代次（I-M4）：每次 setCandidates 进入即递增；未布局时
     * 延迟重投的 runnable 只当捕获代次仍是最新时才执行——旧帧先被
     * post、随后新帧直接应用、再轮到旧 runnable 时，旧表不再覆盖
     * 新表。窗口层的 revision 门只拦直接调用，拦不住这条旁路。
     */
    private var candidateGeneration: Int = 0

    /** 当前展开是否由显示模式自动展开（切回水平时只收这类）。 */
    private var expandedByDisplayMode: Boolean = false

    /** 纵向模式下用户手动收起：本轮组字内不强制展开，空列表复位。 */
    private var userCollapsedThisSession: Boolean = false

    sealed class TouchResult {
        data class ToolbarAction(
            val action: PanelAction,
            val tapX: Float = Float.NaN,
            val tapY: Float = Float.NaN,
        ) : TouchResult()

        /**
         * 候选点选。index = 候选在当前批次中的下标（审计 I 项按压
         * 跟踪用；默认 -1 兼容旧构造点，渲染器命中时恒填实值）。
         */
        data class SelectCandidate(
            val candidate: EngineMessage.Candidate,
            val index: Int = -1,
        ) : TouchResult()
        data object ExpandCandidates : TouchResult()
        data object CollapseCandidates : TouchResult()
        data object LongPressExpand : TouchResult()
        data object LongPressClearPhrases : TouchResult()
        /**
         * 候选上下文菜单（审计 I 项）：皮肤 candidateContextMenu
         * 定义时，长按候选（横条／网格）发此结果而非遗忘确认；
         * items 为皮肤菜单项（已过滤非法动作）。
         */
        data class CandidateMenu(
            val candidate: EngineMessage.Candidate,
            val items: List<com.jobeen.hime.skin.model.CandidateMenuItem>,
        ) : TouchResult()
        /**
         * F01 候选字卡：长按候选（横条／网格）发此结果，面板弹出字卡
         * 而非遗忘确认；遗忘仍可从卡片动作里走原确认流程。
         * x/y 为长按点（面板坐标），供卡片锚定。
         */
        data class CandidateCard(
            val candidate: EngineMessage.Candidate,
            val x: Float = Float.NaN,
            val y: Float = Float.NaN,
        ) : TouchResult()
        /**
         * 联想关闭（K-predict）：预测态边缘钮点按。样式（关闭底色／
         * 圆角）此前已接线，点按动作此前仍是展开／收起；现按审计
         * 改为关闭联想（复用长按清空路径）。
         */
        data object ClosePredictions : TouchResult()

        /**
         * 剪贴板胶囊（§3.1-17）：候选条首位胶囊被点按，提交剪贴板
         * 建议全文（非显示截断文本）。
         */
        data object ClipboardCapsule : TouchResult()

        /**
         * 自定义工具栏按钮的手势执行结果（工具栏编辑轮）：View 的
         * 自定义手势机按槽位抉择后发出，承载已转译的键盘动作；
         * 面板层只做触感反馈并经 [PanelListener.onSidePanelAction]
         * 交服务执行（与按键动作同一通道，不新开执行链）。
         */
        data class CustomKeyAction(val action: KeyboardAction) : TouchResult()
    }

    sealed class State {
        data object Idle : State()
        data class Composing(
            val candidates: List<EngineMessage.Candidate>,
            /** Rime 高亮候选在 candidates 中的下标（经字形过滤重映射后；-1 = 无可见高亮）。 */
            val highlightedIndex: Int = 0,
            /**
             * 候选帧代次（WO38 E1-10/1）：取 setCandidates 的
             * candidateGeneration（面板内单调递增）；网格代次门凭
             * 它丢迟到旧帧。0 = 未版本化（拖拽重排等旧调用点沿用
             * 缺省，恒放行）。
             */
            val revision: Long = 0L,
        ) : State()
        data class Prediction(
            val candidates: List<EngineMessage.Candidate>,
            val highlightedIndex: Int = 0,
            /** 候选帧代次（WO38 E1-10/1）：与组字态同口径。 */
            val revision: Long = 0L,
        ) : State()
        data object Menu : State()
        data object Clipboard : State()
        data object TextEditing : State()
        data object Copy : State()
        /** 性能面板（P2-10）：读 PerfMonitor.aggregates() 显示本进程累计。 */
        data object Performance : State()
        /** 命令面板：工具栏入口打开的 AI 指令列表。 */
        data object CommandPanel : State()
    }

    private var state: State = State.Idle
        set(value) {
            // 同态新批次先行复用（且避开 data class 的全列表 equals 开销）：
            // 旧实现复用早退只在展开态成立，条带态每键都走 applyStateRender
            // 重建渲染器——新 ComposingRenderer 的布局缓存以实例为键，跨批
            // 永远命不中，每键白付全量测宽 + 5 次 SharedPreferences 读取。
            // 现在条带/展开一致复用：原地更新候选，网格仅展开时同步。
            if (field is State.Composing && value is State.Composing) {
                (currentStateRender as? ComposingStateRender)?.candidates = value.candidates
                (currentStateRender as? ComposingStateRender)?.highlightedIndex =
                    value.highlightedIndex
                (currentStateRender as? ComposingStateRender)?.revision = value.revision
                (currentStateRender as? ComposingStateRender)?.capsuleText = candidateCapsuleText
                (view.currentRenderer as? ComposingRenderer)?.candidates = value.candidates
                (view.currentRenderer as? ComposingRenderer)?.highlightedIndex =
                    value.highlightedIndex
                (view.currentRenderer as? ComposingRenderer)?.capsuleText = candidateCapsuleText
                if (view.isExpanded) candidateGrid.updateCandidates(value.candidates, value.revision)
                confirmOverlay.dismiss()
                field = value
                return
            }
            if (field is State.Prediction && value is State.Prediction) {
                (currentStateRender as? PredictionStateRender)?.candidates = value.candidates
                (currentStateRender as? PredictionStateRender)?.highlightedIndex =
                    value.highlightedIndex
                (currentStateRender as? PredictionStateRender)?.revision = value.revision
                (currentStateRender as? PredictionStateRender)?.capsuleText = candidateCapsuleText
                (view.currentRenderer as? ComposingRenderer)?.candidates = value.candidates
                (view.currentRenderer as? ComposingRenderer)?.highlightedIndex =
                    value.highlightedIndex
                (view.currentRenderer as? ComposingRenderer)?.capsuleText = candidateCapsuleText
                if (view.isExpanded) candidateGrid.updateCandidates(value.candidates, value.revision)
                confirmOverlay.dismiss()
                field = value
                return
            }
            if (field == value) return
            field = value
            // 搜索/编辑/多选只活在剪贴板态里：离开剪贴板态统一收口
            // （渲染器随状态重建自清；编辑静默收口=不保存）
            if (value != State.Clipboard) {
                if (clipSearchActive) resetClipSearchState()
                resetClipEditState()
                if (clipMultiActive) {
                    clipMultiActive = false
                    phraseMultiActive = false
                    clipboardView.setMultiSelect(false)
                }
                if (clipReorderActive) {
                    clipReorderActive = false
                    clipboardView.setReorderMode(false)
                }
            }
            if (value is State.Menu) {
                clipboardTab = ClipboardTab.CLIPBOARD
                clipboardView.clipTab = ClipboardTab.CLIPBOARD
            }
            // 离开命令面板态：取消在途的指令运行（不提交）、复位运行态。
            if (value != State.CommandPanel) cancelCommandRun()
            applyStateRender(value)
            if (value is State.Menu) {
                view.setExpanded(false)
            }
            if (value is State.Clipboard) {
                refreshClipGroups()
            }
            if (field == State.Idle) checkPendingCopy()
        }

    private var copyText: String? = null

    /** 密码框内为 true：粘贴提示横幅禁用（复制过的密码不能明文弹在横幅上）。 */
    var suppressCopyBanner: Boolean = false

    /**
     * 条区仲裁（2026-12-17）：内联自动填充胶囊占用条区时为 true，
     * 剪贴板提示（复制提示条／候选条胶囊）让位；由窗口层在胶囊
     * 显示／隐藏时经 [setInlineAutofillVisible] 同步。
     */
    private var inlineAutofillVisible: Boolean = false

    /** 被胶囊压下去的复制提示（显示文本），胶囊消失后按新鲜度恢复或丢弃。 */
    private var suppressedCopyText: String? = null

    /**
     * 内联自动填充胶囊显隐同步（窗口层调用，主线程）：显示时把正在
     * 显示的复制提示收起并记下、候选条胶囊清掉；隐藏时按仲裁纯函数
     * 判定——提示仍新鲜则恢复显示，已过期则丢弃不重放。
     */
    fun setInlineAutofillVisible(visible: Boolean) {
        if (inlineAutofillVisible == visible) return
        inlineAutofillVisible = visible
        if (visible) {
            if (state is State.Copy) {
                suppressedCopyText = copyText
                state = State.Idle
            }
            refreshCandidateCapsule()
            return
        }
        refreshCandidateCapsule()
        val pending = suppressedCopyText
        suppressedCopyText = null
        val copiedAt = ClipboardManager.lastCopyTimestamp
        val timeoutSeconds = ClipboardManager.getSuggestionTimeoutSeconds(context)
        val now = System.currentTimeMillis()
        val fresh = ClipboardSuggestionTimeout.isSuggestionFresh(copiedAt, now, timeoutSeconds)
        when (
            com.jobeen.hime.input.keyboard.window.clipboardPromptArbitration(
                inlineAutofillVisible = false,
                hasPendingPrompt = pending != null,
                promptFresh = fresh,
            )
        ) {
            com.jobeen.hime.input.keyboard.window.ClipboardPromptArbitration.SHOW -> {
                if (state is State.Idle && ClipboardManager.isPromptEnabled(context)) {
                    copyText = pending
                    state = State.Copy
                    scheduleCopyTimeout(copiedAt, now, timeoutSeconds)
                }
            }
            else -> Unit // EXPIRE/NONE：过期提示不重放
        }
        // 让位期间新复制的提示未被标记已展示，消失后走正常检查补弹。
        if (state is State.Idle) checkPendingCopy()
    }
    private var lastShownCopyTimestamp: Long = 0L
    private var lastShownCopyText: String? = null

    /**
     * F13d：提示条超时自动收起。按复制时刻 + 设定秒数算剩余时长排
     * 定时器；到时仅当仍在显示同一条（时间戳一致）才回 Idle，
     * 用户已点按/候选已到而离场时迟到的回调是空操作。
     */
    private var copyTimeoutToken: Long = 0L
    private val copyTimeoutRunnable = Runnable {
        if (state is State.Copy && lastShownCopyTimestamp == copyTimeoutToken) {
            state = State.Idle
        }
    }

    private fun scheduleCopyTimeout(copiedAt: Long, now: Long, timeoutSeconds: Int) {
        view.removeCallbacks(copyTimeoutRunnable)
        val remaining = ClipboardSuggestionTimeout.remainingMillis(copiedAt, now, timeoutSeconds)
        if (remaining <= 0L || remaining == Long.MAX_VALUE) return
        copyTimeoutToken = copiedAt
        view.postDelayed(copyTimeoutRunnable, remaining)
    }

    /**
     * 候选条剪贴板胶囊（§3.1-17）：当前显示的胶囊文本与点按提交的
     * 全文；null = 不显示。显示文本已截断（见 ClipboardCapsule），
     * 提交全文另存——显示截断绝不截断提交内容。
     */
    private var candidateCapsuleText: String? = null
    private var candidateCapsuleCommitText: String? = null

    /**
     * 胶囊超时收起：到时仅当仍在显示同一条（文本一致）才清掉，
     * 用户已点按／已换新复制时迟到的回调是空操作（与复制提示条同口径）。
     */
    private var capsuleTimeoutToken: String? = null
    private val capsuleTimeoutRunnable = Runnable {
        if (candidateCapsuleText == capsuleTimeoutToken) {
            candidateCapsuleText = null
            candidateCapsuleCommitText = null
            capsuleTimeoutToken = null
            (view.currentRenderer as? ComposingRenderer)?.capsuleText = null
            view.invalidate()
        }
    }

    private fun scheduleCapsuleTimeout(copiedAt: Long, now: Long, timeoutSeconds: Int) {
        view.removeCallbacks(capsuleTimeoutRunnable)
        val remaining = ClipboardSuggestionTimeout.remainingMillis(copiedAt, now, timeoutSeconds)
        if (remaining <= 0L || remaining == Long.MAX_VALUE) return
        capsuleTimeoutToken = candidateCapsuleText
        view.postDelayed(capsuleTimeoutRunnable, remaining)
    }

    /**
     * 候选条剪贴板胶囊刷新（§3.1-17）：观察器驱动——剪贴板有新近
     * 建议且在 F13d 有效期内时，组字／预测态的候选条首位显示一枚
     * 胶囊；超时、关提示条、密码框内一律不显示。只更新字段与当前
     * 渲染器，不切面板状态（组字不受影响）；渲染器重建时由
     * createStateRender 从字段取值。
     */
    private fun refreshCandidateCapsule() {
        val copiedAt = ClipboardManager.lastCopyTimestamp
        val now = System.currentTimeMillis()
        val timeoutSeconds = ClipboardManager.getSuggestionTimeoutSeconds(context)
        val resolved = ClipboardCapsule.resolve(
            promptState = ClipboardManager.promptState,
            copiedAt = copiedAt,
            now = now,
            timeoutSeconds = timeoutSeconds,
            promptEnabled = ClipboardManager.isPromptEnabled(context),
            suppressCopyBanner = suppressCopyBanner || inlineAutofillVisible,
        )
        candidateCapsuleText = resolved?.displayText
        candidateCapsuleCommitText = resolved?.commitText
        (view.currentRenderer as? ComposingRenderer)?.capsuleText = resolved?.displayText
        if (resolved != null) {
            scheduleCapsuleTimeout(copiedAt, now, timeoutSeconds)
        } else {
            view.removeCallbacks(capsuleTimeoutRunnable)
            capsuleTimeoutToken = null
        }
    }

    // 全局静态回调：持有 KawaiiPanel 及 view 树，onFinishInputView 时必须清理，
    // 否则 service 销毁后旧 panel 泄漏；onStartInputView 时重新注册
    private val clipNewEntryCallback: (ClipboardManager.Entry) -> Unit =
        { entry -> showCopyIfRecent(entry.text) }
    private val clipContentChangedCallback: () -> Unit =
        {
            // 列表实际显示在 State.Clipboard 展开态，之前误写 State.Menu 导致内容变化不刷新
            if (state == State.Clipboard) clipboardView.refresh()
            // 系统剪贴板变化走 addEntry(notify=false)，onNewEntry 不触发：
            // 这里直接检查，Idle 状态下复制内容能立刻弹出粘贴提示
            checkPendingCopy()
        }
    private val phraseContentChangedCallback: () -> Unit =
        { if (state == State.Clipboard) clipboardView.refresh() }

    private var currentStateRender: IStateRender? = null

    private var clipboardTab: ClipboardTab = ClipboardTab.CLIPBOARD

    private fun createStateRender(state: State): IStateRender = when (state) {
        State.Idle -> IdleStateRender(renderContext)
        is State.Composing -> ComposingStateRender(
            renderContext, state.candidates, state.highlightedIndex, state.revision,
            capsuleText = candidateCapsuleText,
        )
        is State.Prediction -> PredictionStateRender(
            renderContext, state.candidates, state.highlightedIndex, state.revision,
            capsuleText = candidateCapsuleText,
        )
            State.Menu -> MenuStateRender(renderContext)
            State.Clipboard -> ClipboardStateRender(renderContext, clipboardTab)
        State.TextEditing -> TextEditingStateRender(renderContext)
        is State.Copy -> CopyStateRender(renderContext, copyText)
        State.Performance -> PerformanceStateRender(renderContext)
        State.CommandPanel -> CommandPanelStateRender(renderContext)
    }

    private fun applyStateRender(state: State) {
        confirmOverlay.dismiss()
        currentStateRender?.hideExpand()
        val render = createStateRender(state)
        currentStateRender = render
        view.currentRenderer = render.createToolbarRenderer()
        // 新渲染器只含皮肤／默认：重压用户覆盖层（用户＞皮肤＞默认），
        // 否则用户工具栏在状态切换后丢失（连同用户栏背景半残）。
        view.reapplyUserToolbar()
        if (state is State.Prediction) view.setExpanded(false)
        render.showExpand(view.isExpanded)
        view.invalidate()
    }

    private val resolvedColors: KeyboardColors.ColorScheme
        get() = KeyboardColors.resolve(context)

    override var recording: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            renderContext.recording = value
            view.recording = value
        }

    var onRecordingStop: (() -> Unit)? = null

    val candidateGrid = CandidateGridView(
        context = context,
        colors = resolvedColors,
        onCandidateSelected = { candidate ->
            view.onTap?.invoke(TouchResult.SelectCandidate(candidate))
        },
        onSidePanelAction = { listener?.onSidePanelAction(it) },
    ).apply {
        onNeedMoreCandidates = { this@KawaiiPanel.listener?.onRequestMoreCandidates() }
        // 翻页钮（WO52 1.1）：native 模式走引擎翻页，滑动模式走网格滚动。
        onPageCandidates = { backward -> this@KawaiiPanel.listener?.onPageCandidates(backward) }
        onWordForget = { candidate, x, y ->
            confirmOverlay.confirm(
                message = candidateForgetMessage(candidate),
                onConfirm = { handleCandidateForget(candidate) },
                cardX = x,
                cardY = y,
            )
        }
        // 候选菜单（审计 I 项）：皮肤定义菜单时网格长按走菜单
        // 而非遗忘确认；同一 onTap 通道分发，与横条长按一致。
        onCandidateMenu = { candidate, items ->
            view.onTap?.invoke(TouchResult.CandidateMenu(candidate, items))
        }
        // F01 候选字卡：网格长按默认弹字卡（无字卡时面板内回落处理）；
        // 遗忘仍可从卡片动作里走原确认流程。
        onCandidateCard = { candidate, x, y ->
            view.onTap?.invoke(TouchResult.CandidateCard(candidate, x, y))
        }
        onDragComplete = { candidates ->
            // 拖拽只换顺序不换项：高亮跟项走（按对象找新下标），
            // 找不到时沿用旧下标钳制到表内（拖拽不删项，理论上必找到）。
            val renderer = view.currentRenderer as? ComposingRenderer
            val oldHighlightedItem = renderer?.candidates?.getOrNull(
                renderer.highlightedIndex,
            )
            val newHighlighted = oldHighlightedItem?.let { candidates.indexOf(it) }
                ?.takeIf { it >= 0 }
                ?: (renderer?.highlightedIndex ?: 0)
                    .coerceIn(0, (candidates.size - 1).coerceAtLeast(0))
            renderer?.candidates = candidates
            renderer?.highlightedIndex = newHighlighted
            // 面板状态必须同步成新顺序：state 仍是拖前列表时，之后任何
            // 一次同态候选刷新走 setter 都会用拖前列表覆盖网格，拖拽
            // 结果当场或下个按键即被打回原位
            when (state) {
                // 拖拽重排是同批次内的顺序调整：代次沿用旧态（0 缺省即
                // 未版本化放行；已版本化则同代次放行，不被网格门误拦）
                is State.Composing -> state = State.Composing(candidates, newHighlighted, (state as? State.Composing)?.revision ?: 0L)
                is State.Prediction -> state = State.Prediction(candidates, newHighlighted, (state as? State.Prediction)?.revision ?: 0L)
                else -> {}
            }
            this@KawaiiPanel.listener?.onCandidateGridDragComplete(candidates)
        }
    }

    val textEditingView = TextEditView(
        context = context,
        colors = resolvedColors,
    ).apply {
        onAction = { action -> listener?.onTextEditingAction(action) }
    }

    val confirmOverlay = ConfirmOverlay(
        context = context,
        colors = resolvedColors,
    )

    val clipboardView = ClipboardView(
        context = context,
        colors = resolvedColors,
    )

    val performanceView = PerformancePanelView(
        context = context,
        colors = resolvedColors,
    )

    val commandPanelView = CommandPanelView(
        context = context,
        colors = resolvedColors,
    )

    val menuGridView = MenuGridView(context, resolvedColors)

    @SuppressLint("UseCompatLoadingForDrawables")
    private val renderContext = StateRenderContext(
        context = context,
        idleResources = ToolbarRendererResources(
            context.getDrawable(R.drawable.ic_keyboard_menu),
            context.getDrawable(R.drawable.ic_keyboard_arrow_back),
            context.getDrawable(R.drawable.ic_keyboard_clipboard),
            context.getDrawable(R.drawable.ic_keyboard_keyboard_close),
            context.getDrawable(R.drawable.ic_keyboard_trash),
            context.getDrawable(R.drawable.ic_toolbar_emoji),
            context.getDrawable(R.drawable.ic_toolbar_select_all),
            context.getDrawable(R.drawable.ic_toolbar_copy),
            context.getDrawable(R.drawable.ic_toolbar_paste),
            context.getDrawable(R.drawable.ic_keyboard_search),
            symbol = context.getDrawable(R.drawable.ic_keyboard_symbol),
            cursor = context.getDrawable(R.drawable.ic_keyboard_cursor_move),
            palette = context.getDrawable(R.drawable.ic_keyboard_palette),
            traditionalChinese = context.getDrawable(R.drawable.ic_keyboard_traditional_ch),
            commandPanel = context.getDrawable(R.drawable.ic_toolbar_command_panel),
            assistantPanel = context.getDrawable(R.drawable.ic_toolbar_assistant_panel),
            voice = context.getDrawable(R.drawable.ic_keyboard_voice),
            voicePlugin = context.getDrawable(R.drawable.ic_keyboard_tune),
            kbScreenshot = context.getDrawable(R.drawable.ic_toolbar_screenshot),
            randomTheme = context.getDrawable(R.drawable.ic_keyboard_palette),
        ),
        expandDrawable = context.getDrawable(R.drawable.ic_keyboard_expand_more),
        cancelDrawable = context.getDrawable(R.drawable.ic_keyboard_close),
        candidateGrid = candidateGrid,
        textEditingView = textEditingView,
        clipboardView = clipboardView,
        performanceView = performanceView,
        commandPanelView = commandPanelView,
        menuGridView = menuGridView,
        recording = recording,
    )

    init {
        menuGridView.onAction = { action ->
            if (state == State.Menu) state = State.Idle
            when (action) {
                PanelAction.Clipboard -> {
                    clipboardTab = ClipboardTab.CLIPBOARD
                    state = State.Clipboard
                }
                PanelAction.CommonPhrases -> {
                    clipboardTab = ClipboardTab.PHRASE
                    state = State.Clipboard
                }
                PanelAction.CursorMove -> state = State.TextEditing
                PanelAction.Performance -> state = State.Performance
                PanelAction.TogglePrediction -> {
                    CandidateManager.setPredictionEnabled(
                        context,
                        !CandidateManager.isPredictionEnabled(context),
                    )
                    menuGridView.refreshPredictionState()
                }
                PanelAction.ToggleShowComment -> {
                    CandidateManager.setShowComment(
                        context,
                        !CandidateManager.isShowComment(context),
                    )
                    menuGridView.refreshPredictionState()
                }
                PanelAction.ToggleTraditionalChinese -> {
                    CandidateManager.setTraditionalChineseEnabled(
                        context,
                        !CandidateManager.isTraditionalChineseEnabled(context),
                    )
                    menuGridView.refreshPredictionState()
                }
                PanelAction.ToggleEmojiInput -> {
                    CandidateManager.setEmojiEnabled(
                        context,
                        !CandidateManager.isEmojiEnabled(context),
                    )
                    menuGridView.refreshPredictionState()
                }
                PanelAction.ToggleAsciiMode -> {
                    // 菜单中英与键盘中英键同款：翻偏好并同步切主
                    // 键盘类型，只翻偏好面停旧面（2026-12-20 真机）。
                    val chinese = !CandidateManager.isAsciiModeEnabled(context)
                    CandidateManager.setAsciiModeEnabled(context, chinese)
                    com.jobeen.hime.input.keyboard.window.KeyboardStateManager
                        .switchKeyboardType(
                            com.jobeen.hime.input.keyboard.window
                                .mainTypeForChineseMode(chinese),
                        )
                    menuGridView.refreshPredictionState()
                }
                else -> {
                    val dispatch: () -> Unit = { listener?.onToolbarAction(action) }
                    when (action) {
                        PanelAction.Settings,
                        PanelAction.SchemaSettings,
                        PanelAction.Palette,
                        PanelAction.About,
                        -> view.postDelayed(dispatch, 30L)
                        else -> dispatch()
                    }
                }
            }
        }
        clipboardView.onItemClick = { entry -> listener?.onClipboardItemClick(entry) }
        // 性能面板发送：报告文本经既有 onCopyTextCommit 上屏到宿主
        // （PanelActionListener 走 CommitAction），再回键盘关闭面板
        // （对端 0.1.0(39)「发送上屏到宿主并关闭面板」同款口径）。
        performanceView.onSendReport = { text ->
            listener?.onCopyTextCommit(text)
            returnToKeyboard()
        }
        // 性能面板复制：报告文本进系统剪贴板，面板不关闭。
        performanceView.onCopyReport = { text ->
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? SystemClipboardManager
            runCatching {
                cm?.setPrimaryClip(
                    ClipData.newPlainText(context.getString(R.string.perf_panel_title), text),
                )
            }
        }
        performanceView.onClose = { returnToKeyboard() }
        commandPanelView.onInstructionClick = { onCommandInstructionClick(it) }
        commandPanelView.onClose = { returnToKeyboard() }
        clipboardView.onSelectionChanged = { if (clipMultiActive) syncMultiRenderer() }
        clipboardView.onEditCursorMoved = { idx ->
            if (clipEditActive) {
                var cursor = idx.coerceIn(0, clipEditBuffer.length)
                // 落点停在代理对中间时向后吸附到码点边界：半个码点
                // 的光标会让后续插入/退格把字符劈成孤代理项
                if (cursor > 0 && cursor < clipEditBuffer.length &&
                    clipEditBuffer[cursor - 1].isHighSurrogate() &&
                    clipEditBuffer[cursor].isLowSurrogate()
                ) {
                    cursor += 1
                }
                clipEditCursor = cursor
                syncEditDisplay()
            }
        }
        clipboardView.onItemLongClick = { entry, x, y ->
            Timber.d("clipboard longClick: cardX=$x cardY=$y")
            val summary = if (entry.text.length > 5) entry.text.take(5) + "..." else entry.text
            // D15：长按提取移出主线程——先同步拼好不依赖提取的动作，
            // 提取在后台线程跑（整批超时兜底：超时则不带提取入口，
            // 菜单照常弹出，不卡住长按）；规则用面板打开时缓存的一份。
            val baseActions = mutableListOf<ConfirmOverlay.ActionItem>()
            // F13 长文本分块粘贴：超 2000 字时先出分块选择，按块上屏。
            if (entry.text.length > ClipboardChunker.DEFAULT_LIMIT) {
                baseActions += ConfirmOverlay.ActionItem(
                    context.getString(R.string.clipboard_chunk_paste),
                ) { showChunkPicker(entry) }
            }
            val tailActions = listOf(
                    ConfirmOverlay.ActionItem(
                        context.getString(
                            if (entry.pinned) R.string.clipboard_unpin else R.string.clipboard_pin
                        )
                    ) { handleClipboardPinToggle(entry) },
                    ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_move_to_group_menu)
                    ) { showMoveToGroupMenu(entry) },
                    ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_edit)
                    ) { enterClipEdit(entry) },
                    ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_multi_select)
                    ) { enterClipMulti(entry) },
                    ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_reorder)
                    ) { enterClipReorder() },
                    ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_delete),
                        destructive = true,
                    ) {
                        // 延后一帧再弹删除确认：动作卡的点击处理在回调后会 dismiss，
                        // 同步弹新卡会被随后的 dismiss 一起关掉
                        confirmOverlay.post {
                            confirmOverlay.confirm(
                                message = context.getString(
                                    R.string.clipboard_delete_confirm, summary
                                ),
                                onConfirm = { handleClipboardDelete(entry) },
                                cardX = Float.NaN,
                                cardY = 0f,
                            )
                        }
                    },
                )
            appScope.launch {
                // appScope 是主线程作用域：提取在 Default 线程跑，
                // 回到主线程再弹菜单（confirmOverlay 只能主线程操作）。
                val extractMatches = withContext(Dispatchers.Default) {
                    withTimeoutOrNull(ClipExtractEngine.MAX_EXTRACT_TOTAL_MILLIS) {
                        ClipExtractEngine.extractBuiltin(entry.text)
                    } ?: emptyList()
                }
                // §3.1-5：分组库 Url 组命中即出浏览器建议入口（同在后台线程算，
                // 与提取入口并列，不卡长按菜单）。SF-16：只取已算出的
                // extractMatches 里的首条链接命中，不再全量跑
                // ClipKeywordGroups.classify（电话/IP/数字/地址与网址无关）；
                // 链接命中只产自 linkPattern（只放行 https?://，已核实
                // ClipExtractEngine.kt:47），打开前 openClipboardUrl
                // 再过一次 scheme 白名单（纵深防御）。
                val firstUrl = firstClipboardUrl(extractMatches)
                val actions = baseActions.toMutableList()
                // F13 提取引擎：命中地址／链接／邮箱时出提取入口。
                if (extractMatches.isNotEmpty()) {
                    actions += ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_extract_action),
                    ) { showExtractPicker(extractMatches) }
                }
                if (firstUrl != null) {
                    actions += ConfirmOverlay.ActionItem(
                        context.getString(R.string.clipboard_open_url_action),
                    ) { openClipboardUrl(firstUrl) }
                }
                actions += tailActions
                confirmOverlay.actions(
                    message = context.getString(R.string.clipboard_item_actions),
                    items = actions,
                    cardX = Float.NaN,
                    cardY = 0f,
                )
            }
        }

        ClipboardManager.onNewEntry = clipNewEntryCallback

        ClipboardManager.onContentChanged = clipContentChangedCallback

        clipboardView.onPhraseClick = { phrase ->
            listener?.onPhraseClick(phrase)
        }
        clipboardView.onPhraseDelete = { phrase ->
            // 与剪贴板同构的动作菜单：置顶 + 编辑 + 多选 + 排序入口 + 删除（删除仍走确认）
            confirmOverlay.actions(
                message = context.getString(R.string.phrase_item_actions),
                items = listOf(
                    context.getString(
                        if (phrase.pinned) R.string.clipboard_unpin else R.string.clipboard_pin
                    ) to {
                        appScope.launch {
                            PhraseManager.setPinned(context, phrase.id, !phrase.pinned)
                            clipboardView.refresh()
                        }
                    },
                    context.getString(R.string.clipboard_edit) to {
                        enterPhraseEdit(phrase)
                    },
                    context.getString(R.string.clipboard_multi_select) to {
                        enterPhraseMulti(phrase)
                    },
                    context.getString(R.string.clipboard_reorder) to {
                        enterClipReorder()
                    },
                    context.getString(R.string.clipboard_delete) to {
                        confirmOverlay.post {
                            confirmOverlay.confirm(
                                message = context.getString(
                                    R.string.phrase_delete_confirm, phrase.label
                                ),
                                onConfirm = {
                                    appScope.launch {
                                        PhraseManager.delete(context, phrase.id)
                                        clipboardView.refresh()
                                    }
                                },
                                cardX = Float.NaN,
                                cardY = 0f,
                            )
                        }
                    },
                ),
                cardX = Float.NaN,
                cardY = 0f,
            )
        }
        clipboardView.onClipboardReordered = { texts ->
            appScope.launch { ClipboardManager.applyOrder(context, texts) }
        }
        clipboardView.onPhrasesReordered = { ids ->
            appScope.launch { PhraseManager.applyOrder(context, ids) }
        }
        clipboardView.onCreateGroupClick = { showCreateGroupDialog(assignText = null) }
        clipboardView.onGroupChipLongClick = { group, _, _ -> showGroupActions(group) }
        PhraseManager.onContentChanged = phraseContentChangedCallback

    }

        private fun showClearClipboardConfirm() {
        confirmOverlay.confirm(
            message = context.getString(R.string.clipboard_clear_confirm_title),
            onConfirm = { handleClipboardClear() },
            cardX = Float.NaN,
            cardY = 0f,
        )
    }

    private fun showClearPhrasesConfirm() {
        confirmOverlay.confirm(
            message = context.getString(R.string.phrase_clear_confirm),
            onConfirm = {
                appScope.launch {
                    PhraseManager.deleteAll(context)
                    clipboardView.refresh()
                }
            },
            cardX = Float.NaN,
            cardY = 0f,
        )
    }

    private fun handleClipboardClear() {
        // 与多选批量删除（handleClipMultiDelete）同一串行写法：同一协程内
        // 先等写库完成再 refresh。经 listener 转发时写库是即发即忘的独立
        // 协程，与 refresh 的 reload 读库无顺序关系，已清条目会被盖回列表
        appScope.launch {
            ClipboardManager.clearAll(context)
            clipboardView.refresh()
        }
    }

    private fun handleClipboardDelete(entry: ClipboardManager.Entry) {
        // 同 handleClipboardClear：先写库、后 refresh，串行保证读到新数据
        appScope.launch {
            ClipboardManager.removeEntry(context, entry.text)
            clipboardView.refresh()
        }
    }

    /** 置顶／取消置顶（三态分别反馈，契约见 ClipboardManager.setPinned）。 */
    private fun handleClipboardPinToggle(entry: ClipboardManager.Entry) {
        appScope.launch {
            val result = ClipboardManager.setPinned(
                context, entry.text, !entry.pinned
            )
            // 达上限与数据库失败文案不同，取消置顶失败（Error）旧实现
            // 完全没反馈。走键盘内置提示，与 PanelActionListener 同口径
            // （面板 context 即输入法服务本体）。
            val message = when (result) {
                ClipboardManager.PinResult.Limit ->
                    context.getString(
                        R.string.clipboard_pin_limit,
                        ClipboardManager.MAX_PINNED,
                    )
                ClipboardManager.PinResult.Error ->
                    context.getString(R.string.clipboard_pin_failed)
                ClipboardManager.PinResult.Ok -> null
            }
            if (message != null) {
                (context as? ImeInputMethodService)
                    ?.keyboardWindow?.showToast(message)
            }
            clipboardView.refresh()
        }
    }

    // ── 剪贴板自定义分组（H2-4） ────────────────────────────────
    // 分组表由面板持有（clipGroups，供长按菜单与分组条长按菜单用），
    // 视图只拿它画药丸与过滤。新建／重命名走服务 showDialog 的输入框
    // 弹窗（与部署确认／打开链接确认同口径）；移组与删组直接落库。

    /** 面板侧分组缓存：长按菜单列分组用；视图侧另有一份（画药丸）。 */
    private var clipGroups: List<ClipboardGroup> = emptyList()

    private fun refreshClipGroups() {
        appScope.launch {
            val gs = ClipboardManager.getGroups(context)
            clipGroups = gs
            clipboardView.setGroups(gs)
        }
    }

    private fun showGroupToast(message: String) {
        (context as? ImeInputMethodService)?.keyboardWindow?.showToast(message)
    }

    /** 长按菜单「移至分组…」：第二张动作卡列未分组／各分组／新建分组。 */
    private fun showMoveToGroupMenu(entry: ClipboardManager.Entry) {
        val items = mutableListOf<Pair<String, () -> Unit>>()
        items += context.getString(R.string.clipboard_group_ungrouped) to {
            moveEntryToGroup(entry, 0L)
        }
        for (g in clipGroups) {
            items += g.name to { moveEntryToGroup(entry, g.id) }
        }
        items += context.getString(R.string.clipboard_group_new) to {
            showCreateGroupDialog(assignText = entry.text)
        }
        // 延后一帧再弹：动作卡的点击处理在回调后会 dismiss，同步弹
        // 新卡会被随后的 dismiss 一起关掉（与删除确认同口径）
        confirmOverlay.post {
            confirmOverlay.actions(
                message = context.getString(R.string.clipboard_move_to_group),
                items = items,
                cardX = Float.NaN,
                cardY = 0f,
            )
        }
    }

    private fun moveEntryToGroup(entry: ClipboardManager.Entry, groupId: Long) {
        appScope.launch {
            ClipboardManager.setGroup(context, entry.text, groupId)
            clipboardView.refresh()
        }
    }

    /** 分组药丸长按：重命名／删除。 */
    private fun showGroupActions(group: ClipboardGroup) {
        confirmOverlay.actions(
            message = group.name,
            items = listOf(
                context.getString(R.string.clipboard_group_rename) to {
                    showRenameGroupDialog(group)
                },
                context.getString(R.string.clipboard_group_delete) to {
                    confirmOverlay.post {
                        confirmOverlay.confirm(
                            message = context.getString(
                                R.string.clipboard_group_delete_confirm, group.name
                            ),
                            onConfirm = {
                                appScope.launch {
                                    ClipboardManager.deleteGroup(context, group.id)
                                    refreshClipGroups()
                                    clipboardView.refresh()
                                }
                            },
                            cardX = Float.NaN,
                            cardY = 0f,
                        )
                    }
                },
            ),
            cardX = Float.NaN,
            cardY = 0f,
        )
    }

    private fun groupNameInput(initial: String): android.widget.EditText {
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        return android.widget.EditText(context).apply {
            hint = context.getString(R.string.clipboard_group_name_hint)
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            setSingleLine()
            setText(initial)
            setPadding(pad, pad, pad, pad)
        }
    }

    /**
     * 新建分组输入框：assignText 非空时建好后直接把该条移进新分组
     * （从「移至分组」里新建的语义）。服务未就绪（context 不是
     * ImeInputMethodService）时静默放弃——键盘窗口无 token 时
     * showDialog 本就会放弃显示。
     */
    /**
     * §3.1-5 浏览器网址建议入口：起浏览器意图打开网址（与 KeyActionHandler
     * 的 openUrl 同一口径：ACTION_VIEW＋NEW_TASK；失败只记异常类名，不记链接）。
     * SF-16：先过 scheme 白名单（http/https），剪贴板内容不可信（任意应用
     * 可写），intent:/tel: 等 scheme 不得带到拨号器／任意应用。
     */
    private fun openClipboardUrl(url: String) {
        if (!isAllowedClipboardUrl(url)) return
        try {
            context.startActivity(
                android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(url),
                ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (ex: Exception) {
            Timber.w("clipboard open_url_failed: ${ex.javaClass.simpleName}")
        }
    }

    /**
     * F13 提取引擎：把命中项（地址／链接／邮箱）列出，
     * 点一项即把该项上屏到宿主并回键盘（与分块粘贴同路径，不改历史）。
     */
    private fun showExtractPicker(matches: List<ClipExtractMatch>) {
        val service = context as? ImeInputMethodService ?: return
        if (matches.isEmpty()) return
        val labels = matches.map { match ->
            "${match.kind}：${match.text.take(40).replace('\n', ' ')}"
        }.toTypedArray()
        android.app.AlertDialog.Builder(service)
            .setTitle(R.string.clipboard_extract_title)
            .setItems(labels) { _, which ->
                val hit = matches.getOrNull(which) ?: return@setItems
                listener?.onCopyTextCommit(hit.text)
                returnToKeyboard()
            }
            .setNegativeButton(R.string.clipboard_cancel, null)
            .show()
    }

    /**
     * F13 长文本分块粘贴：把超长条目按 2000 字切块列出，点一块即把该块
     * 上屏到宿主并回键盘（与性能面板发送同路径，不改历史、不改原文）。
     */
    private fun showChunkPicker(entry: ClipboardManager.Entry) {
        val service = context as? ImeInputMethodService ?: return
        val chunks = ClipboardChunker.chunk(entry.text, ClipboardChunker.DEFAULT_LIMIT)
        if (chunks.isEmpty()) return
        val labels = chunks.mapIndexed { index, chunk ->
            val preview = chunk.take(40).replace('\n', ' ')
            context.getString(
                R.string.clipboard_chunk_item, index + 1, chunks.size, chunk.length, preview,
            )
        }.toTypedArray()
        android.app.AlertDialog.Builder(service)
            .setTitle(R.string.clipboard_chunk_title)
            .setItems(labels) { _, which ->
                val chunk = chunks.getOrNull(which) ?: return@setItems
                listener?.onCopyTextCommit(chunk)
                returnToKeyboard()
            }
            .setNegativeButton(R.string.clipboard_cancel, null)
            .show()
    }

    private fun showCreateGroupDialog(assignText: String? = null) {
        val service = context as? ImeInputMethodService ?: return
        val input = groupNameInput("")
        val dialog = android.app.AlertDialog.Builder(service)
            .setTitle(R.string.clipboard_group_create_title)
            .setView(input)
            .setPositiveButton(R.string.clipboard_group_create) { _, _ ->
                val raw = input.text?.toString().orEmpty()
                appScope.launch {
                    when (val result = ClipboardManager.createGroup(context, raw)) {
                        is ClipboardManager.CreateGroupResult.Ok -> {
                            refreshClipGroups()
                            if (assignText != null) {
                                ClipboardManager.setGroup(context, assignText, result.id)
                            }
                            clipboardView.refresh()
                        }
                        ClipboardManager.CreateGroupResult.Duplicate ->
                            showGroupToast(context.getString(R.string.clipboard_group_exists))
                        ClipboardManager.CreateGroupResult.Invalid ->
                            showGroupToast(context.getString(R.string.clipboard_group_name_invalid))
                        ClipboardManager.CreateGroupResult.Limit ->
                            showGroupToast(
                                context.getString(
                                    R.string.clipboard_group_limit,
                                    ClipboardManager.MAX_GROUPS,
                                )
                            )
                        ClipboardManager.CreateGroupResult.Error ->
                            showGroupToast(context.getString(R.string.clipboard_group_failed))
                    }
                }
            }
            .setNegativeButton(R.string.clipboard_cancel, null)
            .create()
        service.showDialog(dialog)
    }

    /** 重命名分组输入框（预填原名）。 */
    private fun showRenameGroupDialog(group: ClipboardGroup) {
        val service = context as? ImeInputMethodService ?: return
        val input = groupNameInput(group.name)
        input.setSelection(input.text?.length ?: 0)
        val dialog = android.app.AlertDialog.Builder(service)
            .setTitle(R.string.clipboard_group_rename_title)
            .setView(input)
            .setPositiveButton(R.string.clipboard_group_rename) { _, _ ->
                val raw = input.text?.toString().orEmpty()
                appScope.launch {
                    when (ClipboardManager.renameGroup(context, group.id, raw)) {
                        ClipboardManager.RenameGroupResult.Ok -> {
                            refreshClipGroups()
                            clipboardView.refresh()
                        }
                        ClipboardManager.RenameGroupResult.Duplicate ->
                            showGroupToast(context.getString(R.string.clipboard_group_exists))
                        ClipboardManager.RenameGroupResult.Invalid ->
                            showGroupToast(context.getString(R.string.clipboard_group_name_invalid))
                        ClipboardManager.RenameGroupResult.Error ->
                            showGroupToast(context.getString(R.string.clipboard_group_failed))
                    }
                }
            }
            .setNegativeButton(R.string.clipboard_cancel, null)
            .create()
        service.showDialog(dialog)
    }

    // ── 剪贴板搜索态 ──────────────────────────────────────────────
    // 搜索只存在于 State.Clipboard 之内：面板状态不新增，靠这个标志钉住——
    // 候选消息不再把状态抢去组字态，工具栏在「搜索框」与「候选行」间轮显。

    override var clipSearchActive: Boolean = false
        private set

    private fun newClipToolbarRenderer(): ToolbarRenderer =
        (createStateRender(State.Clipboard) as ClipboardStateRender).createToolbarRenderer()

    private fun applySearchFields(renderer: ToolbarRenderer) {
        renderer.clipSearchMode = true
        renderer.clipSearchQuery = clipboardView.searchQuery
        renderer.clipSearchHint = context.getString(R.string.clipboard_search_hint)
    }

    private fun enterClipSearch() {
        clipSearchActive = true
        clipboardView.setSearchQuery("")
        view.currentRenderer = newClipToolbarRenderer().also { applySearchFields(it) }
        view.invalidate()
        // 列表要缩高让出键盘区（窗口按 clipSearchActive 重排）
        clipboardView.requestLayout()
    }

    private fun exitClipSearch() {
        clipSearchActive = false
        clipboardView.setSearchQuery("")
        // 工具栏可能正被候选行轮显占用：一律重建回剪贴板工具栏
        view.currentRenderer = newClipToolbarRenderer()
        view.invalidate()
        clipboardView.requestLayout()
    }

    /** 离开剪贴板态/切换分页时的静默收口：状态机本身会换渲染器，只清标志与查询。 */
    private fun resetClipSearchState() {
        clipSearchActive = false
        clipboardView.setSearchQuery("")
        clipboardView.requestLayout()
    }

    // ── 剪贴板条目/常用语编辑态 ────────────────────────────────
    // 与搜索态同构：标志钉住剪贴板态，键盘输入经 interceptCommit 改道
    // 进编辑缓冲（光标模型：插入光标处），退格同搜索分流。窗口形态与
    // 搜索共用（拉高+结果区），结果区改画条目全文供多行编辑（见
    // ClipboardView 编辑显示模式）。编辑与搜索可叠加：从搜索结果长按
    // 进编辑，保存/取消后回到搜索态（clipEditReturnToSearch 记账）。
    // 常用语编辑共用同一套状态（clipEditPhrase 记账目标），保存走
    // PhraseManager.update；常用语侧无搜索态，不存在回搜索的叠加。

    override var clipEditActive: Boolean = false
        private set
    private var clipEditOriginal: String? = null
    // 非空 = 本次编辑的是常用语（与 clipEditOriginal 二选一，两编辑态互斥）：
    // 缓冲/光标/显示/工具栏与剪贴板编辑共用同一套，只有保存目标不同
    private var clipEditPhrase: PhraseManager.Phrase? = null
    private var clipEditBuffer: String = ""
    // 光标下标（0..buffer.length）：输入插入光标处，退格删光标前一字；
    // 点编辑区定位由 ClipboardView 回调写入
    private var clipEditCursor: Int = 0
    private var clipEditReturnToSearch: Boolean = false

    private fun applyEditFields(renderer: ToolbarRenderer) {
        renderer.clipEditMode = true
        renderer.clipEditHint = context.getString(R.string.clipboard_edit_hint)
        renderer.clipEditSaveLabel = context.getString(R.string.clipboard_edit_save)
        renderer.clipCancelLabel = context.getString(R.string.clipboard_cancel)
    }

    /** 编辑内容变化后同步到列表区的编辑显示（全文+光标）。 */
    private fun syncEditDisplay() {
        clipboardView.setEditContent(clipEditBuffer, clipEditCursor)
    }

    private fun enterClipEdit(entry: ClipboardManager.Entry) {
        clipEditReturnToSearch = clipSearchActive
        clipEditOriginal = entry.text
        clipEditPhrase = null
        clipEditBuffer = entry.text
        clipEditCursor = entry.text.length
        clipEditActive = true
        view.currentRenderer = newClipToolbarRenderer().also { applyEditFields(it) }
        syncEditDisplay()
        view.invalidate()
        // 窗口按 clipEditActive 重排（与搜索同形态），结果区改画编辑全文
        clipboardView.requestLayout()
    }

    /** 常用语编辑：与剪贴板编辑共用缓冲/光标/显示/工具栏，入口只换记账目标。
     *  常用语侧没有搜索态（工具栏第二槽是新增、列表不按查询过滤），
     *  clipEditReturnToSearch 恒为 false，保存/取消后直接回常用语工具栏。 */
    private fun enterPhraseEdit(phrase: PhraseManager.Phrase) {
        clipEditReturnToSearch = clipSearchActive
        clipEditOriginal = null
        clipEditPhrase = phrase
        clipEditBuffer = phrase.text
        clipEditCursor = phrase.text.length
        clipEditActive = true
        view.currentRenderer = newClipToolbarRenderer().also { applyEditFields(it) }
        syncEditDisplay()
        view.invalidate()
        clipboardView.requestLayout()
    }

    private fun exitClipEdit(save: Boolean) {
        val original = clipEditOriginal
        val phrase = clipEditPhrase
        val newText = clipEditBuffer.trim()
        clipEditActive = false
        clipEditOriginal = null
        clipEditPhrase = null
        clipEditBuffer = ""
        clipEditCursor = 0
        clipboardView.clearEditDisplay()
        val backToSearch = clipEditReturnToSearch
        clipEditReturnToSearch = false
        if (backToSearch) {
            view.currentRenderer = newClipToolbarRenderer().also { applySearchFields(it) }
        } else {
            view.currentRenderer = newClipToolbarRenderer()
        }
        view.invalidate()
        clipboardView.requestLayout()
        if (save && phrase != null) {
            // 常用语保存：空文本不保存（与剪贴板同口径）；label 镜像新增
            // 口径随新文本再生（insert 调用点传 text.takeCodePoints(12)），pinned/
            // sortOrder/createdAt 由 PhraseManager.update 事务内回读保留
            if (newText.isNotEmpty() && newText != phrase.text.trim()) {
                appScope.launch {
                    val current = PhraseManager.getById(context, phrase.id)
                    if (current != null) {
                        PhraseManager.update(
                            context,
                            current.copy(text = newText, label = newText.takeCodePoints(12)),
                        )
                    }
                    clipboardView.refresh()
                }
            }
        } else if (save && original != null && newText.isNotEmpty() && newText != original.trim()) {
            appScope.launch {
                ClipboardManager.updateEntry(context, original, newText)
                clipboardView.refresh()
            }
        }
    }

    /** 静默收口（离开剪贴板态等）：不保存，直接丢弃编辑缓冲。 */
    private fun resetClipEditState() {
        if (!clipEditActive) return
        clipEditActive = false
        clipEditOriginal = null
        clipEditPhrase = null
        clipEditBuffer = ""
        clipEditCursor = 0
        clipEditReturnToSearch = false
        clipboardView.clearEditDisplay()
        clipboardView.requestLayout()
    }

    // ── 剪贴板多选态 ────────────────────────────────────────────
    // 多选不涉及键盘输入改道，只换工具栏形态与列表点选语义；
    // 选中集合由 ClipboardView 持有，这里负责工具栏与批量删除。

    private var clipMultiActive: Boolean = false

    // 常用语多选：与剪贴板多选共用 clipMultiActive（模式开关）与多选工具栏，
    // 只多这一位区分批量删除走哪条路（剪贴板按文本删／常用语按 id 删）
    private var phraseMultiActive: Boolean = false

    private fun applyMultiFields(renderer: ToolbarRenderer) {
        renderer.clipMultiMode = true
        renderer.clipMultiLabel = multiLabelText()
        renderer.clipDeleteLabel = context.getString(R.string.clipboard_delete)
        renderer.clipCancelLabel = context.getString(R.string.clipboard_cancel)
    }

    private fun multiLabelText(): String {
        val n = clipboardView.selectedCount
        return if (n > 0) context.getString(R.string.clipboard_selected_count, n)
        // 多选模式提示（WO52 5.3）：点条目即复制，长按进入多选。
        else context.getString(R.string.clipboard_tap_to_copy)
    }

    private fun syncMultiRenderer() {
        (view.currentRenderer as? ToolbarRenderer)?.let { r ->
            if (r.clipMultiMode) r.clipMultiLabel = multiLabelText()
        }
        view.invalidate()
    }

    private fun enterClipMulti(entry: ClipboardManager.Entry) {
        clipMultiActive = true
        phraseMultiActive = false
        clipboardView.beginMultiSelect(entry)
        view.currentRenderer = newClipToolbarRenderer().also { applyMultiFields(it) }
        view.invalidate()
    }

    private fun enterPhraseMulti(phrase: PhraseManager.Phrase) {
        clipMultiActive = true
        phraseMultiActive = true
        clipboardView.beginPhraseMultiSelect(phrase)
        view.currentRenderer = newClipToolbarRenderer().also { applyMultiFields(it) }
        view.invalidate()
    }

    private fun exitClipMulti() {
        if (!clipMultiActive) return
        clipMultiActive = false
        phraseMultiActive = false
        clipboardView.setMultiSelect(false)
        // 回到进入前的工具栏：搜索态下进多选则回搜索框，否则普通剪贴板栏
        view.currentRenderer = if (clipSearchActive) {
            newClipToolbarRenderer().also { applySearchFields(it) }
        } else {
            newClipToolbarRenderer()
        }
        view.invalidate()
    }

    private fun handleClipMultiDelete() {
        if (phraseMultiActive) {
            val ids = clipboardView.selectedPhraseIdsSnapshot()
            exitClipMulti()
            if (ids.isEmpty()) return
            // 与单条常用语删除同一串行写法：同一协程内先等写库完成再 refresh
            appScope.launch {
                ids.forEach { PhraseManager.delete(context, it) }
                clipboardView.refresh()
            }
            return
        }
        val texts = clipboardView.selectedSnapshot()
        exitClipMulti()
        if (texts.isEmpty()) return
        appScope.launch {
            ClipboardManager.removeEntries(context, texts)
            clipboardView.refresh()
        }
    }

    // ── 剪贴板/常用语排序态 ──────────────────────────────────────
    // 与多选同构的工具栏形态切换；拖动与落库在 ClipboardView 与
    // Manager 侧完成，这里只管进出与工具栏。搜索过滤中（显示子集）
    // 进排序前先退搜索恢复全量列表，否则子集顺序写回会打乱全局。

    private var clipReorderActive: Boolean = false

    private fun applyReorderFields(renderer: ToolbarRenderer) {
        renderer.clipReorderMode = true
        renderer.clipReorderLabel = context.getString(R.string.clipboard_reorder_hint)
        renderer.clipDoneLabel = context.getString(R.string.clipboard_reorder_done)
    }

    private fun enterClipReorder() {
        if (clipMultiActive) exitClipMulti()
        if (clipSearchActive) exitClipSearch()
        clipReorderActive = true
        clipboardView.setReorderMode(true)
        view.currentRenderer = newClipToolbarRenderer().also { applyReorderFields(it) }
        view.invalidate()
    }

    private fun exitClipReorder() {
        if (!clipReorderActive) return
        clipReorderActive = false
        clipboardView.setReorderMode(false)
        view.currentRenderer = newClipToolbarRenderer()
        view.invalidate()
    }

    override fun interceptCommit(text: String): Boolean {
        if (clipEditActive) {
            // 编辑态优先于搜索态（可从搜索结果进编辑）：换行不进缓冲，
            // 其余文本插入光标处并推进光标
            val clean = text.replace("\n", "").replace("\r", "")
            if (clean.isNotEmpty()) {
                val c = clipEditCursor.coerceIn(0, clipEditBuffer.length)
                clipEditBuffer = clipEditBuffer.substring(0, c) + clean +
                    clipEditBuffer.substring(c)
                clipEditCursor = c + clean.length
                syncEditDisplay()
            }
            return true
        }
        if (!clipSearchActive) return false
        // 换行不进查询（回车在搜索态即无动作），其余文本（含空格）追加到查询尾
        val clean = text.replace("\n", "").replace("\r", "")
        if (clean.isNotEmpty()) {
            val q = clipboardView.searchQuery + clean
            clipboardView.setSearchQuery(q)
            (view.currentRenderer as? ToolbarRenderer)?.let { r ->
                if (r.clipSearchMode) r.clipSearchQuery = q
            }
            view.invalidate()
        }
        return true
    }

    override fun handleClipSearchBackspace(isComposing: Boolean): Boolean {
        if (clipEditActive) {
            // 组字中退格归引擎删拼音；其余一律截获删光标前一字，绝不落到目标应用
            if (isComposing) return false
            val c = clipEditCursor.coerceIn(0, clipEditBuffer.length)
            if (c > 0) {
                // 按码点删：光标前是代理对（emoji 等）时两个 UTF-16
                // 单元一起删，只删一个会留下孤代理项并被保存落库
                val del = if (c >= 2 &&
                    clipEditBuffer[c - 1].isLowSurrogate() &&
                    clipEditBuffer[c - 2].isHighSurrogate()
                ) 2 else 1
                clipEditBuffer = clipEditBuffer.substring(0, c - del) +
                    clipEditBuffer.substring(c)
                clipEditCursor = c - del
                syncEditDisplay()
            }
            return true
        }
        if (!clipSearchActive) return false
        // 组字中退格归引擎删拼音；其余情况一律截获，绝不让退格落到目标应用删字
        if (isComposing) return false
        val q = clipboardView.searchQuery
        if (q.isNotEmpty()) {
            // 按码点丢弃：末尾是代理对时丢两个 UTF-16 单元，
            // 只丢一个会留下孤代理项、搜索瞬间无结果
            val nq = if (q.length >= 2 &&
                q[q.length - 1].isLowSurrogate() &&
                q[q.length - 2].isHighSurrogate()
            ) q.dropLast(2) else q.dropLast(1)
            clipboardView.setSearchQuery(nq)
            (view.currentRenderer as? ToolbarRenderer)?.let { r ->
                if (r.clipSearchMode) r.clipSearchQuery = nq
            }
            view.invalidate()
        }
        return true
    }

    private fun handleCandidateForget(candidate: EngineMessage.Candidate) {
        listener?.onCandidateForget(candidate)
    }

    /** F01 候选字卡数据源（assets 四张表，首次长按时懒加载）。 */
    private val cardDataSource by lazy {
        com.jobeen.hime.data.merge.CandidateCardLoader.AssetDataSource(context)
    }

    /**
     * F01 候选字卡弹出：长按候选 → 按模型组装字卡 → 复用确认浮层
     * 的字卡模式展示（标题＋读音行＋逐字七项行＋动作行）。
     * 非汉字候选无字卡时短 Toast 说明，不静默无动作。
     * 动作复用既有通道：上屏 → onCandidateSelected；复制 → 系统
     * 剪贴板；遗忘 → 遗忘确认（经 post 延迟弹出，避开按钮点后
     * dismiss 抢跑，见面板他处同款用法）；关闭 → 仅关卡。
     */
    private fun showCandidateCard(candidate: EngineMessage.Candidate, x: Float, y: Float) {
        val card = runCatching {
            com.jobeen.hime.data.merge.CandidateCardLoader.load(cardDataSource, candidate.text)
        }.getOrNull()
        if (card == null) {
            android.widget.Toast.makeText(
                context,
                context.getString(R.string.candidate_card_unavailable),
                android.widget.Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val labelOf: (com.jobeen.hime.data.merge.CandidateCardLoader.Field) -> String = { field ->
            context.getString(
                when (field) {
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.READING ->
                        R.string.candidate_card_reading
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.RADICAL ->
                        R.string.candidate_card_radical
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.STROKES ->
                        R.string.candidate_card_strokes
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.PARTS ->
                        R.string.candidate_card_parts
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.STROKE_ORDER ->
                        R.string.candidate_card_stroke_order
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.UNICODE ->
                        R.string.candidate_card_unicode
                    com.jobeen.hime.data.merge.CandidateCardLoader.Field.WUBI ->
                        R.string.candidate_card_wubi
                },
            )
        }
        confirmOverlay.showCharacterCard(
            card = card,
            labelOf = labelOf,
            items = listOf(
                ConfirmOverlay.ActionItem(context.getString(R.string.candidate_card_commit)) {
                    listener?.onCandidateSelected(candidate)
                },
                ConfirmOverlay.ActionItem(context.getString(R.string.candidate_card_copy)) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                        as? SystemClipboardManager
                    clipboard?.setPrimaryClip(
                        ClipData.newPlainText("candidate", candidate.text),
                    )
                },
                ConfirmOverlay.ActionItem(
                    context.getString(R.string.candidate_card_forget),
                    destructive = true,
                ) {
                    confirmOverlay.post {
                        confirmOverlay.confirm(
                            message = candidateForgetMessage(candidate),
                            onConfirm = { handleCandidateForget(candidate) },
                        )
                    }
                },
                ConfirmOverlay.ActionItem(context.getString(R.string.candidate_card_close)) {
                },
            ),
            cardX = x,
            cardY = y,
        )
    }

    /** 遗忘确认文案（长按遗忘与菜单遗忘共用：超 5 字截断加省略号）。 */
    private fun candidateForgetMessage(candidate: EngineMessage.Candidate): String =
        context.getString(
            R.string.candidate_forget_confirm,
            if (candidate.text.length > 5) candidate.text.take(5) + "..." else candidate.text,
        )

    /**
     * 候选上下文菜单（审计 I 项）：ConfirmOverlay 动作列居中弹出
     * （不用系统对话框：IME 服务上下文无窗口令牌；不用锚点：
     * 横条与网格的触点坐标系与 Overlay 不同，居中可避错位）。
     * 动作复用既有通道：点选 → onCandidateSelected；复制 →
     * 系统剪贴板；遗忘 → 遗忘确认（菜单本身可含遗忘，功能不丢）。
     */
    private fun showCandidateMenu(
        candidate: EngineMessage.Candidate,
        items: List<com.jobeen.hime.skin.model.CandidateMenuItem>,
    ) {
        confirmOverlay.actions(
            message = "",
            items = items.map { item ->
                item.name to {
                    when (item.action) {
                        com.jobeen.hime.skin.model.CandidateMenuAction.SELECT ->
                            listener?.onCandidateSelected(candidate)
                        com.jobeen.hime.skin.model.CandidateMenuAction.COPY -> {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as? SystemClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("candidate", candidate.text),
                            )
                        }
                        com.jobeen.hime.skin.model.CandidateMenuAction.FORGET ->
                            confirmOverlay.confirm(
                                message = candidateForgetMessage(candidate),
                                onConfirm = { handleCandidateForget(candidate) },
                            )
                    }
                }
            },
            centerHorizontal = true,
            centerVertical = true,
        )
    }

    fun onSelectionUpdate(start: Int, end: Int) {
        textEditingView.setSelection(start, end)
    }

    fun onInputChanged(text: String) {
        textEditingView.onInputChanged(text)
    }

    private fun showCopyIfRecent(text: String) {
        if (suppressCopyBanner || inlineAutofillVisible) return
        // WO52 5.2：提示条开关关时不显示复制提示条（含验证码提示）。
        if (!ClipboardManager.isPromptEnabled(context)) return
        // 接线轮 R4：提示条显示验证码优先的提示态（跟踪本条时），
        // 去重键仍用原文（提示态与原文是同一条的不同显示）。
        copyText = ClipboardManager.promptState.displayTextFor(text)
        val recentTime = ClipboardManager.lastCopyTimestamp
        // F13d：固定 5 分钟窗口改为可设定的建议超时（默认 3 秒，
        // 0 = 不显示）；超时后不弹提示条。
        val timeoutSeconds = ClipboardManager.getSuggestionTimeoutSeconds(context)
        val now = System.currentTimeMillis()
        if (recentTime <= lastShownCopyTimestamp ||
            !ClipboardSuggestionTimeout.isSuggestionFresh(recentTime, now, timeoutSeconds)
        ) return
        if (text == lastShownCopyText) return
        lastShownCopyTimestamp = recentTime
        lastShownCopyText = text
        when (state) {
            State.Idle -> state = State.Copy
            is State.Copy -> {
                // createStateRender 返回非空渲染器，先取局部量
                // 再赋值给可空属性，避免对属性用强制解包。
                val render = createStateRender(State.Copy)
                currentStateRender = render
                view.currentRenderer = render.createToolbarRenderer()
                view.invalidate()
            }

            State.Menu -> clipboardView.refresh()
            else -> {}
        }
        if (state is State.Copy) scheduleCopyTimeout(recentTime, now, timeoutSeconds)
    }

    override val view: KawaiiPanelView = KawaiiPanelView(context).also { v ->
        v.onTap = { result ->
            when (result) {
                is TouchResult.ToolbarAction -> {
                    InputFeedbacks.hapticFeedback(view)
                    if (recording && result.action is PanelAction.CloseKeyboard) {
                        onRecordingStop?.invoke()
                    } else {
                        when (result.action) {
                            PanelAction.CursorMove -> state = State.TextEditing
                            PanelAction.Clipboard -> {
                                clipboardTab = ClipboardTab.CLIPBOARD
                                state = State.Clipboard
                            }
                            PanelAction.CommandPanel -> showCommandPanel()
                            PanelAction.AssistantPanel -> showAssistantPanel()
                            is PanelAction.ClipTab -> {
                                confirmOverlay.dismiss()
                                // 切分页时编辑（不保存）与多选一并收口
                                resetClipEditState()
                                if (clipMultiActive) {
                                    clipMultiActive = false
                                    phraseMultiActive = false
                                    clipboardView.setMultiSelect(false)
                                }
                                if (clipReorderActive) {
                                    clipReorderActive = false
                                    clipboardView.setReorderMode(false)
                                }
                                if (clipSearchActive) {
                                    resetClipSearchState()
                                    (view.currentRenderer as? ToolbarRenderer)?.clipSearchMode = false
                                }
                                clipboardTab =
                                    if (result.action.isClipboard) ClipboardTab.CLIPBOARD else ClipboardTab.PHRASE
                                 (view.currentRenderer as? ToolbarRenderer)?.clipTab = clipboardTab
                                clipboardView.clipTab = clipboardTab
                                clipboardView.refresh()
                                view.invalidate()
                            }

                            PanelAction.AddPhrase -> enterAddPhraseMode()

                            PanelAction.ClearClipboard -> showClearClipboardConfirm()
                            PanelAction.ClearPhrases -> showClearPhrasesConfirm()

                            PanelAction.ClipSearch -> enterClipSearch()
                            PanelAction.ClipSearchExit -> exitClipSearch()
                            PanelAction.ClipSearchClear -> {
                                if (clipboardView.searchQuery.isEmpty()) {
                                    exitClipSearch()
                                } else {
                                    clipboardView.setSearchQuery("")
                                    (view.currentRenderer as? ToolbarRenderer)?.let { r ->
                                        if (r.clipSearchMode) r.clipSearchQuery = ""
                                    }
                                    view.invalidate()
                                }
                            }

                            PanelAction.ClipEditSave -> exitClipEdit(save = true)
                            PanelAction.ClipEditCancel -> exitClipEdit(save = false)
                            PanelAction.ClipMultiExit -> exitClipMulti()
                            PanelAction.ClipReorderExit -> exitClipReorder()
                            PanelAction.ClipMultiDelete -> handleClipMultiDelete()

                            PanelAction.SwitchKeyboard -> {
                                when (state) {
                                    State.Menu, State.Clipboard, State.TextEditing, State.Copy, State.Performance, State.CommandPanel -> state = State.Idle

                                    else -> listener?.onToolbarAction(result.action)
                                }
                            }

                            // 快捷面板（W19-6）：与 SwitchKeyboard 同口径——
                            // 浮层态先收浮层（再点一次才开面板），其余直发监听开面板。
                            PanelAction.ShortcutPanel -> {
                                when (state) {
                                    State.Menu, State.Clipboard, State.TextEditing, State.Copy, State.Performance, State.CommandPanel -> state = State.Idle

                                    else -> listener?.onToolbarAction(result.action)
                                }
                            }

                            else -> listener?.onToolbarAction(result.action)
                        }
                    }
                }

                is TouchResult.SelectCandidate -> {
                    InputFeedbacks.hapticFeedback(view)
                    InputFeedbacks.soundEffect(context, InputFeedbacks.SoundEffect.Standard)
                    listener?.onCandidateSelected(result.candidate)
                }

                // 剪贴板胶囊（§3.1-17）：点按提交建议全文（非显示截断
                // 文本），与复制提示条点按同通道（onCopyTextCommit）；
                // 提交后清提示态与胶囊，同一提示不再复现。
                is TouchResult.ClipboardCapsule -> {
                    val text = candidateCapsuleCommitText
                    if (text != null) {
                        InputFeedbacks.hapticFeedback(view)
                        InputFeedbacks.soundEffect(context, InputFeedbacks.SoundEffect.Standard)
                        listener?.onCopyTextCommit(text)
                        ClipboardManager.promptState.clear()
                    }
                    candidateCapsuleText = null
                    candidateCapsuleCommitText = null
                    capsuleTimeoutToken = null
                    view.removeCallbacks(capsuleTimeoutRunnable)
                    (view.currentRenderer as? ComposingRenderer)?.capsuleText = null
                    view.invalidate()
                }

                is TouchResult.ExpandCandidates -> {
                    expandedByDisplayMode = false
                    userCollapsedThisSession = false
                    v.setExpanded(true)
                }
                is TouchResult.CollapseCandidates -> {
                    expandedByDisplayMode = false
                    userCollapsedThisSession = true
                    v.setExpanded(false)
                }
                is TouchResult.LongPressExpand -> {
                    if (state is State.Prediction) {
                        val candidates = (state as State.Prediction).candidates
                        var predictions = true
                        candidates.forEach {
                            if (it.type != Candidate.TYPE_IME_PREDICTION) {
                                predictions = false
                                return@forEach
                            }
                        }
                        if (predictions) setCandidates(emptyList(), false, 0, 0, false, com.jobeen.hime.engine.CandidatePagingMode.SWIPE) else v.setExpanded(true)
                    }
                }

                TouchResult.LongPressClearPhrases -> showClearPhrasesConfirm()

                is TouchResult.CandidateMenu -> showCandidateMenu(result.candidate, result.items)
                is TouchResult.CandidateCard -> showCandidateCard(result.candidate, result.x, result.y)

                // K-predict：复用长按清空路径（空表 → State.Idle）；
                // 混批（非全联想）时回落展开，与长按口径一致。
                TouchResult.ClosePredictions -> {
                    if (state is State.Prediction) {
                        val candidates = (state as State.Prediction).candidates
                        val allPredictions = candidates.all {
                            it.type == Candidate.TYPE_IME_PREDICTION
                        }
                        if (allPredictions) {
                            // 引擎侧一并取消在途联想：迟到联想不再
                            // 把已关的栏重新顶出来（H2-2）。
                            listener?.onDismissPredictions()
                            setCandidates(emptyList(), false, 0, 0, false, com.jobeen.hime.engine.CandidatePagingMode.SWIPE)
                        }
                        else v.setExpanded(true)
                    }
                }

                is TouchResult.CustomKeyAction -> {
                    InputFeedbacks.hapticFeedback(view)
                    listener?.onSidePanelAction(result.action)
                }

                null -> {
                    if (state == State.Copy && copyText != null) {
                        listener?.onCopyTextCommit(copyText ?: "")
                        // 接线轮 R4：已提交的提示清掉，同一提示不再复现；
                        // 原文去重键（lastShownCopyText）仍挡回放。
                        ClipboardManager.promptState.clear()
                        state = State.Idle
                    }
                }
            }
        }

        v.onExpandChanged = { expanded, _ ->
            if (expanded) currentStateRender?.showExpand(true)
            else currentStateRender?.hideExpand()
        }

        val idleRender = createStateRender(State.Idle)
        currentStateRender = idleRender
        v.currentRenderer = idleRender.createToolbarRenderer()
    }

    fun toggleMenu() {
        if (state == State.Menu) {
            state = State.Idle
        } else {
            view.setExpanded(false)
            state = State.Menu
        }
    }

    /**
     * 打开剪贴板面板（P1-4：#showPasteboardView 键动作入口，
     * 与菜单剪贴板项同目的地、同初始页签）。
     */
    private fun isSensitiveField(): Boolean =
        (context as? ImeInputMethodService)?.currentInputEditorInfo
            ?.let { isSensitiveInputType(it.inputType) } == true

    fun showClipboard() {
        if (isSensitiveField()) return
        clipboardTab = ClipboardTab.CLIPBOARD
        clipboardView.clipTab = ClipboardTab.CLIPBOARD
        state = State.Clipboard
    }

    /** 打开文本编辑触控板（前端 text_editor 命令入口）。 */
    fun showTextEditing() {
        view.setExpanded(false)
        state = State.TextEditing
    }

    /** 打开性能面板（P2-10：#keyboardPerformance 键动作与菜单入口）。 */
    fun showPerformance() {
        state = State.Performance
    }

    /**
     * 打开命令面板（工具栏“命令面板”／#toggleCommandView）：
     * 进态后异步拉 AiRepository 的全部指令填表——设置页新加的
     * 自定义指令下次打开自动出现，不写死四条。
     */
    fun showCommandPanel() {
        if (isSensitiveField()) return
        state = State.CommandPanel
        appScope.launch {
            val instructions = withContext(Dispatchers.IO) {
                aiRepository.ensureSeeded()
                aiRepository.getInstructions()
            }
            commandPanelView.setInstructions(instructions)
        }
    }

    /** AI 指令执行器与仓库（与设置页同一份数据、同一 Runner）。 */
    private val aiRepository: AiRepository by lazy { AiRepository.get(context) }
    private val aiRunner: AiInstructionRunner by lazy { AiInstructionRunner(aiRepository) }

    /**
     * F12 助手面板控制器（工具栏“AI 助手”入口）：选中文字预填进面板输入框，
     * 不读剪贴板、不读周围正文；确认上屏走面板 listener 的字面提交通道。
     */
    private val assistantPanelController: AssistantPanelController? by lazy {
        val service = context as? ImeInputMethodService ?: return@lazy null
        AssistantPanelController(
            service = service,
            scope = appScope,
            repository = aiRepository,
            commitText = { text -> listener?.onCommandResultCommit(text) },
        )
    }

    /** 打开助手面板（工具栏“AI 助手”）：面板打不开时只提示，不提交任何文字。 */
    fun showAssistantPanel() {
        if (isSensitiveField()) return
        val controller = assistantPanelController ?: return
        if (!controller.showForSelection(selectedTextSnapshot())) {
            showGroupToast(context.getString(R.string.assistant_panel_unavailable))
        }
    }

    /** 在途的指令运行（流式）；离态取消，不提交。 */
    private var commandRunJob: Job? = null

    fun cancelCommandRunForFieldChange() = cancelCommandRun()

    /** 离开命令面板态的收口：在途运行取消、运行态复位。 */
    private fun cancelCommandRun() {
        commandRunJob?.cancel()
        commandRunJob = null
        commandPanelView.setRunning(false)
    }

    /** 输入框选中文字快照（读不到为空串；与语音撤销／引擎同款取法）。 */
    private fun selectedTextSnapshot(): String = if (isSensitiveField()) "" else runCatching {
        (context as? ImeInputMethodService)?.activeInputConnection()
            ?.getSelectedText(0)?.toString().orEmpty()
    }.getOrDefault("")

    /** 系统剪贴板文本快照（与设置页 clipboardText() 同款）。 */
    private fun clipboardTextSnapshot(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? SystemClipboardManager
        return runCatching { cm?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty() }
            .getOrDefault("")
    }

    /**
     * 点某条指令：快照输入（选中优先、没选中取剪贴板），空输入
     * 只提示不跑；否则按设置页 C-L-17 同款确认（服务商名＋将
     * 发送的文字前 200 字），确认才跑。
     */
    private fun onCommandInstructionClick(instruction: AIInstruction) {
        if (commandRunJob?.isActive == true) return
        val selected = selectedTextSnapshot()
        val clipboard = clipboardTextSnapshot()
        val input = CommandPanelView.resolveInput(selected, clipboard)
        if (input.isBlank()) {
            showGroupToast(context.getString(R.string.ai_no_input))
            return
        }
        appScope.launch {
            val providerName = withContext(Dispatchers.IO) {
                val provider = instruction.providerID?.let { aiRepository.getProviderById(it) }
                    ?: aiRepository.getDefaultProvider()
                provider?.name.orEmpty()
            }
            // 查服务商期间用户已离开面板：确认框不再弹出。
            if (state != State.CommandPanel) return@launch
            val preview = if (input.length > 200) {
                input.take(200) + "\n（共 ${input.length} 字，将全部发送）"
            } else {
                input
            }
            confirmOverlay.confirm(
                message = context.getString(R.string.ai_run_confirm, providerName, preview),
                onConfirm = {
                    // 只传已确认的输入，另一快照不进上下文。
                    if (selected.isNotBlank()) {
                        runCommandInstruction(instruction, input, input, "")
                    } else {
                        runCommandInstruction(instruction, input, "", input)
                    }
                },
            )
        }
    }

    /**
     * 跑指令：AiInstructionRunner 流式执行，跑完把结果经字面通道
     * 回填（替换选中的文字；剪贴板来源时在光标处上屏），回键盘；
     * 出错只提示、留在面板；空白结果不回填。
     */
    private fun runCommandInstruction(
        instruction: AIInstruction,
        input: String,
        selectedText: String,
        clipboardText: String,
    ) {
        if (commandRunJob?.isActive == true) return
        if (isSensitiveField()) return
        val gate = InputKeyGate()
        val startEpoch = gate.capture()
        val startField = InputFieldKey.of(
            (context as? ImeInputMethodService)?.currentInputEditorInfo,
        )
        commandPanelView.setRunning(true)
        commandRunJob = appScope.launch {
            val acc = StringBuilder()
            var error: AiStreamEvent.Error? = null
            try {
                val run = withContext(Dispatchers.IO) {
                    aiRunner.run(
                        instructionId = instruction.id,
                        input = input,
                        context = AiInstructionContext(
                            pasteboardContent = clipboardText,
                            selectedText = selectedText,
                        ),
                    )
                }
                if (run == null) {
                    error = AiStreamEvent.Error(
                        message = context.getString(R.string.ai_run_failed),
                    )
                } else {
                    withContext(Dispatchers.IO) {
                        run.events.collect { event ->
                            when (event) {
                                is AiStreamEvent.Delta -> acc.append(event.text)
                                is AiStreamEvent.Error -> error = event
                                else -> Unit
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                // 离态取消：不提交、不提示，运行态由离态收口复位。
                return@launch
            } catch (e: Exception) {
                error = AiStreamEvent.Error(message = e.message.orEmpty())
            }
            commandPanelView.setRunning(false)
            val runError = error
            if (runError != null) {
                showGroupToast(
                    CommandPanelView.resolveErrorText(
                        runError,
                        context.getString(R.string.ai_missing_token),
                    ) { res -> context.getString(res) },
                )
                return@launch
            }
            val result = acc.toString()
            if (!CommandPanelView.shouldCommit(result)) {
                showGroupToast(context.getString(R.string.ai_empty_result))
                return@launch
            }
            val freshField = InputFieldKey.of(
                (context as? ImeInputMethodService)?.currentInputEditorInfo,
            )
            if (!gate.isCurrent(startEpoch) || freshField != startField || isSensitiveField()) {
                return@launch
            }
            listener?.onCommandResultCommit(result)
            returnToKeyboard()
        }
    }

    /**
     * 粘贴后返回键盘（2026-10-29 批量第 4 项）：与工具栏切键盘键在
     * 剪贴板态的回落同口径（剪贴板态 → Idle），其余态不动。
     */
    override fun returnToKeyboard() {
        if (state == State.Clipboard || state == State.Performance || state == State.CommandPanel) state = State.Idle
    }

    private var addPhraseActive = false

    private fun enterAddPhraseMode() {
        addPhraseActive = true
        state = State.Idle
        listener?.onEnterAddPhraseMode()
    }

    override fun exitAddPhraseMode() {
        if (!addPhraseActive) return
        addPhraseActive = false
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        confirmOverlay.dismiss()
        // 取消工具栏未触发的延迟点击（Palette/CloseKeyboard），避免输入结束后迟到执行
        view.cancelDelayedTaps()
        // F13d：取消提示条超时收起的待执行回调，避免旧 panel 的回调迟到
        view.removeCallbacks(copyTimeoutRunnable)
        // 清理全局静态回调（仅当还是我们注册的才清，避免误清新 panel 的）
        if (ClipboardManager.onNewEntry === clipNewEntryCallback) ClipboardManager.onNewEntry = null
        if (ClipboardManager.onContentChanged === clipContentChangedCallback) ClipboardManager.onContentChanged = null
        if (PhraseManager.onContentChanged === phraseContentChangedCallback) PhraseManager.onContentChanged = null
        if (addPhraseActive) {
            addPhraseActive = false
            listener?.onAddPhraseCancel()
        }
        state = State.Idle
    }

    fun onStartInputView() {
        // 重新注册全局回调（onFinishInputView 已清理）
        ClipboardManager.onNewEntry = clipNewEntryCallback
        ClipboardManager.onContentChanged = clipContentChangedCallback
        PhraseManager.onContentChanged = phraseContentChangedCallback
        // 剪贴板已改为事件驱动（OnPrimaryClipChangedListener），这里只做一次性补偿检查：
        // 进程不存活期间的复制由 ClipboardManager.startMonitoring 补偿，
        // 键盘打开前 500ms 内的复制由下面两次检查覆盖，不再每 2 秒轮询
        appScope.launch {
            ClipboardManager.checkCurrentClipboard(context)
            checkPendingCopy()
        }
        view.postDelayed({
            appScope.launch {
                ClipboardManager.checkCurrentClipboard(context)
                checkPendingCopy()
            }
        }, 500L)
    }

    private fun checkPendingCopy() {
        if (suppressCopyBanner || inlineAutofillVisible) return
        // WO52 5.2：提示条开关关时不显示复制提示条（含验证码提示）。
        if (!ClipboardManager.isPromptEnabled(context)) return
        if (state != State.Idle) return
        val text = ClipboardManager.lastCopyText ?: return
        if (text == lastShownCopyText) return
        val time = ClipboardManager.lastCopyTimestamp
        // F13d：与 showCopyIfRecent 同口径，固定 5 分钟改为可设定超时。
        val timeoutSeconds = ClipboardManager.getSuggestionTimeoutSeconds(context)
        val now = System.currentTimeMillis()
        if (time > lastShownCopyTimestamp &&
            ClipboardSuggestionTimeout.isSuggestionFresh(time, now, timeoutSeconds)
        ) {
            // 接线轮 R4：同 showCopyIfRecent，显示取提示态，记录仍用原文。
            copyText = ClipboardManager.promptState.displayTextFor(text)
            lastShownCopyTimestamp = time
            lastShownCopyText = text
            state = State.Copy
            scheduleCopyTimeout(time, now, timeoutSeconds)
        }
    }

    @SuppressLint("UseCompatLoadingForDrawables")
    override fun setCandidates(
        list: List<EngineMessage.Candidate>,
        hasMore: Boolean,
        highlightedIndex: Int,
        pageNo: Int,
        isLastPage: Boolean,
        pagingMode: com.jobeen.hime.engine.CandidatePagingMode,
    ) {
        // 代次重投（I-M4）：延迟重投只执行仍是最新代次的帧。
        val generation = ++candidateGeneration
        // 候选条剪贴板胶囊（§3.1-17）：每批候选到达时按提示态与
        // F13d 超时重算；状态切换时由 state setter／createStateRender
        // 从字段取值同步到渲染器。
        refreshCandidateCapsule()
        if (!view.isLaidOut) {
            view.post {
                if (shouldApplyDeferredCandidates(generation, candidateGeneration)) {
                    setCandidates(list, hasMore, highlightedIndex, pageNo, isLastPage, pagingMode)
                }
            }
            return
        }
        candidateGrid.hasMoreCandidates = hasMore
        // 翻页钮态（WO52 1.1）：native 模式按页号／末页过滤上一页／下一页。
        candidateGrid.setPagingState(pageNo, isLastPage, pagingMode)
        // 「已加载原始条数」按引擎口径累计（过滤前），供追加时与 total
        // 同口径判定是否到底；过滤后条数与 total 比会多打空往返
        rawCandidateLoaded = list.size
        // 本机字体无字形的单字候选（扩展区生僻字）不进列表：显示出来
        // 是方框、点选打出对方也看不到。生僻字开关关时扩展区单字一律
        // 不进列表（与无字形过滤同口径、共用原始计数）。条带与网格
        // 共用此列表，一致
        val showRare = CandidateManager.isRareCharactersEnabled(context)
        val displayList = list.filter {
            candidateGrid.isDisplayable(it) && (showRare || !RareCharPolicy.isRareChar(it.text))
        }
        // 高亮下标经字形过滤重映射：高亮项被滤掉时无可见高亮（-1），
        // 不把绿标错给另一候选（空格提交的仍是 Rime 侧原高亮项）。
        val visibleHighlighted = list.getOrNull(highlightedIndex)
            ?.let { displayList.indexOf(it) } ?: -1
        if (clipSearchActive || clipEditActive) {
            // 文本输入态（搜索/编辑）钉住：不切换面板状态，
            // 工具栏在输入框与候选行之间轮显
            when {
                displayList.isNotEmpty() -> {
                    val r = view.currentRenderer
                    if (r is ComposingRenderer) {
                        r.candidates = displayList
                        r.highlightedIndex = visibleHighlighted
                        r.capsuleText = candidateCapsuleText
                    } else {
                        view.currentRenderer =
                            ComposingStateRender(
                                renderContext, displayList, visibleHighlighted, generation.toLong(),
                                capsuleText = candidateCapsuleText,
                            ).createToolbarRenderer()
                    }
                }
                list.isNotEmpty() && hasMore -> {
                    // 整屏无字形且还有更多：续取穿过去（不切组字态）
                    view.post { listener?.onRequestMoreCandidates() }
                }
                else -> {
                    // 组字结束（选词已上屏改道输入，或清空）：恢复输入框工具栏。
                    // 优先序 编辑 > 多选 > 搜索：多选可叠加在搜索之上进组字，
                    // 漏掉多选分支会让工具栏恢复成搜索框而多选状态与选中
                    // 还在、却没有删除/取消/计数（隐形多选）
                    if (view.currentRenderer !is ToolbarRenderer) {
                        view.currentRenderer = newClipToolbarRenderer().also { r ->
                            when {
                                clipEditActive -> applyEditFields(r)
                                clipMultiActive -> applyMultiFields(r)
                                else -> applySearchFields(r)
                            }
                        }
                    }
                }
            }
            view.invalidate()
            return
        }
        if (displayList.isEmpty() && list.isNotEmpty() && hasMore) {
            // 整屏被滤光且引擎还有更多：保持组字空态并续取下一页穿过
            // 无字形带，不要清成 Idle——那样追加页回来会因非组字态被
            // 丢弃、候选就此消失。续取链由引擎侧 200 封顶收口，真到底
            // 时追加空页关闭 hasMore。原始列表为空是真清空信号，不走此路
            state = State.Composing(emptyList(), revision = generation.toLong())
            view.post { listener?.onRequestMoreCandidates() }
            view.invalidate()
            return
        }
        val list = displayList
        if (list.isEmpty()) {
            expandedByDisplayMode = false
            userCollapsedThisSession = false
            view.setExpanded(false)
            view.scrollX = 0f
            if (state !is State.Menu) state = State.Idle
        } else if (state is State.TextEditing) {
            // 编辑态下保持工具栏渲染器，不切换为组字渲染器（右侧入口才正确）。
            // 幂等守卫：旧实现每批候选都重走 applyStateRender——hide+show 展开
            // 视图、120ms 动画反复重启、新建 ToolbarRenderer，编辑态可见闪烁
            if (currentStateRender !is TextEditingStateRender) applyStateRender(state)
        } else {
            if (state is State.Copy) state = State.Idle
            view.scrollX = 0f
            var predictions = true
            list.forEach {
                if (it.type != Candidate.TYPE_IME_PREDICTION) {
                    predictions = false
                    return@forEach
                }
            }
            state = if (predictions) {
                State.Prediction(list, visibleHighlighted, generation.toLong())
            } else {
                State.Composing(list, visibleHighlighted, generation.toLong())
            }
            // 候选字显示模式：纵向自动展开网格、切回水平主动收起
            // 模式展开、纵向手动收起不被下一键强制展开（策略见
            // CandidateDisplayModePolicy）。
            when (CandidateDisplayModePolicy.decide(
                vertical = com.jobeen.hime.input.KeyboardPagePrefs
                    .isDisplayVertical(context),
                predictions = predictions,
                expandedByMode = expandedByDisplayMode,
                userCollapsed = userCollapsedThisSession,
            )) {
                DisplayModeAction.EXPAND -> {
                    expandedByDisplayMode = true
                    view.setExpanded(true)
                }
                DisplayModeAction.COLLAPSE -> {
                    expandedByDisplayMode = false
                    view.setExpanded(false)
                }
                DisplayModeAction.NONE -> Unit
            }
            // 展开态的网格更新已由 state setter 的同态复用分支（或跨态时
            // applyStateRender 的 showExpand）完成，此处再调一次是每键全量
            // 网格布局 ×2，旧实现一直双跑
        }
        view.invalidate()
    }

    /**
     * 分页补取的追加页：并入当前组字/预测列表后走 state setter 的同态
     * 复用分支原地更新（渲染器与展开网格同步）。非候选态忽略——补取请求
     * 只由展开网格触发，回来时若用户已选词/清屏，追加页无处可放。
     */
    override fun appendCandidates(list: List<EngineMessage.Candidate>, total: Int) {
        if (list.isEmpty()) {
            candidateGrid.hasMoreCandidates = false
            return
        }
        // 原始口径累计（过滤前），与引擎侧 total 同口径判定是否到底
        rawCandidateLoaded += list.size
        // 同 setCandidates：先滤掉本机无字形的单字与（开关关时）扩展区
        // 生僻字。整页被滤光说明正处在一整带无字形生僻字里——不收尾，
        // 直接续取下一页穿过去（引擎侧有 200 封顶，续取链有界；真到底
        // 时引擎回空页走上面的收尾）
        val showRare = CandidateManager.isRareCharactersEnabled(context)
        val displayable = list.filter {
            candidateGrid.isDisplayable(it) && (showRare || !RareCharPolicy.isRareChar(it.text))
        }
        if (displayable.isEmpty()) {
            // 先按原始口径收口「还有更多」：这一页若已是末页（total 已
            // 确定且原始计数已达），整页滤光也只是到底，不该多打一次
            // 空补取、更不该把 hasMore=true 粘住。仍有更多才续取
            candidateGrid.hasMoreCandidates = total < 0 || rawCandidateLoaded < total
            if (candidateGrid.hasMoreCandidates) {
                // 延迟一拍再续取：本页的引擎任务此刻可能还没复位防重入
                // 标志，同步调用会被它吞掉、续取链就此断掉
                view.post { listener?.onRequestMoreCandidates() }
            }
            return
        }
        when (val s = state) {
            is State.Composing -> {
                val merged = s.candidates + displayable
                candidateGrid.hasMoreCandidates = total < 0 || rawCandidateLoaded < total
                // 追加页接在后面，前页下标不变，高亮原样保留
                // 追加页与首屏同代次：代次沿用基帧（网格门等号放行），
                // 缺省 0 会使合并态跌回未版本化、迟到旧追加页失去代次约束
                state = State.Composing(merged, s.highlightedIndex, s.revision)
            }
            is State.Prediction -> {
                val merged = s.candidates + displayable
                candidateGrid.hasMoreCandidates = total < 0 || rawCandidateLoaded < total
                state = State.Prediction(merged, s.highlightedIndex, s.revision)
            }
            else -> {}
        }
    }

    override fun onPossibleCandidatePinYin(pinyins: List<CandidatePinYin>) {
        candidateGrid.onPossibleCandidatePinYin(pinyins)
    }

    /**
     * 面板上次按其刷新的键盘类型（G1/G2 类型感知刷新）：面板共享、
     * 不持有状态管理器，类型由窗口层在键盘变化时传进来；未传时
     * 沿用上次类型（通知/方向刷新不把类型色板打回包级），从未传
     * 过时取包级（旧行为）。
     */
    private var lastPanelType: String? = null

    override fun refreshTheme() {
        refreshTheme(null)
    }

    fun refreshTheme(type: String?) {
        val effectiveType = type ?: lastPanelType
        lastPanelType = effectiveType
        // 同一配色只解析一次再分发：旧实现每个子视图各 resolve 一遍（共 5 次，
        // 每次都读主题配置并构建整套 ColorScheme）
        renderContext.invalidateDisplaySettings()
        renderContext.externalPanel = panelSkinSnapshot(context, effectiveType)?.style?.externalPanel
        val colors = panelColorScheme(context, effectiveType)
        view.refreshTheme(effectiveType)
        candidateGrid.refreshTheme(context, effectiveType)
        clipboardView.refreshTheme(colors)
        menuGridView.refreshTheme(colors)
        textEditingView.refreshTheme(colors)
        confirmOverlay.refreshTheme(colors)
    }
}

/**
 * 延迟重投的代次判定（纯函数，可单测；I-M4）：只有捕获代次仍
 * 是最新代次时才执行重投——期间已有更新的 setCandidates 进入，
 * 旧帧即过期丢弃，不覆盖新表。
 */
internal fun shouldApplyDeferredCandidates(capturedGeneration: Int, currentGeneration: Int): Boolean =
    capturedGeneration == currentGeneration

/**
 * SF-16 浏览器网址建议入口（纯函数，可单测）：只取已算出的提取引擎
 * 命中里的首条链接命中。链接命中只产自 ClipExtractEngine 的
 * linkPattern（只放行 https?://），不另写正则、不跑全量分组。
 */
internal fun firstClipboardUrl(extractMatches: List<ClipExtractMatch>): String? =
    extractMatches.firstOrNull { it.kind == ClipExtractEngine.KIND_LINK }?.text

/**
 * SF-16 纵深防御（纯函数，可单测）：打开剪贴板网址前的 scheme 白名单。
 * 剪贴板内容不可信（任意应用可写），只放行 http/https；intent:/tel:/
 * ftp:/javascript:/data: 与无 scheme 的一律拒绝。字符串级判定，不依赖
 * android.net.Uri，JVM 可测；scheme 大小写不敏感。
 */
internal fun isAllowedClipboardUrl(url: String): Boolean {
    val scheme = url.substringBefore("://", "").lowercase()
    return scheme == "http" || scheme == "https"
}
