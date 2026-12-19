// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.FileCleanupScreen
import com.jobeen.hime.ui.screen.LevelDbScreen
import com.jobeen.hime.ui.screen.NetStorageScreen
import com.jobeen.hime.ui.screen.WifiTransferScreen

/** 文件页的外部皮肤对齐页面宿主：Wi-Fi 文件传输 / 网络存储 / 数据库 / 文件清理。 */
class UtilityFilesActivity : ImeActivity() {
    @Composable
    override fun Content() {
        when (intent.getStringExtra(EXTRA_SECTION)) {
            "wifi_transfer" -> WifiTransferScreen(onBack = { finish() })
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
