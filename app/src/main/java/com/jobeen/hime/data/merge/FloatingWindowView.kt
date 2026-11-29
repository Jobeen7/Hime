// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge
/** 悬浮窗口视图层（纯函数描述）：状态、拖动、输入透传与锁定。 */
object FloatingWindowView {
    data class WindowState(val x: Int = 0, val y: Int = 0, val w: Int = 320, val h: Int = 220, val alpha: Float = 1f, val locked: Boolean = false, val passthrough: Boolean = false)
    /** 诚实标注：本模块仅几何计算，未接真实 View；屏幕尺寸须由调用方传入，不得硬编码。 */
    fun move(s: WindowState, dx: Int, dy: Int, screenW: Int, screenH: Int): WindowState = if (s.locked) s else { val f = FloatingKeyboard.clamp(s.x + dx, s.y + dy, s.w, s.h, screenW, screenH); s.copy(x = f.x, y = f.y) }
    fun resize(s: WindowState, scale: Float, screenW: Int, screenH: Int): WindowState { val (w, h) = FloatingKeyboard.sized(scale, screenW, 320); val f = FloatingKeyboard.clamp(s.x, s.y, w, h, screenW, screenH); return s.copy(w = f.width, h = f.height, x = f.x, y = f.y) }
    /** @Deprecated 无屏幕注入的兼容入口；新代码请用带 screenW/screenH 的版本。 */
    fun move(s: WindowState, dx: Int, dy: Int): WindowState = move(s, dx, dy, 1080, 2400)
    /** @Deprecated 无屏幕注入的兼容入口。 */
    fun resize(s: WindowState, scale: Float): WindowState = resize(s, scale, 1080, 2400)
    fun toggleLock(s: WindowState): WindowState = s.copy(locked = !s.locked)
    fun setPassthrough(s: WindowState, on: Boolean): WindowState = s.copy(passthrough = on)
    fun setAlpha(s: WindowState, alpha: Float): WindowState = s.copy(alpha = alpha.coerceIn(0.35f, 1f))
    fun isVisible(s: WindowState): Boolean = s.w > 0 && s.h > 0 && s.alpha > 0f
}
