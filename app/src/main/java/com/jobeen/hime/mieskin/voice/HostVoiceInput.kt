package com.jobeen.hime.mieskin.voice

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.mieskin.host.SkinHost
import kotlinx.coroutines.Job

/** Host voice bridge: forwards hold-to-talk to Hime voice actions. */
class HostVoiceInput : VoiceInput {
    override fun enabled(): Boolean = true
    override fun start(mock: Boolean) {
        SkinHost.dispatch(KeyboardAction.VoiceInputAction())
    }
    override fun release() {
        SkinHost.dispatch(KeyboardAction.VoiceDragUp)
    }
    override fun cancel(): Job? {
        SkinHost.dispatch(KeyboardAction.StopVoiceInputAction)
        return null
    }
    override fun dispose() = Unit
}
