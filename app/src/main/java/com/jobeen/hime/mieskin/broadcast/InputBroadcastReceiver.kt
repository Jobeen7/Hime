/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.jobeen.hime.mieskin.broadcast

import android.view.inputmethod.EditorInfo
import com.jobeen.hime.mieskin.hostcore.Candidates
import com.jobeen.hime.mieskin.hostcore.CompositionProto
import com.jobeen.hime.mieskin.hostcore.RimeMessage
import com.jobeen.hime.mieskin.hostcore.SchemaItem
import com.jobeen.hime.mieskin.hostcore.StatusProto
import com.jobeen.hime.mieskin.window.BoardWindow

interface InputBroadcastReceiver {
    fun onStartInput(info: EditorInfo) {}

    fun onSelectionUpdate(start: Int, end: Int) {}

    fun onRimeSchemaUpdated(schema: SchemaItem) {}

    fun onRimeOptionUpdated(value: RimeMessage.OptionMessage.Data) {}

    fun onCandidateListUpdate(data: Candidates.Bulk) {}

    fun onCompositionUpdate(data: CompositionProto) {}

    fun onKeyAppearanceUpdate(composing: Boolean, menu: Boolean, paging: Boolean) {}

    fun onInputStatusUpdate(value: StatusProto) {}

    fun onWindowAttached(window: BoardWindow) {}

    fun onWindowDetached(window: BoardWindow) {}

    fun onEnterKeyLabelUpdate(label: String) {}
}
