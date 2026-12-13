package com.jobeen.hime.input

import android.inputmethodservice.InputMethodService
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.ai.AiRepository
import com.jobeen.hime.data.ai.ByokCloudEngine
import com.jobeen.hime.data.ai.EngineResult
import com.jobeen.hime.data.merge.Assistant
import com.jobeen.hime.data.merge.InputPathRouter
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.skin.diag.DiagLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 助手域（核验确认项 2 拆分）：从 [KeyActionHandler] 逐字搬移，
 * 行为一字不改。覆盖 F12 助手面板触发与直填回退。单任务守卫
 * （assistantBusy／assistantJob）随本域走——只被直填路径使用。
 * 纪元门由 [KeyActionHandler] 持有、构造时传入同一实例；提交
 * 回调即符号成对域的 commitOrPair（回填与各分支统一成对口径）。
 */
internal class KeyActionAssistant(
    private val service: InputMethodService,
    private val gate: InputKeyGate,
    private val commit: (String) -> Unit,
) {

    // 助手异步守卫（D S3）：同一时刻只跑一个任务，新触发取消旧任务；
    // 回填前复检会话纪元，切框/切会话丢弃，杜绝错位上屏。
    private val assistantBusy = AtomicBoolean(false)
    @Volatile private var assistantJob: Job? = null

    /**
     * 助手异步执行（F12）：触发词命中后先弹助手面板（预览＋确认上屏），
     * 面板打不开（无窗口 token，如键盘未展开）时回退旧直填路径
     * [runAssistantDirect]，行为与合入前一致。未配端点时面板显示
     * 未配置态、绝不联网；取消／失败时提交原文，不吞输入。
     */
    fun runAssistantAsync(
        decision: InputPathRouter.RouteDecision,
        originalText: String,
    ) {
        val ims = service as? ImeInputMethodService
        val panelShown = if (ims != null) {
            runCatching {
                assistantPanelController?.showForTrigger(
                    intent = decision.intent,
                    contextText = decision.contextText,
                    originalText = originalText,
                    epochCapture = { gate.capture() },
                    epochIsCurrent = { token -> gate.isCurrent(token) },
                ) ?: false
            }.getOrDefault(false)
        } else {
            false
        }
        // 无预览面不直发云端：提交原文，不吞输入。
        if (!panelShown) commit(originalText)
    }

    /** F12 助手面板控制器（触发词路径；与 KawaiiPanel 的工具栏入口各建实例，互不抢弹窗）。 */
    private val assistantPanelController: AssistantPanelController? by lazy {
        val ims = service as? ImeInputMethodService ?: return@lazy null
        AssistantPanelController(
            service = ims,
            scope = appScope,
            repository = AiRepository.get(ims),
            commitText = { text -> commit(text) },
        )
    }

    /**
     * 助手直填回退（D S3 原路径，面板打不开时用）：appScope（主线程）发起，
     * 网络在 IO 线程。守卫：单任务（新触发取消旧任务）、处理中不重复触发、
     * 回填前复检 InputKeyGate 纪元（切框/切会话丢弃，不写入新框）。
     * 回填走 commitOrPair，与其余分支统一符号成对口径；
     * engine 为空时回退原样提交并记日志，杜绝命中即丢字（A 修-3）。
     * 未配置端点（request 为 null）直接原样提交，绝不联网。
     */
    fun runAssistantDirect(
        decision: InputPathRouter.RouteDecision,
        originalText: String,
    ) {
        // 连接只认服务商一份：直填回退与面板同走 BYOK，未配服务商
        // 时引擎返回失败、回退原文，绝不联网编造。
        val prompt = Assistant.buildPrompt(decision.intent, decision.contextText)
        if (prompt.isBlank()) {
            commit(originalText)
            return
        }
        if (!assistantBusy.compareAndSet(false, true)) {
            // 处理中重复触发：取消旧任务＋立即原样回退，不叠加第二次等待。
            assistantJob?.cancel()
            DiagLog.w("keymap", "assistant_busy_fallback", emptyMap())
            commit(originalText)
            return
        }
        val capturedEpoch = gate.capture()
        assistantJob = appScope.launch {
            try {
                backfillAsyncText(
                    work = {
                        val engine = ByokCloudEngine(AiRepository.get(service))
                        val cleaned = when (val result = engine.complete("", prompt)) {
                            is EngineResult.Ok -> result.text
                            is EngineResult.Fail -> ""
                        }
                        when {
                            cleaned.isBlank() -> null
                            EngineFactory.current() == null -> {
                                DiagLog.w("keymap", "assistant_engine_null_fallback", emptyMap())
                                null
                            }
                            else -> cleaned
                        }
                    },
                    originalText = originalText,
                    isCurrent = { gate.isCurrent(capturedEpoch) },
                    onStale = { DiagLog.w("keymap", "assistant_stale_dropped", emptyMap()) },
                    onFailure = { ex ->
                        DiagLog.w(
                            "keymap", "assistant_async_failed",
                            mapOf("error" to ex.javaClass.simpleName),
                        )
                    },
                    commit = { text -> commit(text) },
                )
            } finally {
                assistantBusy.set(false)
            }
        }
    }
}

/**
 * 异步回填骨架（G4-P2-1 接缝）：助手直填与外部真 IPC 两处 launch 体共用，
 * 取消语义只此一处实现——work 在 IO 上跑、取消显式重抛、回填前
 * ensureActive＋复检纪元；取消后绝不再提交。失败仅当纪元仍当前时
 * 回退原文。work 返回拟提交文本，null 即回退原文。
 */
internal suspend fun backfillAsyncText(
    work: suspend () -> String?,
    originalText: String,
    isCurrent: () -> Boolean,
    onStale: () -> Unit,
    onFailure: (Throwable) -> Unit,
    commit: (String) -> Unit,
) {
    try {
        val text = withContext(Dispatchers.IO) {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
        // 取消在 withContext 返回后、提交前到达亦须拦截：提交本身无挂起
        // 点，一旦越过本行即同步提交，取消再也插不进来。
        currentCoroutineContext().ensureActive()
        if (!isCurrent()) {
            onStale()
            return
        }
        commit(text ?: originalText)
    } catch (e: CancellationException) {
        throw e
    } catch (ex: Exception) {
        if (isCurrent()) {
            onFailure(ex)
            runCatching { commit(originalText) }
        } else {
            onStale()
        }
    }
}
