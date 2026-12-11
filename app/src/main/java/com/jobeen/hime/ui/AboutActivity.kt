package com.jobeen.hime.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.AboutScreen

class AboutActivity : ImeActivity() {
    companion object {
        /** 关于页直达分段（theme/diag_export/reset/licenses）。 */
        const val EXTRA_SECTION = "about_section"
    }

    @Composable
    override fun Content() {
        AboutScreen(
            onBack = { finish() },
            onOpenLogs = {
                startActivity(Intent(this@AboutActivity, LogActivity::class.java))
            },
        )
    }
}
