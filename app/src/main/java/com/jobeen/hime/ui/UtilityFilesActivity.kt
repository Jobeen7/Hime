// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.FileCleanupScreen
import com.jobeen.hime.ui.screen.LevelDbScreen
import com.jobeen.hime.ui.screen.NetStorageScreen

/** 文件页的外部皮肤对齐页面宿主：网络存储 / 数据库 / 文件清理。 */
class UtilityFilesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        when (intent.getStringExtra(EXTRA_SECTION)) {
            "net_storage" -> NetStorageScreen(onBack = { finish() })
            "leveldb" -> LevelDbScreen(onBack = { finish() })
            "file_cleanup" -> FileCleanupScreen(onBack = { finish() })
            else -> finish()
        }
    }

    companion object {
        const val EXTRA_SECTION = "section"
    }
}
