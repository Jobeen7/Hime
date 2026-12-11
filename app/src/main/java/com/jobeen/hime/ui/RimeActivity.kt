package com.jobeen.hime.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.RimeScreen

/**
 * RIME 页宿主：部署／同步只走主页 FAB，重置只留关于页，本页不设入口。
 */
class RimeActivity : ImeActivity() {

    @Composable
    override fun Content() {
        RimeScreen(
            onBack = { finish() },
            onAssistantClick = {
                startActivity(
                    Intent(this@RimeActivity, SchemaSettingsActivity::class.java)
                        .putExtra(SchemaSettingsActivity.EXTRA_SECTION, "rime_assistant"),
                )
            },
        )
    }
}
