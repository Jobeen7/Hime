package com.jobeen.hime.mieskin.hostui.settings

import android.content.Context
import android.util.AttributeSet
import androidx.preference.Preference
import androidx.preference.SeekBarPreference

/** Host stub preference (settings UI lives in Hime Compose screens). */
class DialogSeekBarPreference(context: Context, attrs: AttributeSet? = null) :
    SeekBarPreference(context, attrs) {
    var unit: String = ""
    var step: Int = 1
    var useMinAsDefault: Boolean = false
    var systemDefaultText: String = ""

    companion object {
        val SimpleSummaryProvider: SummaryProvider<DialogSeekBarPreference> =
            SummaryProvider { it.value.toString() }
    }
}
