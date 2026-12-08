package com.jobeen.hime.input

import android.inputmethodservice.InputMethodService
import android.view.inputmethod.InputConnection
import com.jobeen.hime.R
import com.jobeen.hime.base.speech.VoiceUndoLedger
import com.jobeen.hime.base.util.ToastUtil
import com.jobeen.hime.base.util.appScope
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.skin.diag.DiagLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 候选还原域（核验确认项 2 拆分）：从 [KeyActionHandler] 逐字搬移，
 * 行为一字不改。覆盖上屏回退（E01）、藏 span 下滑撤销、宿主撤销、
 * 直发前同步清组字。纪元门仍由 [KeyActionHandler] 持有，本域不碰。
 */
internal class KeyActionRestore(
    private val service: InputMethodService,
) {

    /**
     * 直发前的同步清组字（I-S5）：组字中时在直发目标连接上先发空
     * 组字串，把编辑器侧组字 span 同步清掉，再直发按键／动作——
     * 与引擎 Reset job 随后做的事相同、幂等。未组字时不碰连接
     * （不干扰语音等其他组字态）。只清 span、不提交组字（绝不
     * 用 finishComposingText）。尽力而为：发送失败时不阻断直发，
     * 引擎异步清组字仍在后面兜底。
     */
    fun clearEditorComposingSpanSync(ic: InputConnection) {
        if (!KeyboardStateManager.isComposingNow) return
        runCatching { ic.setComposingText("", 1) }
    }

    /**
     * 上屏回退（E01）：组字中先同步清掉编辑器侧组字 span（与直发前
     * 的清组字同口径），再让引擎清组字态，删的才是已上屏文字；
     * 随后在主线程协程里删账本栈顶一笔并按实删量扣账。账本空了
     * 且删不动时提示一次。
     */
    fun handleCommitRollback() {
        // 上屏回退总开关（E01，G09）：关时右滑退格不回退、不提示。
        if (!MergeWiring.isCommitRollbackEnabled(service)) return
        val ic = service.currentInputConnection ?: return
        if (KeyboardStateManager.isComposingNow) {
            clearEditorComposingSpanSync(ic)
            EngineFactory.current()?.clear(service)
        }
        appScope.launch {
            handleRollbackOutcome(
                revert = {
                    CommitRollback.revert(ic, MergeWiring.commitRollbackMaxCodePoints(service))
                },
                ledgerSize = { CommitRollbackLedger.size() },
                showEmptyToast = {
                    ToastUtil.showToast(
                        service, service.getString(R.string.commit_rollback_empty),
                    )
                },
            )
        }
    }

    /**
     * 手动退格的回退账本扣账（E01）：非组字退格删已上屏文字时，
     * 按选区长度（有选区）或 1 字（光标前有字）扣账；组字中、
     * 光标前无字、无连接时不扣。只记元数据、不崩溃。
     */
    fun noteManualBackspaceForRollback() {
        if (KeyboardStateManager.isComposingNow) return
        val ic = service.currentInputConnection ?: return
        runCatching {
            val selected = ic.getSelectedText(0)?.toString().orEmpty()
            if (selected.isNotEmpty()) {
                CommitRollbackLedger.consume(selected.codePointCount(0, selected.length))
                return
            }
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            if (before.isNotEmpty()) CommitRollbackLedger.consume(1)
        }
    }

    /**
     * 藏起编辑器侧组字 span（藏 span 解第一步，只被 UndoAction
     * 的 HIDE_SPAN 格调用）：经与内嵌直送同一连接
     * （activeInputConnection，桥接态写虚拟连接）发空组字串，
     * 组字串移出编辑器显示；Rime 组字状态不动，下一次组字更
     * 新重发即恢复。绝不用 finishComposingText（会把组字提
     * 交为正文，与「只藏不录」相反）。
     * 藏没藏住不凭返回值（I-S4）：部分编辑器忽略空组字串、或
     * 当作结束组字，返回值本身不可靠——发完按组字串长度读回
     * 光标前文本复核，组字串仍在才置藏态；读回失败／组字仍在
     * 时不置藏态，本次下滑即 .17 空操作格（不补发引擎撤销——
     * 污染会话内引擎分支同样空操作，可见结果一致），下次下滑
     * 重试藏步，绝不在组字仍在屏上时进账本删已上屏文字。
     * 日志只记成败，不记组字文本。
     */
    fun hideComposingSpan() {
        val ic = (service as? ImeInputMethodService)?.activeInputConnection()
            ?: service.currentInputConnection
        val composing = TypedUndoLedger.composingText()
        val sent = ic != null &&
            runCatching { ic.setComposingText("", 1) }.getOrDefault(false)
        val hidden = sent && runCatching {
            TypedUndoLedger.isComposingSpanGone(
                ic?.getTextBeforeCursor(composing.length, 0),
                composing,
            )
        }.getOrDefault(false)
        if (hidden) {
            TypedUndoLedger.markComposingSpanHidden()
            DiagLog.d("undo", "composing_span_hidden")
        } else {
            DiagLog.w("undo", "composing_span_hide_failed")
        }
    }

    /**
     * 藏态下再下滑（藏 span 解第二步，只被 UndoAction 的
     * UNDO_HIDDEN 格调用）：编辑器里已无组字串，光标前只剩
     * 已上屏文字，按无组字口径走三账本撤销（上滑清字账本原
     * 样写回 → 语音账本直删 → 打字账本直删，顺序与引擎 Undo
     * 分支的无组字链一致）；污染会话三账本都不命中时空操作，
     * 绝不回落 Ctrl+Z（与 decideUndoFallback 同门——Ctrl+Z
     * 会把藏起的组字以已上屏文本复活）。日志只记三账本命中，
     * 不记文本。
     */
    fun undoHiddenComposing() {
        val ic = (service as? ImeInputMethodService)?.activeInputConnection()
            ?: service.currentInputConnection
        val clearedHit = ic != null && ClearedTextLedger.tryRestore(ic)
        val voiceHit = !clearedHit && ic != null && VoiceUndoLedger.tryUndo(ic)
        val poisoned = TypedUndoLedger.isPoisoned()
        val typedHit = !clearedHit && !voiceHit && poisoned &&
            ic != null && TypedUndoLedger.tryUndo(ic)
        when (
            TypedUndoLedger.decideUndoFallback(
                voiceHit = voiceHit,
                typedHit = typedHit,
                clearedHit = clearedHit,
                poisoned = poisoned,
            )
        ) {
            // 污染会话内 SEND_CTRL_Z 不可达（真值表保证）；即使
            // 将来表变，也绝不从本路径把 Ctrl+Z 发进被污染的栈。
            TypedUndoLedger.UndoFallback.DONE,
            TypedUndoLedger.UndoFallback.NOOP,
            TypedUndoLedger.UndoFallback.SEND_CTRL_Z -> Unit
        }
        DiagLog.d(
            "undo", "composing_span_undo_hidden",
            mapOf("cleared" to clearedHit, "voice" to voiceHit, "typed" to typedHit),
        )
    }

    /**
     * 组字中下滑藏 span（2026-11-05 藏 span 解）：组字中＋
     * 内嵌开那一格 .17 是空操作——先藏起编辑器侧组字
     * span（组字串移出编辑器显示，Rime 组字状态不动，
     * 不提交），再下滑走账本撤销已上屏文字；其余一律
     * 原样移交引擎 Undo 分支。RimeEngine Undo 分支不动。
     * （原 onKeyAction 的 UndoAction 分支，逐字搬移。）
     */
    fun handleUndoAction() {
        when (
            TypedUndoLedger.decideComposingSwipeDown(
                composing = KeyboardStateManager.isComposingNow,
                poisoned = TypedUndoLedger.isPoisoned(),
                spanHidden = TypedUndoLedger.isComposingSpanHidden(),
            )
        ) {
            TypedUndoLedger.ComposingSwipeDown.HIDE_SPAN -> hideComposingSpan()
            TypedUndoLedger.ComposingSwipeDown.UNDO_HIDDEN -> undoHiddenComposing()
            TypedUndoLedger.ComposingSwipeDown.DELEGATE ->
                EngineFactory.current()?.undo(service)
        }
    }

    /**
     * 宿主文本撤销（#undo）：改道为与下滑 UndoAction 同一
     * 账本路径——先查上滑清字账本（原样写回），再查语音
     * 账本、打字账本（污染会话内才查打字账本，与下滑
     * 一致）；三账本都不命中且会话被污染时空操作，绝不
     * 回退宿主撤销（宿主撤销栈同样可能把清掉的组字复活）；
     * 未污染且三账本都不命中时保持原有行为：经当前输入
     * 连接的上下文菜单动作，尽力而为（返回值不作成功判
     * 定）；宿主不支持时无效果，不回退删字；连接为空不崩溃。
     * 组字中三账本一律不查（与下滑 .17 门一致），污染门
     * 仍按 decideHostUndoFallback 执行。
     * 生产方核查：HostUndoAction 的唯一生产方是皮肤
     * #undo 映射（KeyOverrideApplier.HASH_UNDO），无非皮肤
     * 调用方（工具栏仅作 #undo 文案映射，KeyPreset 下滑用
     * 的是 UndoAction），故改本分支即只改皮肤 #undo 路径，
     * 不存在需要保留的另一条非皮肤宿主撤销路径。
     * （原 onKeyAction 的 HostUndoAction 分支，逐字搬移。）
     */
    fun handleHostUndo() {
        try {
            val ic = service.currentInputConnection
            val composing = KeyboardStateManager.isComposingNow
            val clearedHit = !composing && ic != null &&
                ClearedTextLedger.tryRestore(ic)
            val voiceHit = !composing && !clearedHit && ic != null &&
                VoiceUndoLedger.tryUndo(ic)
            val poisoned = TypedUndoLedger.isPoisoned()
            val typedHit = !composing && !clearedHit && !voiceHit &&
                poisoned && ic != null && TypedUndoLedger.tryUndo(ic)
            when (
                TypedUndoLedger.decideHostUndoFallback(
                    clearedHit = clearedHit,
                    voiceHit = voiceHit,
                    typedHit = typedHit,
                    poisoned = poisoned,
                    composing = composing,
                )
            ) {
                TypedUndoLedger.HostUndoFallback.DONE,
                TypedUndoLedger.HostUndoFallback.NOOP -> Unit
                TypedUndoLedger.HostUndoFallback.HOST_UNDO -> {
                    ic?.performContextMenuAction(android.R.id.undo)
                }
            }
        } catch (ex: Exception) {
            DiagLog.w(
                "keymap", "host_undo_failed",
                mapOf("error" to ex.javaClass.simpleName),
            )
        }
    }
}

/**
 * 上屏回退的删除＋空提示判定（G4-P3-4 接缝）：revert 是 suspend，
 * 旧写法 runCatching 会吞掉 CancellationException——取消判 0 字、
 * 账本空即误弹空回退提示。取消显式重抛；仅非取消异常才按 0 字计、
 * 再按账本判空提示。
 */
internal suspend fun handleRollbackOutcome(
    revert: suspend () -> Int,
    ledgerSize: () -> Int,
    showEmptyToast: () -> Unit,
) {
    val deleted = try {
        revert()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        0
    }
    if (deleted <= 0 && ledgerSize() == 0) showEmptyToast()
}

/**
 * 清组字 span 的连接选择（I-L4 纯函数）：桥接激活时组字 span 在
 * 虚拟连接上（active），否则在真实连接上（current）。active 为空
 * 即非桥接态，退回 current；两者皆空返回 null（调用方不清 span、
 * 按键照发）。键直发目标不在此函数内——它恒走真实连接（见
 * InputConnectionUtil.sendCombinationKeyEvent），有意与清 span
 * 的连接分开。
 */
internal fun resolveSpanClearConnection(
    active: InputConnection?,
    current: InputConnection?,
): InputConnection? = active ?: current
