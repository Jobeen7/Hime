// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.Context

/**
 * 计算器候选偏好（F15）。
 *
 * 开关状态与其它合并功能门控同口径：存在 `merge_prefs`
 * （[MergePrefs.KEY_CALCULATOR]），由 [MergeWiring.syncFromPrefs] 同步进
 * [MergeFeatureGate.Feature.CALCULATOR]；设置页切换走
 * [MergeWiring.setFeature]（写偏好 + 立即同步门控）。
 * 默认开：此前计算器注入无开关、算式即注入；加门控后缺省行为不变，
 * 关掉才停注入（九键裸数字本就不注入，见 isLikelyExpression）。
 */
object CalculatorPrefs {

    const val DEFAULT_ENABLED = true

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(MergeWiring.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(MergePrefs.KEY_CALCULATOR, DEFAULT_ENABLED)

    fun setEnabled(context: Context, enabled: Boolean) {
        MergeWiring.setFeature(context, MergeFeatureGate.Feature.CALCULATOR, enabled)
    }
}
