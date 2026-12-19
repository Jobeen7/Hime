package com.jobeen.hime.input.keyboard.window

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.engine.KeyLatencyProbe
import com.jobeen.hime.engine.data.EngineMessage
import com.jobeen.hime.engine.data.PairCommitQueue
import com.jobeen.hime.input.AutoPunct
import com.jobeen.hime.input.ClearedTextLedger
import com.jobeen.hime.input.CommitRollbackLedger
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.input.InputBehaviorPolicy
import com.jobeen.hime.input.InputBehaviorPrefs
import com.jobeen.hime.input.TypedUndoLedger
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.base.log.DiagLog

class MessageHandler(
    private val service: InputMethodService,
) {
    private var window: KeyboardWindow? = null

    fun attach(window: KeyboardWindow) {
        this.window = window
    }

    suspend fun handle(message: EngineMessage) {
        when (message) {
            is EngineMessage.Commit -> {
                // P4 分段探针（提交段）：量 Commit 分支同步处理的耗时；
                // 拦截态早返回不产生样本（拦截的提交本就不走提交处理）。
                val commitStart = com.jobeen.hime.skin.perf.PerfMonitor.stageStart()
                // 成对提交的光标回退量：每次 Commit 处理必出队一次
                // （拦截态同样出队丢弃），正常提交出队得 0、无操作。
                val cursorBack = PairCommitQueue.poll()
                // 剪贴板搜索态：上屏文本改道进搜索查询，不写入目标应用
                if (window?.interceptCommit(message.text) == true) return
                // 性能埋点（2026-10-29 item-1 B）：提交终点，与
                // BaseKeyboard.onAction 的按键起点配对（拦截态不记）。
                com.jobeen.hime.skin.perf.PerfMonitor.noteCommit()
                val ic = (service as ImeInputMethodService).activeInputConnection()
                val password = isPasswordField()
                // 外部皮肤「输入行为」偏好：双击空格输入句号、中文与数字/英文间
                // 补空格。只在开关开启、非密码框时读前一个字符做判定。
                val decision = resolveInputBehavior(ic, message.text, password)
                // 提交落屏回执（I-M5）：commitText 返回值是提交是否
                // 真正落屏的唯一回执——连接已死／只读框时返回 false，
                // 此时记撤销账、作废清字账、记统计都会把一段从未落屏
                // 的文字当成已上屏；只在 committed 时做这三件事。
                // 抛错同样按未提交处理（旧实现无捕获，连接异常会把
                // 整条消息处理打断在半路）。
                val committed = ic != null &&
                    runCatching {
                        if (decision.deletePrevSpace) ic.deleteSurroundingText(1, 0)
                        ic.commitText(decision.text, 1)
                    }.getOrDefault(false)
                val effects = commitEffects(committed, message.text)
                // 输入统计（2026-10-29 item-1 C）：提交次数＋字数
                // （空提交由 noteCommit 内部忽略；拦截态已在上方 return，不记）。
                if (effects.noteStats) {
                    com.jobeen.hime.input.stats.InputStats.noteCommit(message.text)
                }
                // 打字上屏入账（拦截态已在上方 return，不落屏不登记；
                // 空提交由 record 忽略）：下滑撤销在污染会话内凭此
                // 整段直删，不再把命运交给编辑器撤销栈。
                if (effects.recordUndo && !password) TypedUndoLedger.record(message.text)
                // 上屏回退入账（E01）：与打字撤销账本同口径——只记真正
                // 落屏的提交；密码框不记（口令不得进账本）。剪贴板／
                // 常用语／符号等经同一 Commit 通道上屏的文本一并入账，
                // 故剪贴板上屏内容同样可回退。
                if (effects.recordUndo && !password) {
                    CommitRollbackLedger.record(message.text)
                    // 自动标点（E06）：与回退记账同口径——只看真正落屏的
                    // 提交、密码框不进；开关未开／模型未装时内部静默返回，
                    // 不触发下载、不弹提示。
                    if (ic != null) {
                        AutoPunct.onCommitted(service.applicationContext, ic, message.text)
                    }
                }
                // 新文字落屏即作废「上滑清掉的文字」的恢复未来（通用
                // 撤销语义）：清完又打了字，那段就不再是最后一次编辑，
                // 下滑不该再把旧文字插回当前光标处。
                if (effects.invalidateCleared) ClearedTextLedger.invalidate()
                // 外部皮肤「返回主键盘」：非符号键盘（符号板／数字板）上屏配置的
                // 符号后返回主键盘。
                if (committed && !password) maybeReturnToMainKeyboard(message.text)
                // 成对提交的光标回退（I-L5）：按键返回值逐键校验，
                // 编辑器不响应方向键时走 setSelection 兜底（光标须
                // 停在两符号之间）；两路都走不完才记日志，不猜位置。
                if (cursorBack > 0 && committed && ic != null) {
                    val moved = moveCursorBackByKeys(ic, cursorBack)
                    val remaining = cursorBack - moved
                    if (remaining > 0 && !moveCursorBackBySelection(ic, remaining)) {
                        DiagLog.e(
                            "SkinDiag", "pair_cursor_back_failed",
                            mapOf(
                                "cursorBack" to cursorBack.toString(),
                                "moved" to moved.toString(),
                            ),
                        )
                    }
                }
                // 连发 Commit（如连打上屏）不必每条都同步探针：与选区路径
                // 共用 24ms 合并通道，窗口内只探最后一次（探针每次直探，
                // 无帧缓存可命中旧结果，见清点 S14）
                (service as ImeInputMethodService).scheduleNotifyInputChanged()
                com.jobeen.hime.skin.perf.PerfMonitor.noteStage(
                    com.jobeen.hime.skin.perf.PerfMonitor.Event.KEY_COMMIT, commitStart,
                )
            }

            is EngineMessage.Candidates -> {
                // total=-1 表示首屏取满、总数未知（后面还有）；确切总数时
                // 整表按 list.size 与 total 比。追加页把 total 原样交给面板，
                // 由面板按合并后的总条数判定是否到底
                // 追加页同样带版本号（I-S2：引擎侧 revision 取批次号，
                // 与首屏的 requestId 同源）；窗口层凭它丢弃迟到旧页，
                // 不再只传 list/total。
                if (message.append) {
                    window?.appendCandidates(message.list, message.total, message.revision)
                } else {
                    val hasMore = message.total < 0 || message.list.size < message.total
                    // 翻页钮态（WO52 1.1）：模式按开关现算，
                    // 页号／末页由引擎帧携带。
                    val mode = com.jobeen.hime.engine.CandidatePagingPolicy.resolveMode(
                        com.jobeen.hime.data.manager.CandidateManager.isSwipePagingEnabled(service),
                        false,
                    )
                    window?.setCandidates(
                        message.list,
                        hasMore,
                        message.revision,
                        message.highlighted,
                        message.page,
                        message.isLastPage,
                        mode,
                    )
                    // §3.1-12 延迟探针：候选帧已应用到网格（M2 终点），收一次
                    // 样本；窗口未挂接时无网格可言，不收。门控关时 posted()
                    // 即 no-op。追加页（分页续取）不收——M2 只量首屏帧。
                    if (window != null) {
                        KeyLatencyProbe.posted()
                    }
                }
            }

            // EngineMessage.Depoly 不在此处理：部署完成的方案刷新由
            // KeyboardStateManager.handleEngineMessage 单点承担（清点
            // Q9 已合并双通道，避免同一 Finish 两条订阅各刷一遍）

            is EngineMessage.PossibleCandidatePinYin -> {
                window?.onPossibleCandidatePinYin(message.possibleCandidatePinYins)
            }

            is EngineMessage.DynamicPreedit -> {
                window?.updateDynamicPreedit(message.preedits)
            }

            else -> {}
        }
    }

    /**
     * 输入行为偏好落屏前判定（外部皮肤「输入行为」页）：
     * 双击空格句号（全角「。」／ASCII 模式「.」）、中文与数字/英文间补空格。
     * 无开关开启、密码框、文本为空时不读光标上下文，原样提交。
     */
    private fun resolveInputBehavior(
        ic: InputConnection?,
        text: String,
        password: Boolean,
    ): InputBehaviorPolicy.Decision {
        val none = InputBehaviorPolicy.Decision(text, false, false)
        if (ic == null || password || text.isEmpty()) return none
        val doubleSpace = InputBehaviorPrefs.isDoubleSpacePeriodEnabled(service)
        val cjkDigit = InputBehaviorPrefs.isSpaceBetweenCjkDigitEnabled(service)
        val cjkLatin = InputBehaviorPrefs.isSpaceBetweenCjkLatinEnabled(service)
        if (!doubleSpace && !cjkDigit && !cjkLatin) return none
        val first = text.first()
        val relevant = first == ' ' || InputBehaviorPolicy.isBoundaryChar(first)
        if (!relevant) return none
        val before = runCatching { ic.getTextBeforeCursor(1, 0)?.toString() }.getOrNull()
        val periodText = if (CandidateManager.isAsciiModeEnabled(service)) "." else "。"
        return InputBehaviorPolicy.decide(
            text = text,
            beforeCursor = before,
            doubleSpacePeriod = doubleSpace,
            spaceCjkDigit = cjkDigit,
            spaceCjkLatin = cjkLatin,
            periodText = periodText,
        )
    }

    /**
     * 外部皮肤「返回主键盘」：符号板／数字板提交配置的符号后返回主键盘；
     * 主键盘上提交不触发（当前已是主键盘时 returnFromBoardAfterCommit
     * 本就不切类型）。
     */
    private fun maybeReturnToMainKeyboard(text: String) {
        if (!InputBehaviorPrefs.isReturnToMainKeyboardEnabled(service)) return
        if (text !in InputBehaviorPrefs.returnSymbols(service)) return
        val board = KeyboardStateManager.currentKeyboard
        if (board == SymbolKeyboard.NAME || board == NumberKeyboard.NAME) {
            KeyboardStateManager.returnFromBoardAfterCommit()
        }
    }

    /**
     * 密码框判定（E01 记账口径）：文本密码三变体＋数字密码均不记账；
     * 与 KeyActionHandler 的判定同口径，另补数字密码一格。
     */
    private fun isPasswordField(): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return (inputClass == InputType.TYPE_CLASS_TEXT &&
            (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) ||
            (inputClass == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }
}

/** Commit 提交记账决策（纯决策，可单测；I-M5）：只有真正落屏的提交才记数／入账／作废清字账。 */
internal data class CommitEffects(
    val noteStats: Boolean,
    val recordUndo: Boolean,
    val invalidateCleared: Boolean,
)

internal fun commitEffects(committed: Boolean, text: String): CommitEffects =
    CommitEffects(
        noteStats = committed,
        recordUndo = committed,
        invalidateCleared = committed && text.isNotEmpty(),
    )

/**
 * 成对提交的光标回退：按键路径（I-L5）。逐键发 DPAD_LEFT 的 DOWN／UP；
 * DOWN 返回 false（编辑器不响应方向键）即停，不再空发后续按键；
 * DOWN 成功即计一步（方向键位移发生在 DOWN），UP 只求配对、不计成败。
 * 返回实际走完的步数；调用方凭余步走 setSelection 兜底。
 */
internal fun moveCursorBackByKeys(ic: InputConnection, count: Int): Int {
    var moved = 0
    repeat(count) {
        val downOk = runCatching {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        }.getOrDefault(false)
        if (!downOk) return moved
        runCatching {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))
        }
        moved++
    }
    return moved
}

/**
 * 成对提交的光标回退：选区兜底（I-L5）。按键路径走不完时按 live
 * 选区起点直放光标；选区未折叠（提交后应无选区）或读不到选区时
 * 返回 false、调用方只记日志，不猜位置。
 */
internal fun moveCursorBackBySelection(ic: InputConnection, count: Int): Boolean {
    val extracted = runCatching {
        ic.getExtractedText(ExtractedTextRequest(), 0)
    }.getOrNull() ?: return false
    val start = extracted.selectionStart
    val end = extracted.selectionEnd
    if (start < 0 || start != end) return false
    val target = (start - count).coerceAtLeast(0)
    return runCatching { ic.setSelection(target, target) }.getOrDefault(false)
}
