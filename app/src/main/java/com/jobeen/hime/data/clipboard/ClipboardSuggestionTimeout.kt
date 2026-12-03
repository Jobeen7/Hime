// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.clipboard

/**
 * F13d 剪贴板建议超时（纯函数）：
 *
 * 复制后多久内仍把该条当作“新近复制”在提示条上显示；超时后提示条
 * 不再为这条出现，已显示的提示条到时自动收起。
 *
 * 单位为秒（参照实现以秒计：超时毫秒 = 秒数 × 1000），默认 3 秒。
 * 语义与参照一致：0 = 不显示建议；负数 = 永不超时（设置页
 * “永不超时”开关写 [NEVER_TIMEOUT_SECONDS]）。
 */
object ClipboardSuggestionTimeout {

    /** 默认 3 秒。 */
    const val DEFAULT_TIMEOUT_SECONDS = 3

    /** 永不超时档：设置页“永不超时”开关写此值。 */
    const val NEVER_TIMEOUT_SECONDS = -1

    /** 设置页下限：0 = 关闭（不显示建议）。 */
    const val MIN_TIMEOUT_SECONDS = 0

    /** 设置页上限：300 秒（5 分钟，覆盖旧的固定 5 分钟窗口）。 */
    const val MAX_TIMEOUT_SECONDS = 300

    fun timeoutMillis(timeoutSeconds: Int): Long = timeoutSeconds * 1000L

    /**
     * 复制时刻 [timestamp] 在 [now] 是否仍在建议有效期内。
     * 0 一律过期（含未来时间戳）；负数永不过期。
     */
    fun isSuggestionFresh(timestamp: Long, now: Long, timeoutSeconds: Int): Boolean {
        val timeout = timeoutMillis(timeoutSeconds)
        return timeout != 0L && (timeout < 0L || now - timestamp < timeout)
    }

    /**
     * 提示条还剩多久到期（毫秒）。已过期或关闭返回 0；
     * 负数（永不超时）返回 [Long.MAX_VALUE]，调用方不应对其排定时器。
     */
    fun remainingMillis(timestamp: Long, now: Long, timeoutSeconds: Int): Long {
        val timeout = timeoutMillis(timeoutSeconds)
        if (timeout == 0L) return 0L
        if (timeout < 0L) return Long.MAX_VALUE
        return (timeout - (now - timestamp)).coerceAtLeast(0L)
    }
}
