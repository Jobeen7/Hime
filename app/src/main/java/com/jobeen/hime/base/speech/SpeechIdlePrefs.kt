// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import android.content.Context
import androidx.core.content.edit

/**
 * 语音模型空闲释放（C15）：会话收尾后多久解绑 :speech 服务、
 * 释放已加载的语音模型。
 *
 * 此前写死 3 分钟（[SherpaSpeechClient] 的 `IDLE_UNBIND_DELAY_MS`）；
 * 本页把它变成可调项：1／5／10／30／60 分钟和“永不”（0＝常驻，
 * 不解绑）。默认值 3 = 旧行为；改完下次空闲计时即生效，不用重启。
 * 存独立 SharedPreferences（`speech_idle`），与语音总开关分开。
 */
object SpeechIdlePrefs {
    private const val PREFS_NAME = "speech_idle"
    private const val KEY_IDLE_MINUTES = "idle_minutes"

    /** 关“语音常驻”时恢复的分钟数：上一个非 0 值，未设过时默认 3 分钟。 */
    private const val KEY_LAST_NONZERO_MINUTES = "last_nonzero_minutes"

    /** 默认 3 分钟 = 改动前的写死值。 */
    const val DEFAULT_MINUTES = 3

    fun idleMinutes(context: Context): Int {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_IDLE_MINUTES, DEFAULT_MINUTES)
            .coerceAtLeast(0)
    }

    /** 空闲释放分钟数是否写过（性能页“偏好全空”判定用，不读默认值）。 */
    fun hasStoredValue(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .contains(KEY_IDLE_MINUTES)

    /** 上一个非 0 空闲分钟数（关“语音常驻”时恢复用；未设过时默认 3 分钟）。 */
    fun lastNonZeroMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_NONZERO_MINUTES, DEFAULT_MINUTES)
            .coerceAtLeast(1)

    fun setIdleMinutes(context: Context, minutes: Int) {
        val value = minutes.coerceAtLeast(0)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_IDLE_MINUTES, value)
            // 0＝常驻：不覆盖上一个非 0 值，关常驻时恢复它。
            if (value > 0) putInt(KEY_LAST_NONZERO_MINUTES, value)
        }
    }
}
