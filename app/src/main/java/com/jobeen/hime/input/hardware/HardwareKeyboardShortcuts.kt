// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.hardware

import android.view.KeyEvent

/**
 * 硬件键盘按键判定（C05，纯函数，可 JVM 单测）。
 *
 * 只判定，不执行：调用方（输入法服务 `onKeyDown`）按返回的动作
 * 执行，返回 [HardwareKeyboardAction.NONE] 时原样放行给引擎/应用。
 * 判定只用键码与修饰键位掩码，不调任何 Android 方法——
 * `KeyEvent` 的键码与掩码常量是编译期常量，JVM 单测可直接引用。
 *
 * 口径：
 * - 语言切换（Ctrl + 空格）与候选翻页不受工具快捷键总开关管；
 * - 工具快捷键（Ctrl+. / Ctrl+回车 / Alt+V / Alt+H / SYM）受
 *   [HardwareKeyboardOptions.toolShortcuts] 管，关后交给应用；
 * - 密码框内不触发工具快捷键（剪贴板/语音不碰密码上下文）；
 * - 英文模式下 Ctrl+. 不切换标点（英文模式固定半角）；
 * - 组字中 Ctrl+回车不拦截：回车先由引擎提交候选，未组字时才发送；
 * - 切换类动作只认首次按下（repeatCount == 0），翻页键允许连按。
 */
object HardwareKeyboardShortcuts {

    enum class HardwareKeyboardAction {
        NONE,
        /** Ctrl + 空格：依次切换已启用的语言。 */
        SWITCH_LANGUAGE,
        /** Ctrl + .：切换中英文标点。 */
        TOGGLE_PUNCT,
        /** Ctrl + 回车：发送（按输入框声明的动作）。 */
        SEND,
        /** Alt + V：打开或关闭剪贴板。 */
        OPEN_CLIPBOARD,
        /** Alt + H：开始或停止语音输入。 */
        TOGGLE_VOICE,
        /** SYM 键：打开或关闭符号页。 */
        OPEN_SYMBOLS,
        /** 候选上一页。 */
        PAGE_PREV,
        /** 候选下一页。 */
        PAGE_NEXT,
    }

    private const val CTRL_MASK =
        KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_CTRL_RIGHT_ON
    private const val ALT_MASK =
        KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON or KeyEvent.META_ALT_RIGHT_ON

    fun resolve(
        keyCode: Int,
        metaState: Int,
        action: Int,
        repeatCount: Int,
        options: HardwareKeyboardOptions,
        isComposing: Boolean,
        isAsciiMode: Boolean,
        isPasswordField: Boolean,
    ): HardwareKeyboardAction {
        if (action != KeyEvent.ACTION_DOWN) return HardwareKeyboardAction.NONE
        val ctrl = metaState and CTRL_MASK != 0
        val alt = metaState and ALT_MASK != 0
        val plain = !ctrl && !alt

        // Ctrl + 空格：依次切换已启用的语言（不受工具开关管）。
        if (ctrl && !alt && keyCode == KeyEvent.KEYCODE_SPACE &&
            repeatCount == 0 && options.ctrlSpace
        ) {
            return HardwareKeyboardAction.SWITCH_LANGUAGE
        }

        // 候选翻页：有候选（组字中）时才接管，无修饰键、允许连按。
        if (isComposing && plain) {
            when (keyCode) {
                KeyEvent.KEYCODE_MINUS -> {
                    if (options.pageMinusEquals) return HardwareKeyboardAction.PAGE_PREV
                }
                KeyEvent.KEYCODE_EQUALS -> {
                    if (options.pageMinusEquals) return HardwareKeyboardAction.PAGE_NEXT
                }
                KeyEvent.KEYCODE_LEFT_BRACKET -> {
                    if (options.pageBrackets) return HardwareKeyboardAction.PAGE_PREV
                }
                KeyEvent.KEYCODE_RIGHT_BRACKET -> {
                    if (options.pageBrackets) return HardwareKeyboardAction.PAGE_NEXT
                }
                KeyEvent.KEYCODE_COMMA -> {
                    if (options.pageCommaPeriod) return HardwareKeyboardAction.PAGE_PREV
                }
                KeyEvent.KEYCODE_PERIOD -> {
                    if (options.pageCommaPeriod) return HardwareKeyboardAction.PAGE_NEXT
                }
            }
        }

        // 工具快捷键：总开关关、密码框、重复按下时不触发。
        if (!options.toolShortcuts || isPasswordField || repeatCount != 0) {
            return HardwareKeyboardAction.NONE
        }
        if (ctrl && !alt && keyCode == KeyEvent.KEYCODE_PERIOD && !isAsciiMode) {
            return HardwareKeyboardAction.TOGGLE_PUNCT
        }
        if (ctrl && !alt && keyCode == KeyEvent.KEYCODE_ENTER && !isComposing) {
            return HardwareKeyboardAction.SEND
        }
        if (alt && !ctrl && keyCode == KeyEvent.KEYCODE_V) {
            return HardwareKeyboardAction.OPEN_CLIPBOARD
        }
        if (alt && !ctrl && keyCode == KeyEvent.KEYCODE_H) {
            return HardwareKeyboardAction.TOGGLE_VOICE
        }
        if (plain && keyCode == KeyEvent.KEYCODE_SYM) {
            return HardwareKeyboardAction.OPEN_SYMBOLS
        }
        return HardwareKeyboardAction.NONE
    }

