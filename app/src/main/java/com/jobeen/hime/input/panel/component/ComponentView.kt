package com.jobeen.hime.input.panel.component

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.jobeen.hime.base.util.slideDownExpand
import com.jobeen.hime.data.keyboard.theme.KeyboardColors

@SuppressLint("ViewConstructor")
open class ComponentView(
    context: Context,
    protected var colors: KeyboardColors.ColorScheme,
) : FrameLayout(context) {

    init {
        visibility = View.GONE
        setBackgroundColor(panelBackgroundColor(colors, colors.panel.background))
    }

    open fun refreshTheme(newColors: KeyboardColors.ColorScheme) {
        colors = newColors
        setBackgroundColor(panelBackgroundColor(newColors, newColors.panel.background))
    }

    /**
     * 面板底色决议（v0.0.1.32 真机：工具面板浅蓝实色整块盖住
     * 风景底图）：生效主题有背景图时面板透底，底图/液态玻璃
     * 直接透出，卡片仍走键面色；无背景图时用主题实色底。
     */
    protected fun panelBackgroundColor(
        scheme: KeyboardColors.ColorScheme,
        solid: Int,
    ): Int = if (scheme.backgroundImageAsset != null) {
        android.graphics.Color.TRANSPARENT
    } else {
        solid
    }

    open fun show() {
        if (visibility != View.VISIBLE) {
            bringToFront()
            slideDownExpand()
        }
    }

    open fun hide() {
        animate().cancel()
        visibility = View.GONE
    }
}
