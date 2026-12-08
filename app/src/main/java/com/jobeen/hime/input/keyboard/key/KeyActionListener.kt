package com.jobeen.hime.input.keyboard.key

fun interface KeyActionListener {
    fun onKeyAction(action: KeyboardAction)

    /**
     * §3.1-12 按键推测：按键按下（ACTION_DOWN）时先算，只排队、不算。
     * 缺省空实现：只关心抬手动作的监听方不用改；按下无独立语义的键盘
     * （表情/符号等）不覆写即不先算。
     */
    fun onKeyDown(action: KeyboardAction) {}

    companion object {
        val Empty = KeyActionListener {}
    }
}
