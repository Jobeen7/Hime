// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

/**
 * F11 内存压力：键盘收起时判断系统是否缺内存，缺就把空闲的语音模型卸掉。
 *
 * 判定口径（与参考实现同规则）：系统已标记 lowMemory，或可用内存低于
 * 系统低内存线的 2 倍，或低于总内存的 1/8。参数取自
 * ActivityManager.MemoryInfo；拿不到总内存（0）时只看前两条。
 */
object AsrMemoryPressure {
    fun isTight(availBytes: Long, thresholdBytes: Long, totalBytes: Long, lowMemory: Boolean): Boolean {
        if (lowMemory) return true
        if (thresholdBytes > 0 && availBytes < thresholdBytes * 2) return true
        return totalBytes > 0 && availBytes < totalBytes / 8
    }

    /**
     * 键盘收起时的释放决策：会话进行中不释放（会断识别）；空闲且
     * 内存紧才释放。释放本身由调用方执行（解绑 :speech 服务，
     * 模型随进程回收）。
     */
    fun shouldReleaseOnKeyboardHidden(
        sessionActive: Boolean,
        availBytes: Long,
        thresholdBytes: Long,
        totalBytes: Long,
        lowMemory: Boolean,
    ): Boolean = !sessionActive && isTight(availBytes, thresholdBytes, totalBytes, lowMemory)
}
