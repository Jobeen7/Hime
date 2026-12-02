// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import com.jobeen.hime.ui.screen.IconThemeEditorScreen
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.ImeTheme

/** 图标主题编辑页 Activity（C25，B1.6）。 */
class IconThemeActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        // C10：应用语言包裹（本页未走 ImeActivity 基类，单独包）。
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val systemDark = isSystemInDarkTheme()
            ImeTheme(
                themeMode = AppAppearance.themeModeFor(AppAppearance.getMode(this), systemDark),
                dynamicColor = AppAppearance.useDynamicColorFor(
                    AppAppearance.getMode(this),
                    android.os.Build.VERSION.SDK_INT,
                ),
            ) {
                IconThemeEditorScreen(onBack = { finish() })
            }
        }
    }
}
