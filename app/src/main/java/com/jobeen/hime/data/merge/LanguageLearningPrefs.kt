// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context

/**
 * 外语学习偏好（E04）。
 *
 * 总开关走合并门控（merge_prefs 的 [MergePrefs.KEY_LANGUAGE_LEARNING]），
 * 由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.LANGUAGE_LEARNING]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。默认关（与源实现
 * 一致：`enabled` 缺省 false；无数据时学习条自然无内容）。
 *
 * “只显示命中项”同样存 merge_prefs（[MergePrefs.KEY_LANGUAGE_LEARNING_HITS_ONLY]），
 * 默认开（与源实现一致：`display_mode` 缺省 MODE_HITS_ONLY）。
 *
 * 目前只有英语（CC-CEDICT 内置）：没有语言切换偏好。日语包的下载源与
 * 许可证未核对（Q35），核对出可合规分发的许可证之前不加语言选项。
 */
object LanguageLearningPrefs {

    const val DEFAULT_ENABLED = false
    const val DEFAULT_HITS_ONLY = true

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_LANGUAGE_LEARNING, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.LANGUAGE_LEARNING, enabled)
    }

    fun isHitsOnly(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_LANGUAGE_LEARNING_HITS_ONLY, DEFAULT_HITS_ONLY)

    fun setHitsOnly(context: Context, hitsOnly: Boolean) {
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(MergePrefs.KEY_LANGUAGE_LEARNING_HITS_ONLY, hitsOnly)
            .apply()
    }
}
