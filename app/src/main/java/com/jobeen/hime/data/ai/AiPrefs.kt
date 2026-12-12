// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import androidx.core.content.edit

/**
 * AI 偏好：只剩首次使用一次性确认旗标。命令面板前缀组已删，
 * 其偏好键无消费方，一并删除。
 */
object AiPrefs {
    private const val PREFS_NAME = "ai_prefs"
    /** AI 首次使用一次性确认是否已展示（EXT-P2-2，做法同 P1-3 翻译提示）：展示过即不再打扰。 */
    private const val KEY_AI_FIRST_USE_CONFIRM_SHOWN = "aiFirstUseConfirmShown"

    /** AI 首次使用一次性确认是否已展示过。 */
    fun isAiFirstUseConfirmShown(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AI_FIRST_USE_CONFIRM_SHOWN, false)

    fun setAiFirstUseConfirmShown(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_AI_FIRST_USE_CONFIRM_SHOWN, true)
        }
    }
}
