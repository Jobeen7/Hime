package com.jobeen.hime.input.keyboard.window

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.view.isGone
import com.jobeen.hime.input.keyboard.impl.FrontendInputState
import com.jobeen.hime.input.keyboard.impl.FrontendLayoutKeyboard
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.frontend.FrontendLayoutStore

/**
 * 前端布局宿主：字母/拼音/数字类型挂 JSON 布局键盘覆盖
 * 内置键盘，其余类型（符号/表情/面板等）走内置路径。
 */
class FrontendHostViews(
    private val context: Context,
    private val onAction: (KeyboardAction) -> Unit,
    private val onSwitchType: (String) -> Unit,
) {
    private var keyboardView: FrontendLayoutKeyboard? = null
    private var hiddenView: View? = null
    val isMounted: Boolean get() = keyboardView != null

    fun sync(
        kbHost: FrameLayout,
        currentKeyboard: View?,
        type: String,
        dark: Boolean,
        state: FrontendInputState,
    ): Boolean {
        val layoutForType = when (type) {
            "alphabetic", "pinyin", "pinyin9", "pinyin14" -> "default"
            "numeric", "numberPad" -> "numpad"
            else -> null
        }
        if (layoutForType == null) { unmount(kbHost); return false }
        val doc = FrontendLayoutStore.activeDocument(context) ?: run {
            unmount(kbHost); return false
        }
        val existing = keyboardView
        if (existing == null) {
            val view = FrontendLayoutKeyboard(
                context, doc, FrontendLayoutStore.activePopup(context), dark,
                onAction, onSwitchType,
            )
            view.showLayout(layoutForType)
            view.setState(state)
            kbHost.addView(
                view,
                2.coerceAtMost(kbHost.childCount),
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
            keyboardView = view
        } else {
            if (existing.currentLayoutId() != layoutForType &&
                doc.layouts.containsKey(layoutForType)
            ) existing.showLayout(layoutForType)
            existing.setState(state)
        }
        if (currentKeyboard != null && currentKeyboard !== keyboardView) {
            currentKeyboard.isGone = true
            hiddenView = currentKeyboard
        }
        return true
    }

    fun updateState(state: FrontendInputState) {
        keyboardView?.setState(state)
    }

    fun unmount(kbHost: FrameLayout) {
        keyboardView?.let { kbHost.removeView(it) }
        keyboardView = null
        hiddenView?.isGone = false
        hiddenView = null
    }
}
