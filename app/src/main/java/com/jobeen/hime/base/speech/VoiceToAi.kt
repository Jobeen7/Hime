// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import android.view.inputmethod.InputConnection
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 语音识别结果 → AI 的桥（E10）。
 *
 * 语音链路的唯一收口：会话结算时，定稿文本一律先交到这里，
 * 再决定是只上屏（原来的行为）还是发给当前 AI 模式。
 * 调用方拿到的 final 文本自己不要再上屏；发没发 AI 由返回值
 * 告知（只用于结算尾的分支，行为已经全在这里决定）。
 *
 * 行为（与方案卡一致）：
 * - 发送时机三档：仅已进 AI 模式（默认，未进模式只上屏）／
 *   始终发（未进模式用默认模式）／从不发（退化成纯语音输入）。
 * - 太短不发（默认 2 字）、太长截断（默认 500 字）。
 * - 纠错提示词叠在模式提示词前面，不改动模式自己的提示词。
 * - 原文照常进回退账本：无论发不发 AI、上不上屏，识别原文
 *   与 AI 结果都记账，可用既有撤销路径（退格上滑／#undo）
 *   整段退回。
 * - 单飞：上一条请求未回时新的一条不上 AI、只上屏原文。
 * - 换框丢弃：AI 结果回来时发起框已结束，整段丢弃（与
 *   SherpaSpeechClient 的编辑器纪元门同口径）。
 *
 * Hime 原生命名；纠错提示词默认文案是 Hime 自拟。
 * 失败补上屏：只在原文尚未上屏时才补，原文已在屏上时不重复补。
 */
object VoiceToAi {

    /** AI 返回文本的最小长度上限（与 maxChars 的 4 倍取大者）。 */
    private const val MIN_MAX_AI_OUTPUT_CHARS = 8192

    /**
     * 模式源覆盖点：未来驻留模式落地后把 [VoiceAiModeSource]
     * 实现赋给这里；未设置时用 F12 接线（[VoiceAiEngineChain]）。
     * 见 [VoiceAiMode] 类注。
     */
    var modeSourceOverride: VoiceAiModeSource? = null

    /** 调用器覆盖点：如需改走别的调用链，把实现赋给这里；未设置时用 F12 接线。 */
    var callerOverride: VoiceAiCaller? = null

    sealed interface Decision {
        /** 只上屏（原来的行为）。 */
        data object CommitOnly : Decision

        /** 发给该模式；[sendText] 是截断后的发送文本。 */
        data class Send(val mode: VoiceAiMode, val sendText: String) : Decision
    }

    /**
     * 纯决策：要不要发、发给哪个模式、发多少字。
     * 顺序：先问「要不要发」，
     * 再决定「要不要上屏」——顺序不能反，否则未进模式时会把
     * 原文吞掉。空文本返回 [Decision.CommitOnly]（调用方在
     * [handleFinal] 里先清组字，不走到这里）。
     */
    fun decide(
        text: String,
        settings: VoiceToAiSettings,
        modes: VoiceAiModeSource,
    ): Decision {
        val source = text.trim()
        if (source.isEmpty()) return Decision.CommitOnly
        if (!settings.enabled) return Decision.CommitOnly
        if (source.length < settings.minChars) return Decision.CommitOnly
        var mode = modes.currentMode()
        if (mode == null && settings.alwaysSend) mode = modes.defaultMode()
        if (mode == null) return Decision.CommitOnly
        val send = if (source.length > settings.maxChars) {
            source.take(settings.maxChars)
        } else {
            source
        }
        return Decision.Send(mode, send)
    }

    /**
     * 语音纠错提示词＋模式提示词：两层都进 system，user 只放识别
     * 原文。开关关着／纠错提示词为空／模式提示词为空时退化为单层。
     */
    fun stackPrompt(mode: VoiceAiMode, settings: VoiceToAiSettings): String {
        if (!settings.stackFixPrompt) return mode.systemPrompt
        val fix = settings.fixPrompt.trim()
        if (fix.isEmpty()) return mode.systemPrompt
        val main = mode.systemPrompt.trim()
        return if (main.isEmpty()) fix else "$fix\n\n$main"
    }

    /**
     * 与 SherpaSpeechClient 原来那段相同：先组合再收尾，能替换掉
     * partial。返回是否成功落到编辑框——只有成功才应该记账，
     * 否则账本会多出一笔「屏幕上并不存在的文字」，下次回退会连带
     * 删掉前面的正文。
     */
    fun commitRecognized(ic: InputConnection, text: String): Boolean {
        return runCatching {
            // 两步的布尔结果都要认：编辑器拒绝时返回 false，
            // 不记幽灵账（否则日后撤销会删掉用户原有的同文）。
            val composed = ic.setComposingText(text, 1)
            val finished = ic.finishComposingText()
            composed && finished
        }.getOrElse { e ->
            Timber.w(e, "voice ai: commit failed")
            false
        }
    }

    /** 上屏并记账：提交成功才登记回退账本。 */
    fun commitAndRecord(ic: InputConnection, text: String): Boolean {
        if (!commitRecognized(ic, text)) return false
        VoiceUndoLedger.recordCommittedSegment(text)
        return true
    }

    /** 不同时上屏：必须清掉识别过程中留下的组合文本，否则一半在
     * 组合区、AI 结果又插在它后面，正文会串。 */
    fun clearComposing(ic: InputConnection) {
        runCatching {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        }.onFailure { Timber.w(it, "voice ai: clear composing failed") }
    }

    private val inFlight = AtomicBoolean(false)

