package com.jobeen.hime.mieskin.core

import android.content.Context
import android.widget.FrameLayout
import com.jobeen.hime.mieskin.host.SkinHost

/**
 * Host container standing in for the source InputView: the skin
 * keyboard/bar/windows mount inside the Hime keyboard window via
 * SkinHostWiring; this view only carries the candidate action menu
 * entry the transplanted delegates call.
 */
class InputView(context: Context) : FrameLayout(context) {
    var handleMessages: Boolean = true
    val isInputBarHidden: Boolean = false
    fun showCandidateActionMenu(index: Int, text: String = "", anchor: android.view.View? = null, global: Boolean = false) {
        SkinHost.onCandidateIndex?.invoke(index)
    }

    fun performToolbarAction(action: String) = Unit
}
