// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context
import androidx.core.content.edit

/**
 * 部件反查 IDS 偏好。
 *
 * 开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 *（[MergePrefs.KEY_IDS_LOOKUP]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.IDS_LOOKUP]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。
 * 默认关（与源实现一致：`enabled` 缺省 false；无数据时反查自然无结果）。
 *
 * 数据地址 / SHA-256 / 同步记录仍存在本文件（`ids_lookup_settings`），
 * 不与门控混在一起。地址留空 = 未配置（见 [IdsSync.DEFAULT_IDS_URL]）。
 */
object IdsPrefs {

    const val PREFS_NAME = "ids_lookup_settings"

    const val KEY_DATA_URL = "ids_data_url"
    const val KEY_DATA_SHA256 = "ids_data_sha256"
    const val KEY_LAST_SYNC_MS = "ids_last_sync_ms"
    const val KEY_LAST_RESULT = "ids_last_result"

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

    /** 数据地址：空 = 未配置；用户可在设置页填入白名单内地址。 */
    fun getDataUrl(context: Context): String =
        prefs(context).getString(KEY_DATA_URL, IdsSync.DEFAULT_IDS_URL)
            ?: IdsSync.DEFAULT_IDS_URL

    fun setDataUrl(context: Context, url: String) {
        prefs(context).edit { putString(KEY_DATA_URL, url.trim()) }
    }

    /** 期望 SHA-256（小写 hex）：空 = 不验哈希（只验 IDS 解析）。 */
    fun getDataSha256(context: Context): String =
        prefs(context).getString(KEY_DATA_SHA256, "") ?: ""

    fun setDataSha256(context: Context, sha256: String) {
        prefs(context).edit { putString(KEY_DATA_SHA256, sha256.trim().lowercase()) }
    }

    fun getLastSyncMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SYNC_MS, 0L)

    fun setLastSyncMs(context: Context, ms: Long) {
        prefs(context).edit { putLong(KEY_LAST_SYNC_MS, ms) }
    }

    /** 最近一次同步结果原因码（`ok` / `download_failed` / `verify_failed:...` 等）。 */
    fun getLastResult(context: Context): String =
        prefs(context).getString(KEY_LAST_RESULT, "") ?: ""

    fun setLastResult(context: Context, result: String) {
        prefs(context).edit { putString(KEY_LAST_RESULT, result) }
    }
}
