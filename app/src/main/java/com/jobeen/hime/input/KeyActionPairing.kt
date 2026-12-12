package com.jobeen.hime.input

import android.inputmethodservice.InputMethodService
import android.text.InputType
import com.jobeen.hime.engine.EngineFactory
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.skin.diag.DiagLog

/**
 * 符号成对域（核验确认项 2 拆分）：从 [KeyActionHandler] 逐字搬移，
 * 行为一字不改。覆盖符号成对提交（E09）与密码框判定。
 */
internal class KeyActionPairing(
    private val service: InputMethodService,
) {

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
