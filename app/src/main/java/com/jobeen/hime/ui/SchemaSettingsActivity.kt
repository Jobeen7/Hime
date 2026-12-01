package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.BuildConfig
import com.jobeen.hime.ui.screen.SchemaSettingsScreen

class SchemaSettingsActivity : ImeActivity() {
    @Composable
    override fun Content() {
        SchemaSettingsScreen(
            onBack = { finish() },
            // 截图测试专用（设计图第 4 步 06d）：测试代码把测试 zip
            // 拷到应用缓存目录后经此 extra 传入，屏幕直接走与 SAF
            // 导入共用的 runImport，让真实等待页出现；仅 debug 构建
            // 生效，release 构建忽略（见 SchemaSettingsScreen 内门控）。
            testImportZipPath = if (BuildConfig.DEBUG) {
                intent.getStringExtra(EXTRA_TEST_IMPORT_ZIP)
            } else {
                null
            },
        )
    }

    companion object {
        /** 截图测试专用 extra：测试 zip 在应用缓存目录的绝对路径。 */
        const val EXTRA_TEST_IMPORT_ZIP = "com.jobeen.hime.extra.TEST_IMPORT_ZIP"
    }

}