    /**
     * 游戏直通判定：总开关开，且当前应用是游戏或用户单独勾了直通。
     * 应用类别由调用方按系统口径取（`ApplicationInfo.category`），
     * 本函数只做判定，不读包管理器。
     */
    fun shouldPassthrough(
        options: HardwareKeyboardOptions,
        packageName: String?,
        isGameApp: Boolean,
    ): Boolean {
        if (!options.gamePassthrough) return false
        if (packageName != null && packageName in options.passthroughApps) return true
        return isGameApp
    }
}

/**
 * 单独轻按 Shift 跟踪（C05，纯状态机，可 JVM 单测）：
 * Shift 按下后、抬起前没按过其他键，且按住不超过 500ms，
 * 才算一次轻按（在当前语言和英文之间切换）。组合键里的 Shift
 * （如 Ctrl+Shift）按过其他键，不算轻按。
 *
 * 时间由调用方传入（按键事件的 `eventTime`），不用系统时钟，
 * 单测可直接给时间。
 */
class ShiftTapTracker {

    /** 轻按的最长按住时长（毫秒）。 */
    companion object {
        const val MAX_TAP_MS = 500L
    }

    private var shiftDownAtMs: Long? = null
    private var otherKeySinceDown = false

    fun onKeyDown(keyCode: Int, nowMs: Long) {
        if (keyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
            keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT
        ) {
            if (shiftDownAtMs == null) {
                shiftDownAtMs = nowMs
                otherKeySinceDown = false
            }
            return
        }
        if (shiftDownAtMs != null) otherKeySinceDown = true
    }

    /**
     * Shift 抬起时返回是否一次轻按；非 Shift 抬起、没按过 Shift、
     * 按过其他键、按住超时都返回 false。每次抬起后复位。
     */
    fun onKeyUp(keyCode: Int, nowMs: Long): Boolean {
        if (keyCode != KeyEvent.KEYCODE_SHIFT_LEFT &&
            keyCode != KeyEvent.KEYCODE_SHIFT_RIGHT
        ) {
            return false
        }
        val downAt = shiftDownAtMs
        shiftDownAtMs = null
        val tapped = downAt != null && !otherKeySinceDown &&
            nowMs - downAt in 0..MAX_TAP_MS
        otherKeySinceDown = false
        return tapped
    }

    /** 焦点切换/服务重建时复位，不让半截按压跨输入框算轻按。 */
    fun reset() {
        shiftDownAtMs = null
        otherKeySinceDown = false
    }
}
