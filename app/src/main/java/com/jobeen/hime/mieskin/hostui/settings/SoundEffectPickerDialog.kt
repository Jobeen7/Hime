package com.jobeen.hime.mieskin.hostui.settings

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import com.jobeen.hime.mieskin.host.SkinHost
import kotlinx.coroutines.CoroutineScope

/** Host stub: picker lives in Hime skin settings page. */
object SoundEffectPickerDialog {
    fun build(scope: CoroutineScope, context: Context, onDone: suspend () -> Unit = {}): Dialog =
        AlertDialog.Builder(context)
            .setMessage("在键盘皮肤设置中选择")
            .setPositiveButton(android.R.string.ok) { _, _ ->
                SkinHost.onOpenSettings?.invoke("skin")
            }
            .create()

    fun build(context: Context): Dialog =
        AlertDialog.Builder(context)
            .setMessage("在键盘皮肤设置中选择")
            .setPositiveButton(android.R.string.ok) { _, _ ->
                SkinHost.onOpenSettings?.invoke("skin")
            }
            .create()
}
