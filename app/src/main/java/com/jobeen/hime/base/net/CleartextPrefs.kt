// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.net

import android.content.Context
import com.jobeen.hime.base.util.appContext

/**
 * 明文 HTTP 总开关（G1 P1-G / G4 P2-7；Lee 2026-12-05 定：局域网 http 不下线，
 * 显式 opt-in，默认禁）。
 *
 * 单一事实来源：WebDAV 与后续接进来的明文通道（如剪贴板同步）共用这一把门，
 * 不再各立开关。默认关；开启前须二次确认，开启后界面常驻警示（见
 * UserDictScreen 高级组）。
 *
 * 平台层说明：network_security_config.xml 的 base-config 仍须
 * cleartextTrafficPermitted="true"——那不是默认放行，而是平台层没有
 * “运行时再开”的口子：OkHttp 5.5.1 的 RealRoutePlanner.planConnectToRoute
 * 对明文请求查 Platform.isCleartextTrafficPermitted(host)，Android 上即
 * NetworkSecurityPolicy.isCleartextTrafficPermitted(host)；base-config 一关
 * 就全拒，应用层开关再也放行不了，开关变摆设、局域网 http 等于下线。
 * 因此“默认禁”由本开关在应用层执行，平台层只作“用户显式开启后能通”的
 * 前置许可。要彻底关明文，须先由产品决定下线局域网 http，再删开关、
 * 改 base-config 为 false（见 network_security_config.xml 注释）。
 */
object CleartextPrefs {
    // 与 WebDAV 配置同文件（user_dict_sync，设备本地状态、不随备份走）：
    // 键沿用 WebDAV 明文开关的旧键 webdav_allow_http，已开启的用户无需
    // 重新确认，旧值直接沿用。
    private const val PREFS_NAME = "user_dict_sync"
    private const val KEY_ALLOW_CLEARTEXT = "webdav_allow_http"

    private val prefs by lazy {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /** 是否允许 HTTP 明文传输，默认关。开关文案「允许 HTTP 明文传输（仅可信网络）」。 */
    var allowCleartext: Boolean
        // 应用未初始化（单测/极早期调用）时 fail-closed 返回关，
        // 不抛异常堵发送路径；生产进程内 appContext 恒可用。
        get() = runCatching { prefs.getBoolean(KEY_ALLOW_CLEARTEXT, false) }
            .getOrDefault(false)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_CLEARTEXT, value).apply()

    /**
     * 明文判定（纯函数）：https 一律放行；http 仅开关开时放行。
     * 调用方的 scheme 前置校验先拦非 http(s) 地址，这里只回答
     * “该地址是否走明文”。
     */
    fun httpAllowed(serverUrl: String, cleartextAllowed: Boolean): Boolean =
        !serverUrl.startsWith("http://") || cleartextAllowed
}
