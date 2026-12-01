// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.jobeen.hime.ui.screen.MainScreen
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.ImeTheme

/**
 * 截图测试专用宿主（仅 androidTest）：直接渲染 MainScreen。
 *
 * 不用 MainActivity——新鲜模拟器上 MainActivity 会在 init 未完成或
 * 输入法未配置时跳转 InitActivity/SetupActivity，首页拍不到；
 * 本宿主只承托 MainScreen（与 ImeActivity 同款 ImeTheme 包裹），
 * 回调全部空操作，只用于渲染出图。
 */
class ScreenshotHostActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ImeTheme(
                themeMode = AppAppearance.themeMode(this),
                dynamicColor = AppAppearance.useDynamicColor(this),
            ) {
                MainScreen(
                    onOpenImeSetup = {},
                    onOpenSchemaSettings = {},
                    onOpenSchemeUpdate = {},
                    onOpenKeyboardSettings = {},
                    onOpenClipboard = {},
                    onOpenModelSettings = {},
                    onOpenVoiceSettings = {},
                    onOpenUserDict = {},
                    onOpenBackup = {},
                    onOpenAbout = {},
                    onDeploy = {},
                    onSync = {},
                    onOpenFiles = {},
                )
            }
        }
    }
}
