// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.os.Build

/**
 * F12b Foxlet 离线翻译运行门控（纯判定，不初始化 Foxlet）：
 * 仅 Android 9（API 28）以上且 64 位 ARM 运行时启用。Foxlet 的 AAR
 * 只带 arm64-v8a 原生库、清单 minSdk 为 28；清单合并用
 * tools:overrideLibrary 放行后，本门控是唯一防线——不支持的设备上
 * 设置页如实说明、离线入口不可用，在线翻译不受影响，且绝不初始化 Foxlet。
 *
 * 纯函数 [isSupported] 可单测；[supported] 是 Android 侧的薄包装。
 */
object FoxletGate {
    /** Foxlet 原生库要求的最低 API（Android 9）。 */
    const val MIN_SDK = 28

    /** Foxlet 唯一提供的 ABI。 */
    const val REQUIRED_ABI = "arm64-v8a"

    fun isSupported(sdkInt: Int, supported64BitAbis: Array<String>): Boolean =
        sdkInt >= MIN_SDK && supported64BitAbis.contains(REQUIRED_ABI)

    fun supported(): Boolean = isSupported(Build.VERSION.SDK_INT, Build.SUPPORTED_64_BIT_ABIS)
}
