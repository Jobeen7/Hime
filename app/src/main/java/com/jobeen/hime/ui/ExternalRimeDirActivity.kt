package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.ExternalRimeDirScreen

/** 外部目录页宿主（F21）：用户自选外部 Rime 工作目录。 */
class ExternalRimeDirActivity : ImeActivity() {
    @Composable
    override fun Content() {
        ExternalRimeDirScreen(onBack = { finish() })
    }
}
