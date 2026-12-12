package com.jobeen.hime.input

import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.text.InputType
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.manager.CandidateManager
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.input.t9.T9PunctuationCycle
import com.jobeen.hime.input.t9.T9QuickSymbolPrefs
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.input.keyboard.impl.SidePanelSymbols

/**
 * 符号成对域（核验确认项 2 拆分）：从 [KeyActionHandler] 逐字搬移，
 * 行为一字不改。覆盖符号成对提交（E09）、九宫格快捷符号循环（C18）
 * 与密码框判定。九宫格循环态（t9PunctuationCycle／t9CycleRevision）
 * 随本域走——唯一外部触点是分发前序的失效通知 [noteNonDotKey]，
 * 与原内联写法（纪元推进＋忘掉布防态）逐字等效。
 */
internal class KeyActionPairing(
    private val service: InputMethodService,
) {

    // 九宫格快捷符号循环（C18）：句号键空闲点按的轮换态。纪元只在
    // 非句号键分发时推进——任何别的按键都让已布防的轮换失效。
    private val t9PunctuationCycle = T9PunctuationCycle()
    private var t9CycleRevision = 0

    /**
     * 非句号键的任何按键都让快捷符号循环失效：纪元推进＋忘掉
     * 布防态。句号键本身由 KeySequenceAction 分支内的循环接管。
     * （原 onKeyAction 分发前序，逐字等效。）
     */
    fun noteNonDotKey() {
        t9CycleRevision++
        t9PunctuationCycle.reset()
    }

    /**
     * 九宫格快捷符号（C18）：九宫格句号键空闲点按。
     *
     * 接管条件（缺一即返回 false，调用方走原键序，不抢句号键）：
     * 当前键盘是九宫格、未组字、非密码框、中文态（偏好 true＝中文，
     * 见 asciiModeFromPreference）。符号列取用户存下的列，按当前
     * 标点模式换算全／半角（与左竖栏符号同口径）。
     *
     * 轮换：首按打出列首符号；0.8 秒内再按则替换上一次打出的符号。
     * 替换步经输入连接同步删光标前一符号（显示串长度，半角 "…" 为
     * "..." 三字符），再把新符号投进引擎提交通道——同步删先行、
     * 异步提交后行，顺序不倒挂。引擎退格通道是异步 native 往返，
     * 不能用来做这一步。布防用写出前的上下文（提交是异步作业，
     * 读到的仍是旧上下文时按预测文本布防，见 T9PunctuationCycle）。
     * 任何一步失败都只记异常类名，不记提交文本。
     */
    fun handleT9QuickSymbolTap(): Boolean {
        fun decline(): Boolean {
            t9PunctuationCycle.reset()
            return false
        }
        val engine = EngineFactory.current() ?: return decline()
        if (KeyboardStateManager.currentKeyboard != T9Keyboard.NAME) return decline()
        // 组字中、密码框、英文直输态一律原样进引擎。
        // 偏好 true＝中文（asciiModeFromPreference 极性）。
        if (KeyboardStateManager.isComposingNow || isPasswordField() ||
            !CandidateManager.isAsciiModeEnabled(service)
        ) {
            return decline()
        }
        val ic = service.currentInputConnection ?: return decline()
        // 有选区时不轮换：删周围文本会误伤选区。
        val hasSelection = runCatching { !ic.getSelectedText(0).isNullOrEmpty() }
            .getOrDefault(false)
        if (hasSelection) return decline()
        val mode = PunctuationMode.from(
            KeyboardStateManager.getCurrentSchema()?.punctuation.orEmpty(),
        )
        val symbols = T9QuickSymbolPrefs.load(service).symbols.map { ch ->
            SidePanelSymbols.displaySymbol(ch.toString(), mode)
        }.filter { it.isNotEmpty() }.distinct()
        if (symbols.isEmpty()) return decline()
        val now = SystemClock.uptimeMillis() / 1000.0
        val context = runCatching {
            ic.getTextBeforeCursor(T9PunctuationCycle.CONTEXT_LIMIT, 0)?.toString()
        }.getOrNull()
        val edit = t9PunctuationCycle.next(symbols, context, now, t9CycleRevision)
            ?: return decline()
        val replacing = edit.replacing
        if (replacing != null) {
            runCatching { ic.deleteSurroundingText(replacing.length, 0) }
        }
        engine.commit(edit.text)
        t9PunctuationCycle.record(edit, symbols, context, now, t9CycleRevision)
        return true
    }

    /**
     * 符号成对提交（E09）：三开关（总／半角／全角）+ 右半边跳过。
     * 决策是纯函数（PairingPolicy.decide），本函数只负责读光标
     * 上下文与执行动作。密码框（含数字密码）一律原样提交。光标
     * 上下文只在成对可能生效时才读（密码框内不读光标前文本）。
     * 门：开关开 + 非组字 + 非密码框 + 单开符号 + 引号前文守卫。
     * 前文只在引号类且前门全过时读一次（跨进程 Binder 调用，括号
     * 类不读）。成对路径抛错时回退普通提交，永不丢字；异常只记
     * 元数据（操作 + 阶段 + 异常类名），不记提交文本。
     * LiteralCommitAction（皮肤字面提交）不受影响、保持字面精确。
     */
    fun commitOrPair(text: String) {
        val e = EngineFactory.current() ?: return
        val settings = SymbolPairingPrefs.load(service)
        val composing = KeyboardStateManager.isComposingNow
        val password = isPasswordField() || isNumberPasswordField()
        val active = settings.enabled && !composing && !password
        val beforeCursor: String? =
            if (active && text.length == 1 && PairingPolicy.isQuote(text[0])) {
                try {
                    service.currentInputConnection?.getTextBeforeCursor(1, 0)?.toString()
                } catch (ex: Exception) {
                    null
                }
            } else {
                null
            }
        val afterCursor: String? =
            if (active && text.length == 1 && PairingPolicy.isRightHalf(text[0])) {
                try {
                    service.currentInputConnection?.getTextAfterCursor(1, 0)?.toString()
                } catch (ex: Exception) {
                    null
                }
            } else {
                null
            }
        when (val action = PairingPolicy.decide(text, settings, composing, password, beforeCursor, afterCursor)) {
            PairingPolicy.Action.Pass -> e.commit(text)
            PairingPolicy.Action.SkipRight -> skipCursorRight()
            is PairingPolicy.Action.Insert -> {
                try {
                    e.commitPair(action.text, text)
                } catch (ex: Exception) {
                    DiagLog.e(
                        "SkinDiag", "pair_commit_failed",
                        mapOf("stage" to "commit_pair", "error" to ex.javaClass.simpleName),
                        ex,
                    )
                    e.commit(text)
                }
            }
        }
    }

    /** 右半边跳过：不提交，只把光标右移一格（与 RimeEngine.moveCursor 同口径）。 */
    fun skipCursorRight() {
        val ic = service.currentInputConnection ?: return
        runCatching {
            ic.finishComposingText()
            ic.sendKeyEvent(
                android.view.KeyEvent(
                    android.view.KeyEvent.ACTION_DOWN,
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                ),
            )
            ic.sendKeyEvent(
                android.view.KeyEvent(
                    android.view.KeyEvent.ACTION_UP,
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                ),
            )
        }
    }

    /** 数字密码框判定（TYPE_NUMBER_VARIATION_PASSWORD 亦为密码框）。 */
    fun isNumberPasswordField(): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return inputClass == InputType.TYPE_CLASS_NUMBER &&
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
    }

    /** 密码框判定（与 KeyboardStateManager.startInput 同口径）：文本类 + 三种密码 variation。 */
    fun isPasswordField(): Boolean {
        val info = service.currentInputEditorInfo ?: return false
        val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return inputClass == InputType.TYPE_CLASS_TEXT &&
            (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
    }
}
