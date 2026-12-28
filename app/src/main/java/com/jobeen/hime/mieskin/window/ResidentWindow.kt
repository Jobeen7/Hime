// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

package com.jobeen.hime.mieskin.window

/**
 * An empty interface marks that the instance and view of the window will be kept in the window manager,
 * not removing from the scope. This is useful when we want to initialize a window's view only once, e.g. for the keyboard window.
 * Usually, resident windows should be initialized and added to the inputComponent in [com.jobeen.hime.mieskin.core.InputView].
 *
 */

interface ResidentWindow {
    interface Key

    val key: Key

    fun beforeAttached() {}
}
