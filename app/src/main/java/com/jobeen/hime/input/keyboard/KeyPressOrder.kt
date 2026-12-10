package com.jobeen.hime.input.keyboard

/**
 * §3.1-12 多指 hold 追踪（对标来源 KeyPressOrder.idle）。
 *
 * 语义：记当前有几根手指按在键上。按下（BaseKeyboard 的 Press 分支
 * onTouchDownListener）调 [pressDown]，抬手（同键的 onTouchUpListener
 * 链尾）调 [release]。先算准入只看“本指按下前是否空闲”——第二根手指
 * 按下时不先算，省一次白算；正确性不依赖它（take/settle 仍兜底）。
 *
 * 线程：pressDown/release 只在主线程调用（触摸回调均在主线程）；
 * [idle]/[heldCount] 用 @Volatile 读，跨线程可见。
 *
 * 漏计数：ACTION_CANCEL 不走 onTouchUpListener（见 CustomGestureView），
 * 取消的按下由 BaseKeyboard 的 Cancel 手势 handler 释放一次
 * （见 createKeyView 的 keyPressCancelReleaseHandler 注册）；
 * [reset] 在 onFinishInputView（输入结束、手指必已离开）复位兜底。
 * release 永不低于 0，即使某路漏释放也只会让先算少跑，
 * 不影响正确性；探针 M1（命中率掉到 0）与“not-idle 拒绝”可从外部诊断。
 */
object KeyPressOrder {

    @Volatile
    private var held = 0

    /** 当前按着的手指数。 */
    val heldCount: Int get() = held

    /** 没有手指按着。 */
    val idle: Boolean get() = held == 0

    /**
     * 一根手指按下：计数 +1，返回按下前是否空闲（无别指按着）。
     * 调用方把返回值原样传给 KeyActionListener.onKeyDown 的 boardIdle。
     */
    fun pressDown(): Boolean {
        val wasIdle = held == 0
        held++
        return wasIdle
    }

    /** 一根手指抬手：计数 -1，永不低于 0（防重复释放）。 */
    fun release() {
        if (held > 0) held--
    }

    /** 会话结束复位（onFinishInputView）；测试也用它清状态。 */
    fun reset() {
        held = 0
    }
}
