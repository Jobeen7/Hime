package com.jobeen.hime.mieskin.hostui.settings

import android.content.Context
import android.util.AttributeSet
import androidx.preference.EditTextPreference
import androidx.preference.Preference

/** Host stub preference (settings UI lives in Hime Compose screens). */
class EditTextIntPreference(context: Context, attrs: AttributeSet? = null) :
    EditTextPreference(context, attrs) {
    var min: Int = 0
    var max: Int = 0
    var unit: String = ""

    companion object {
        val SimpleSummaryProvider: SummaryProvider<EditTextIntPreference> =
            SummaryProvider { it.text.orEmpty() }
    }
}
