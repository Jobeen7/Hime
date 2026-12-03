// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui

import androidx.compose.runtime.Composable
import com.jobeen.hime.ui.screen.ContactsSettingsScreen

/** 联系人联想设置页宿主（C07，与部件反查页同主题口径）。 */
class ContactsSettingsActivity : ImeActivity() {
    override val useEdgeToEdge = false

    @Composable
    override fun Content() {
        ContactsSettingsScreen(onBack = { finish() })
    }
}
