package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.VoiceAiSettingsScreen

class VoiceAiSettingsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        VoiceAiSettingsScreen(
            onBack = { finish() },
        )
    }
}
