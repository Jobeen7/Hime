package com.jobeen.hime.mieskin.hostui

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context

/** Host stub: function menu editing lives in Hime settings. */
object FunctionMenuEditor {
    fun build(context: Context, layoutId: String, onDone: () -> Unit): Dialog =
        AlertDialog.Builder(context)
            .setMessage("功能菜单在设置中编辑")
            .setPositiveButton(android.R.string.ok) { _, _ -> onDone() }
            .create()
}
