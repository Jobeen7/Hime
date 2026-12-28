/* SPDX-License-Identifier: GPL-3.0-or-later */
package com.jobeen.hime.mieskin.bar

import com.jobeen.hime.mieskin.prefs.AppPrefs
import com.jobeen.hime.mieskin.candidates.popup.PopupCandidatesMode

/** Toolbar hiding is independent of candidate mode; floating keyboards keep it. */
object InputBarVisibility {
    fun candidatesFloating(): Boolean =
        AppPrefs.defaultInstance().candidates.mode.getValue() != PopupCandidatesMode.DISABLED

    fun hidden(preferHidden: Boolean, floatingKeyboard: Boolean =
        com.jobeen.hime.mieskin.keyboard.KeyboardPrefs.run { com.jobeen.hime.mieskin.util.appContext.isFloatingEffective() }) =
        preferHidden && !floatingKeyboard
}