    /**
     * 发送半程（[handleFinal] 的 Send 分支，结算尾直接调用）：
     * 单飞守卫 → 按 commitSource 上屏原文或清组字 → 状态提示 →
     * 起请求；结果回来按发起框纪元丢弃／回填／失败补屏。
     * 调用方保证 [source] 非空（定稿展示文本）。
     *
     * @return true＝请求已发起；false＝上一条在飞，本次已退回只上屏原文。
     */
    fun handleSend(
        ic: InputConnection,
        source: String,
        send: Decision.Send,
        settings: VoiceToAiSettings,
        caller: VoiceAiCaller,
        scope: CoroutineScope,
        mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
        isEditorCurrent: () -> Boolean = { true },
        showToast: (String) -> Unit = {},
    ): Boolean {
        if (!inFlight.compareAndSet(false, true)) {
            showToast("AI 正在处理上一条")
            commitAndRecord(ic, source)
            return false
        }

        if (settings.commitSource) {
            commitAndRecord(ic, source)
        } else {
            clearComposing(ic)
        }
        if (settings.showStatus) {
            showToast("语音已发给「${send.mode.name}」，处理中…")
        }
        val prompt = stackPrompt(send.mode, settings)
        val timeoutMs = settings.timeoutSec * 1000
        scope.launch {
            try {
                // 调用方实现可能阻塞（如 HttpURLConnection），一律放 IO。
                val result = withContext(Dispatchers.IO) {
                    caller.chat(prompt, send.sendText, timeoutMs)
                }
                if (!isEditorCurrent()) {
                    Timber.i("voice ai: editor changed, drop ai result")
                    return@launch
                }
                result
                    .onSuccess { out ->
                        withContext(mainDispatcher) {
                            if (!isEditorCurrent()) return@withContext
                            // AI 输出长度上限：发送文本已有 maxChars
                            // 截断，返回文本同样封顶，防单次响应把
                            // 兆级文本灌进编辑框。超限整段丢弃。
                            val maxOutChars = maxOf(MIN_MAX_AI_OUTPUT_CHARS, settings.maxChars * 4)
                            if (out.length > maxOutChars) {
                                Timber.w("voice ai: result too long len=%d", out.length)
                                if (settings.showStatus) showToast("AI 结果过长，已丢弃")
                            } else if (out.isNotEmpty()) {
                                // AI 结果追加在原文后面；commitText 成功才记账。
                                if (runCatching { ic.commitText(out, 1) }.getOrDefault(false)) {
                                    VoiceUndoLedger.recordCommittedSegment(out)
                                }
                            }
                        }
                        Timber.i("voice ai: result committed, mode kept")
                    }.onFailure { e ->
                        Timber.w(e, "voice ai: request failed")
                        withContext(mainDispatcher) {
                            if (!isEditorCurrent()) return@withContext
                            // 失败补上屏：只在原文尚未上屏时补；原文已在
                            // 屏上时再补会重复。
                            if (settings.commitOnFail && !settings.commitSource) {
                                commitAndRecord(ic, source)
                            }
                            if (settings.showStatus) {
                                showToast("AI 失败：${e.message ?: "未知错误"}")
                            }
                        }
                    }
            } catch (e: Throwable) {
                Timber.w(e, "voice ai: send failed")
                withContext(mainDispatcher) {
                    if (isEditorCurrent() && settings.showStatus) {
                        showToast("AI 失败：${e.message ?: "未知错误"}")
                    }
                }
            } finally {
                inFlight.set(false)
            }
        }
        return true
    }

    /**
     * 识别结束后的 AI 出口。由 SherpaSpeechClient 的两条结算尾
     * （finishSession／settlePreviousSession）在定稿已算出、写屏
     * 门控全过之后调用；调用方不要再自己上屏、不要再
     * finishComposingText、不要再登记账本——上屏与记账全在这里。
     *
     * @param ic 当前输入连接（调用方已确认为有效连接）。
     * @param text 定稿展示文本（已过繁简转换）。
     * @param scope AI 请求的协程作用域（服务级作用域，结算尾结束
     *   后请求仍可继续）。
     * @param mainDispatcher AI 结果回填的线程（默认主线程；单测
     *   传 [Dispatchers.Unconfined][kotlinx.coroutines.Dispatchers.Unconfined]）。
     * @param isEditorCurrent 发起框是否仍是当前框；已换框时结果
     *   整段丢弃、不写屏、不提示。
     * @param showToast 状态提示出口（默认空操作；生产传 ToastUtil）。
     * @return true＝已经把这段文字发给 AI；false＝只上屏（原来的行为）。
     */
    fun handleFinal(
        ic: InputConnection,
        text: String,
        settings: VoiceToAiSettings,
        modeSource: VoiceAiModeSource,
        caller: VoiceAiCaller,
        scope: CoroutineScope,
        mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
        isEditorCurrent: () -> Boolean = { true },
        showToast: (String) -> Unit = {},
    ): Boolean {
        val source = text.trim()
        if (source.isEmpty()) {
            clearComposing(ic)
            return false
        }

        // 先问「要不要发」，再决定「要不要上屏」——顺序不能反，
        // 否则未进模式时会把原文吞掉。
        val decision = runCatching { decide(source, settings, modeSource) }
            .getOrElse { e ->
                Timber.w(e, "voice ai: decide failed")
                Decision.CommitOnly
            }
        if (decision is Decision.CommitOnly) {
            // 没发 AI：原文照旧上屏（partial 被 final 替换，与以前完全一致）
            commitAndRecord(ic, source)
            return false
        }
        return handleSend(
            ic = ic,
            source = source,
            send = decision as Decision.Send,
            settings = settings,
            caller = caller,
            scope = scope,
            mainDispatcher = mainDispatcher,
            isEditorCurrent = isEditorCurrent,
            showToast = showToast,
        )
    }
}
