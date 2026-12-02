// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context

/**
 * 键盘内截图（E02）偏好。
 *
 * 开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 *（[MergePrefs.KEY_KB_SCREENSHOT]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.KB_SCREENSHOT]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。
 * 默认关：截屏须用户显式开启并另行开启无障碍服务，两道门都开才可截。
 */
object KbScreenshotPrefs {

    const val DEFAULT_ENABLED = false

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_KB_SCREENSHOT, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.KB_SCREENSHOT, enabled)
    }
}
