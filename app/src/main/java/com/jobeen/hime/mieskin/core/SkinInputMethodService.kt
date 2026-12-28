package com.jobeen.hime.mieskin.core

import android.app.Dialog
import android.content.ContextWrapper
import android.content.Intent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.Toast
import com.jobeen.hime.input.ImeInputMethodService
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.mieskin.host.RimeDaemon
import com.jobeen.hime.mieskin.host.SkinHost
import com.jobeen.hime.mieskin.hostcore.RimeApi
import com.jobeen.hime.mieskin.keyboard.Key
import com.jobeen.hime.mieskin.keyboard.Keyboard
import com.jobeen.hime.mieskin.voice.VoiceRecordingState
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Host wrapper: transplanted code expects the source IME service;
 * Hime's service is ImeInputMethodService. This wrapper delegates
 * context/input-connection to it and routes feature calls through
 * SkinHost. Interface adaptation only.
 */
class SkinInputMethodService(
    val delegate: ImeInputMethodService,
) : ContextWrapper(delegate) {

    private val lifecycleOwner = object : androidx.lifecycle.LifecycleOwner {
        override val lifecycle: androidx.lifecycle.Lifecycle =
            androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply {
                currentState = androidx.lifecycle.Lifecycle.State.RESUMED
            }
    }
    val lifecycleScope: androidx.lifecycle.LifecycleCoroutineScope =
        lifecycleOwner.lifecycleScope

    val currentInputConnection: InputConnection?
        get() = delegate.currentInputConnection
    val currentInputEditorInfo: EditorInfo
        get() = delegate.currentInputEditorInfo ?: EditorInfo()
    val window get() = delegate.window

    var isRestartingInputView: Boolean = false

    val voiceRecordingState: StateFlow<VoiceRecordingState> =
        MutableStateFlow(VoiceRecordingState())
    val voiceInput: com.jobeen.hime.mieskin.voice.VoiceInput =
        com.jobeen.hime.mieskin.voice.HostVoiceInput()

    fun postRimeJob(block: suspend RimeApi.() -> Unit): kotlinx.coroutines.Job =
        lifecycleScope.launch { RimeDaemon.api.block() }

    fun commitText(text: String, fromEngine: Boolean = false) {
        SkinHost.onCommitText?.invoke(text)
            ?: currentInputConnection?.commitText(text, 1)
    }

    fun updateComposingText(text: String) {
        currentInputConnection?.setComposingText(text, 1)
    }

    fun getActiveText(type: Int): String {
        val ic = currentInputConnection ?: return ""
        return when (type) {
            1 -> ic.getSelectedText(0)?.toString().orEmpty()
            2 -> ic.getTextBeforeCursor(100, 0)?.toString().orEmpty()
            3 -> ic.getTextAfterCursor(100, 0)?.toString().orEmpty()
            else -> (ic.getTextBeforeCursor(100, 0)?.toString().orEmpty() +
                ic.getTextAfterCursor(100, 0)?.toString().orEmpty())
        }
    }

    fun showDialog(dialog: Dialog, onDismiss: (() -> Unit)? = null) {
        runCatching {
            dialog.window?.setType(
                android.view.WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG,
            )
            dialog.setOnDismissListener { onDismiss?.invoke() }
            dialog.show()
        }
    }

    fun toast(text: String) {
        Toast.makeText(delegate, text, Toast.LENGTH_SHORT).show()
    }

    fun toast(resId: Int) {
        Toast.makeText(delegate, resId, Toast.LENGTH_SHORT).show()
    }

    fun requestHideSelf(flags: Int) = delegate.requestHideSelf(flags)

    fun superEvaluateInputViewShown(): Boolean = true
    fun isLandscapeMode(): Boolean =
        resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
    fun inputBarHiddenForDisplay(): Boolean = false

    fun cancelVoiceIfActive() {
        SkinHost.dispatch(KeyboardAction.StopVoiceInputAction)
    }

    fun showAiText(translate: Boolean) {
        SkinHost.onOpenSettings?.invoke("ai")
    }

    fun toggleCandidatesWindow() = Unit
    fun toggleInputBar() = Unit
    fun toggleFloatingBall(): Boolean = false
    fun toggleFloatingKeyboard() = Unit
    fun toggleOneHandMode() = Unit
    fun openKeyboardMenu() { SkinHost.onShowMenu?.invoke() }
    fun performFloatingToolbarAction(action: String) = Unit
    fun refreshFloatingToolbar(runtimeId: String) = Unit
    fun refreshCandidatesGeometry() = Unit
    fun dragKeyboardFromToolbar(event: MotionEvent): Boolean = false
    fun showBottomOverlay(view: View, heightPx: Int) = Unit
    fun hideBottomOverlay() = Unit
    fun notifyPetKey(keyboard: Keyboard, key: Key, down: Boolean, cancel: Boolean = false) = Unit
    fun notifyPetKeyboard(keyboard: Keyboard) = Unit

    fun switchToPrevIme() {
        if (android.os.Build.VERSION.SDK_INT >= 28) runCatching { delegate.switchToPreviousInputMethod() }
    }

    fun switchToNextIme() {
        if (android.os.Build.VERSION.SDK_INT >= 28) runCatching { delegate.switchToNextInputMethod(false) }
    }

    fun switchInputMethod(id: String, subtype: android.view.inputmethod.InputMethodSubtype?) {
        if (android.os.Build.VERSION.SDK_INT >= 28) runCatching { delegate.switchInputMethod(id, subtype) }
    }

    fun shareText(): Boolean = false

    fun hookKeyboard(keyCode: Int, modifiers: Int): Boolean = false

    override fun startActivity(intent: Intent?) {
        if (intent == null) return
        runCatching {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            delegate.startActivity(intent)
        }
    }
}
