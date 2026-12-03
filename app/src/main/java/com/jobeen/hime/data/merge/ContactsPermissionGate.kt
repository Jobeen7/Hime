// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * 联系人权限门控（C07，纯函数，不依赖 Android）。
 *
 * 开关打开时才要通讯录权限（不打开就不问）；授权状态决定下一步：
 * - 已授权 → 直接开；
 * - 没问过 → 弹系统授权框；
 * - 问过、用户拒绝但还能再问 → 先讲清楚用途（只读进内存，不学习、
 *   不备份、不同步、不联网），再由用户点“重新申请”；
 * - 问过、用户选了“不再询问” → 不再弹系统框，只讲清楚用途并给
 *   “去系统设置开启”入口。
 *
 * [permanentlyDenied] 由调用方按系统口径判定（拒绝后
 * shouldShowRequestPermissionRationale 为 false 即视为不再询问）；
 * [askedBefore] 由设置页在首次发起授权请求后持久化（见 [ContactsPrefs]）。
 */
object ContactsPermissionGate {

    enum class Decision {
        /** 已授权：直接执行开启动作。 */
        ALLOW,
        /** 没问过：弹系统授权框。 */
        REQUEST_PERMISSION,
        /** 拒绝过、还能再问：先讲用途，再由用户点“重新申请”。 */
        SHOW_RATIONALE,
        /** 拒绝且不再询问：只讲用途，给“去系统设置开启”入口，不再弹框。 */
        SHOW_DENIED_SETTINGS,
    }

    fun decide(
        hasPermission: Boolean,
        askedBefore: Boolean,
        permanentlyDenied: Boolean,
    ): Decision {
        if (hasPermission) return Decision.ALLOW
        if (!askedBefore) return Decision.REQUEST_PERMISSION
        if (permanentlyDenied) return Decision.SHOW_DENIED_SETTINGS
        return Decision.SHOW_RATIONALE
    }
}
