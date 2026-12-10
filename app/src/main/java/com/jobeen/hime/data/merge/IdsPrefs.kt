// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context

/**
 * 部件反查 IDS 偏好。
 *
 * 开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 *（[MergePrefs.KEY_IDS_LOOKUP]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.IDS_LOOKUP]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。
 * 默认关（与源实现一致：`enabled` 缺省 false；无数据时反查自然无结果）。
 *
 * 数据地址 / SHA-256 仍存在本文件（`ids_lookup_settings`），
 * 不与门控混在一起。地址留空 = 未配置（见 [IdsSync.DEFAULT_IDS_URL]）。
 */
object IdsPrefs {

    const val PREFS_NAME = "ids_lookup_settings"

    const val KEY_DATA_URL = "ids_data_url"
    const val KEY_DATA_SHA256 = "ids_data_sha256"

    const val DEFAULT_ENABLED = false

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_IDS_LOOKUP, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.IDS_LOOKUP, enabled)
    }

    /** 数据地址为内置默认地址，不可改。 */
    fun getDataUrl(context: Context): String =
        prefs(context).getString(KEY_DATA_URL, IdsSync.DEFAULT_IDS_URL)
            ?: IdsSync.DEFAULT_IDS_URL

    /** 期望 SHA-256（小写 hex）：空 = 不验哈希（只验 IDS 解析）。 */
    fun getDataSha256(context: Context): String =
        prefs(context).getString(KEY_DATA_SHA256, "") ?: ""
}
