// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.screen.AppearanceScreen
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.ImeTheme

/** 键盘字体页 Activity（应用外观／外观编辑已删，见外观与主题页）。 */
class AppearanceActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mode = AppAppearance.getMode(this)
            val systemDark = isSystemInDarkTheme()
            ImeTheme(
                themeMode = AppAppearance.themeModeFor(mode, systemDark),
                dynamicColor = AppAppearance.useDynamicColorFor(
                    mode,
                    android.os.Build.VERSION.SDK_INT,
                ),
            ) {
                AppearanceScreen(onBack = { finish() })
            }
        }
    }
}
