// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.remember
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.editor.ThemeEditorState
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.ui.screen.ThemeEditorScreen
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.ui.theme.AppAppearance
import com.jobeen.hime.ui.theme.ImeTheme

/**
 * 主题样式编辑页 Activity（与 KeyboardThemeActivity 同构：
 * 只承托页面，不持状态）。编辑对象是当前生效主题的快照
 * （有覆盖层时读覆盖层后的快照，否则读内置主题快照）。
 */
class ThemeEditorActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) {
        // C10：应用语言包裹（本页未走 ImeActivity 基类，单独包）。
        super.attachBaseContext(AppLanguage.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val mode = remember { AppAppearance.getMode(this) }
            val systemDark = isSystemInDarkTheme()
            val themeId = remember {
                KeyboardColors.effectiveBuiltinThemeId(
                    SkinLibraryPrefs.getColorMode(this),
                    KeyboardManager.Keyboard.getThemeId(this),
                    KeyboardManager.Keyboard.getLightThemeId(this),
                    KeyboardManager.Keyboard.getDarkThemeId(this),
                    systemDark,
                )
            }
            val baseScheme = remember { KeyboardColors.resolve(this) }
            val snapshot = remember {
                SkinSnapshotStore.ensureLoaded(this, themeId)
                    ?: SkinSnapshotStore.builtinSnapshot(this, themeId)
            }
            val editorState = remember(snapshot) { ThemeEditorState(snapshot) }
            ImeTheme(
                themeMode = AppAppearance.themeModeFor(mode, systemDark),
                dynamicColor = AppAppearance.useDynamicColorFor(
                    mode,
                    android.os.Build.VERSION.SDK_INT,
                ),
            ) {
                ThemeEditorScreen(
                    state = editorState,
                    baseScheme = baseScheme,
                    onBack = { finish() },
                )
            }
        }
    }
}
