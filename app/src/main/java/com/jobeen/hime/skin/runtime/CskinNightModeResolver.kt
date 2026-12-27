// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration

/**
 * Eliminates dark/light mode flicker caused by stale `configuration.uiMode`
 * callbacks by prioritizing `UiModeManager.nightMode` when following system mode.
 */
object CskinNightModeResolver {

    enum class ModePreference {
        SYSTEM,
        LIGHT,
        DARK,
    }

    fun isDark(
        context: Context,
        preference: ModePreference = ModePreference.SYSTEM,
    ): Boolean {
        val uiManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val managerMode = uiManager?.nightMode ?: UiModeManager.MODE_NIGHT_AUTO
        val configMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return resolve(preference, managerMode, configMask)
    }

    /** Pure JVM-testable resolution rule. */
    fun resolve(
        preference: ModePreference,
        uiManagerNightMode: Int,
        configNightMask: Int,
    ): Boolean = when (preference) {
        ModePreference.DARK -> true
        ModePreference.LIGHT -> false
        ModePreference.SYSTEM -> when (uiManagerNightMode) {
            UiModeManager.MODE_NIGHT_YES -> true
            UiModeManager.MODE_NIGHT_NO -> false
            else -> configNightMask == Configuration.UI_MODE_NIGHT_YES
        }
    }
}
