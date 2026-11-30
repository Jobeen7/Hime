package com.jobeen.hime.input.keyboard.impl

import android.view.inputmethod.EditorInfo
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.input.keyboard.window.IManagedView

interface IKeyboard : IManagedView {
    var keyActionListener: KeyActionListener?
    fun name(): String
    fun updateSpaceKeyText(text: String)
    /**
     * G1 动态文字运行时跟随：以最新候选首项/组字串刷新动态键主显文本；
     * 无值时各键回落静态文本（键盘层据副本来源与静态回退刷新）。
     */
    fun updateDynamicTexts(values: Map<String, String>)
    fun updatePunctuationMode(mode: PunctuationMode)
    /**
     * 双拼提示（C19）：按提示表刷新本键盘全部字母键的副标；空表 =
     * 不画提示，各键回到自身副标。默认空实现（非 BaseKeyboard 的
     * 实现类不受影响）；状态机切方案漏斗里与标点模式同批调用，
     * 同名布局切方案复用实例时亦刷新。
     */
    fun updateShuangpinHints(hints: Map<Char, String>) = Unit
    fun updateEditorInfo(info: EditorInfo, empty: Boolean, isComposing: Boolean)
    fun setRippleEnabled(enabled: Boolean)
}
