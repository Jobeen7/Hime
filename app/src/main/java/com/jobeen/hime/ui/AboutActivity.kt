package com.jobeen.hime.ui

import android.content.Intent
import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.AboutScreen

class AboutActivity : ImeActivity() {

    companion object {
        /**
         * 直达子页：`theme`（外观与主题）／`licenses`（第三方组件与许可证）／
         * `diag_export`（导出诊断日志）／`reset`（重置应用设置）。
         * 不带＝关于首页（应用信息＋运行日志＋诊断＋重置＋自检）。
         */
        const val EXTRA_SECTION = "about_section"
    }
    @Composable
    override fun Content() {
        AboutScreen(
            onBack = { finish() },
            onOpenLogs = {
                startActivity(Intent(this@AboutActivity, LogActivity::class.java))
            },
            initialSection = intent?.getStringExtra(EXTRA_SECTION),
        )
    }
}
