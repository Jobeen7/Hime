// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.addon

import android.content.ComponentName
import android.content.Context
import androidx.core.content.edit

/**
 * 扩展开关偏好：每个扩展默认关闭，用户在扩展设置页逐个启用后宿主
 * 才去绑定。默认关闭是 fail-closed：新装的扩展在用户点头前什么都
 * 跑不了，也不会被键盘发现即绑定。
 */
public object AddonPrefs {
    private const val PREFS_NAME = "addon_prefs"
    private const val KEY_ENABLED = "enabled_addons"

    public fun isEnabled(
        context: Context,
        component: ComponentName,
    ): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_ENABLED, emptySet())
            .orEmpty()
            .contains(component.flattenToString())

    public fun setEnabled(
        context: Context,
        component: ComponentName,
        enabled: Boolean,
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_ENABLED, emptySet()).orEmpty().toMutableSet()
        if (enabled) {
            current.add(component.flattenToString())
        } else {
            current.remove(component.flattenToString())
        }
        prefs.edit {
            putStringSet(KEY_ENABLED, current)
        }
    }
}
