// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.screen.AppearanceScreen
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.LauncherIcon
import com.jobeen.hime.ui.theme.ImeTheme

/**
 * 外观页 Activity：主题状态由本页持有（改动即时重组本页；
 * 其它设置页下次创建时读取新值，与现行各页“创建时读一次”一致）。
 */
class AppearanceActivity : ComponentActivity() {
    companion object {
        /**
         * 主页直达的分类："fonts"（键盘字体）／"app"（应用外观）／"editor"（外观编辑）。
         * 不带该 extra＝停在三行分类列表（旧行为）。
         */
        const val EXTRA_CATEGORY = "appearance_category"
    }
    override fun attachBaseContext(base: Context) {
        // C10：应用语言包裹（本页未走 ImeActivity 基类，单独包）。
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var mode by androidx.compose.runtime.remember {
                mutableStateOf(AppAppearance.getMode(this))
            }
            var launcherIcon by androidx.compose.runtime.remember {
                mutableStateOf(LauncherIcon.getSelected(this))
            }
            // C10：应用语言状态由本页持有；切后 33+ 由框架自动重建，
            // 33 以下手动重建（新 locale 在 attachBaseContext 包裹时生效）。
            var language by androidx.compose.runtime.remember {
                mutableStateOf(AppLanguage.selectedTag(this))
            }
            val systemDark = isSystemInDarkTheme()
            ImeTheme(
                themeMode = AppAppearance.themeModeFor(mode, systemDark),
                dynamicColor = AppAppearance.useDynamicColorFor(
                    mode,
                    android.os.Build.VERSION.SDK_INT,
                ),
            ) {
                AppearanceScreen(
                    mode = mode,
                    onModeChange = { newMode ->
                        AppAppearance.setMode(this, newMode)
                        mode = newMode
                    },
                    launcherIcon = launcherIcon,
                    onLauncherIconChange = { slug ->
                        // M-U6：外观页的桌面图标选择是显式选择，获胜——
                        // 后续图标主题应用／清除不再覆写它。
                        LauncherIcon.setSelected(this, slug, explicit = true)
                        launcherIcon = slug
                    },
                    onBack = { finish() },
                    language = language,
                    onLanguageChange = { tag ->
                        if (AppLanguage.select(this, tag)) {
                            language = tag
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                recreate()
                            }
                        }
                    },
                    initialCategoryKey = intent?.getStringExtra(EXTRA_CATEGORY),
                )
            }
        }
    }
}
