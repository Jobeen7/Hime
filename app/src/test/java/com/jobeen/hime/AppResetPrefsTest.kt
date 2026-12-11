// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime

import com.jobeen.hime.data.manager.AppReset
import org.junit.Assert.assertTrue
import org.junit.Test

/** 重置白名单完整性：同步配置与提取规则随重置回默认，不残留。 */
class AppResetPrefsTest {

    @Test
    fun resetPrefs_includesClipboardSyncAndExtract() {
        assertTrue("clipboard_sync" in AppReset.RESET_PREFS_NAMES)
        assertTrue("clipboard_extract" in AppReset.RESET_PREFS_NAMES)
    }
}
