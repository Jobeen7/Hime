// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech.failover

/**
 * 云端识别响应超时预算（纯函数，无 Android 依赖，可单测）。
 *
 * 口径：基准 10 秒；录音越长、终稿越值得等，预算随已录时长
 * 线性放宽（已录多久就多给多久）；上限 40 秒封顶——再长的
 * 录音也不无限等，到了就切备用或本地。已录时长为负按 0 计。
 */
object AsrTimeoutCalculator {
    /** 基准预算：刚开始录、还没攒出终稿时的等待上限。 */
    const val BASE_TIMEOUT_MS = 10_000L

    /** 预算上限：录音再长也不超过 40 秒。 */
    const val MAX_TIMEOUT_MS = 40_000L

    /** 本次会话的响应超时预算（毫秒）。 */
    fun timeoutMs(elapsedRecordedMs: Long): Long =
        (BASE_TIMEOUT_MS + elapsedRecordedMs.coerceAtLeast(0L)).coerceAtMost(MAX_TIMEOUT_MS)
}
