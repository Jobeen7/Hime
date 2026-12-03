// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import android.content.Context
import androidx.core.content.edit

/**
 * 联系人联想偏好（C07）。
 *
 * 开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 * （[MergePrefs.KEY_CONTACTS_SUGGEST]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.CONTACTS_SUGGEST]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。
 * 默认关：不打开开关就不读通讯录、也不问权限。
 *
 * 人名／手机号两个子开关与是否问过权限存在本文件
 * （`contacts_suggest_settings`），不与门控混在一起。
 * 人名、手机号默认都开（与参照的插件设置缺省一致）。
 */
object ContactsPrefs {

    const val PREFS_NAME = "contacts_suggest_settings"

    const val KEY_SHOW_NAMES = "contacts_show_names"
    const val KEY_SHOW_PHONES = "contacts_show_phones"
    const val KEY_PERMISSION_ASKED = "contacts_permission_asked"

    const val DEFAULT_ENABLED = false
    const val DEFAULT_SHOW_NAMES = true
    const val DEFAULT_SHOW_PHONES = true

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_CONTACTS_SUGGEST, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.CONTACTS_SUGGEST, enabled)
    }

    /** 候选里出人名（默认开）。 */
    fun showNames(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_NAMES, DEFAULT_SHOW_NAMES)

    fun setShowNames(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_NAMES, show) }
    }

    /** 候选里出手机号（默认开，注释是名字）。 */
    fun showPhones(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SHOW_PHONES, DEFAULT_SHOW_PHONES)

    fun setShowPhones(context: Context, show: Boolean) {
        prefs(context).edit { putBoolean(KEY_SHOW_PHONES, show) }
    }

    /** 是否发起过系统授权请求（首次请求前为 false，见 ContactsPermissionGate）。 */
    fun permissionAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PERMISSION_ASKED, false)

    fun setPermissionAsked(context: Context) {
        prefs(context).edit { putBoolean(KEY_PERMISSION_ASKED, true) }
    }
}
