// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.base.speech

import android.content.Context
import androidx.core.content.edit

/**
 * 「语音发 AI」设置（E10）：按住空格录音、松手后识别结果直交
 * 当前 AI 模式的 8 项可调偏好。
 *
 * 存独立的 SharedPreferences（`voice_to_ai`），与语音纠错
 * `voice_corrections`、语音总开关分开——本页整个关掉
 * （发送时机＝从不发）不该影响语音识别原来的行为。
 */
data class VoiceToAiSettings(
    /** 0＝仅已进 AI 模式（默认）／1＝总是／2＝从不发。 */
    val sendMode: Int = VoiceToAiPrefs.SEND_WHEN_ARMED,
    /** 识别到的文字是否同时上屏（默认开：原文先上屏，AI 结果追加在后面）。 */
    val commitSource: Boolean = true,
    /** 是否把 [fixPrompt] 叠加到模式提示词前面（默认开）。 */
    val stackFixPrompt: Boolean = true,
    /** 叠加的语音纠错提示词（内容可改、可恢复默认）。 */
    val fixPrompt: String = VoiceToAiPrefs.DEFAULT_FIX_PROMPT,
    /** AI 失败时把识别到的原文上屏（默认开）。 */
    val commitOnFail: Boolean = true,
    /** 请求超时（秒，默认 20）。 */
    val timeoutSec: Int = 20,
    /** 太短的不发（默认 2 字）。 */
    val minChars: Int = 2,
    /** 太长截断（默认 500 字）。 */
    val maxChars: Int = 500,
    /** 语音浮层上显示「请求中／已发送」这类状态（默认开）。 */
    val showStatus: Boolean = true,
) {
    /** 总开关是否允许发送。 */
    val enabled: Boolean get() = sendMode != VoiceToAiPrefs.SEND_NEVER

    /** 没进模式时也发（落到默认模式）。 */
    val alwaysSend: Boolean get() = sendMode == VoiceToAiPrefs.SEND_ALWAYS
}

object VoiceToAiPrefs {
    /** 只在已经进了某个 AI 模式时才发送（默认）。 */
    const val SEND_WHEN_ARMED = 0

    /** 总是发送；没进模式时落到默认模式。 */
    const val SEND_ALWAYS = 1

    /** 关闭：完全不影响语音识别原来的行为。 */
    const val SEND_NEVER = 2

    private const val PREFS_NAME = "voice_to_ai"
    private const val KEY_SEND_MODE = "send_mode"
    private const val KEY_COMMIT_SOURCE = "commit_source"
    private const val KEY_STACK_FIX = "stack_fix"
    private const val KEY_FIX_PROMPT = "fix_prompt"
    private const val KEY_COMMIT_ON_FAIL = "commit_on_fail"
    private const val KEY_TIMEOUT_SEC = "timeout_sec"
    private const val KEY_MIN_CHARS = "min_chars"
    private const val KEY_MAX_CHARS = "max_chars"
    private const val KEY_SHOW_STATUS = "show_status"

    /**
     * 叠加在模式提示词前面的「语音纠错」提示（默认文案）。
     *
     * 分两句：前一句说明文字来自语音识别、可能有错；后一句要求
     * 先还原原意，再执行模式自身的提示词。这样本提示与模式提示
     * 词叠加时职责清晰：纠错归纠正、改写归模式。
     */
    const val DEFAULT_FIX_PROMPT =
        "以下文字由语音识别转写而成，可能含有识别错误。" +
            "请先结合上下文纠正其中明显的错字错词（只纠错，不改写语气、不扩写、不增删内容），" +
            "然后再按后面的要求处理。"

    val DEFAULTS = VoiceToAiSettings()

    fun load(context: Context): VoiceToAiSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VoiceToAiSettings(
            sendMode = prefs.getInt(KEY_SEND_MODE, DEFAULTS.sendMode)
                .coerceIn(SEND_WHEN_ARMED, SEND_NEVER),
            commitSource = prefs.getBoolean(KEY_COMMIT_SOURCE, DEFAULTS.commitSource),
            stackFixPrompt = prefs.getBoolean(KEY_STACK_FIX, DEFAULTS.stackFixPrompt),
            fixPrompt = prefs.getString(KEY_FIX_PROMPT, DEFAULTS.fixPrompt)
                ?.takeIf { it.isNotBlank() } ?: DEFAULTS.fixPrompt,
            commitOnFail = prefs.getBoolean(KEY_COMMIT_ON_FAIL, DEFAULTS.commitOnFail),
            timeoutSec = prefs.getInt(KEY_TIMEOUT_SEC, DEFAULTS.timeoutSec).coerceIn(5, 120),
            minChars = prefs.getInt(KEY_MIN_CHARS, DEFAULTS.minChars).coerceIn(0, 20),
            maxChars = prefs.getInt(KEY_MAX_CHARS, DEFAULTS.maxChars).coerceIn(50, 4000),
            showStatus = prefs.getBoolean(KEY_SHOW_STATUS, DEFAULTS.showStatus),
        )
    }

    fun setSendMode(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_SEND_MODE, value.coerceIn(SEND_WHEN_ARMED, SEND_NEVER))
        }
    }

    fun setCommitSource(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_COMMIT_SOURCE, value)
        }
    }

    fun setStackFixPrompt(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_STACK_FIX, value)
        }
    }

    fun setFixPrompt(context: Context, value: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_FIX_PROMPT, value.ifBlank { DEFAULT_FIX_PROMPT })
        }
    }

    fun setCommitOnFail(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_COMMIT_ON_FAIL, value)
        }
    }

    fun setTimeoutSec(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_TIMEOUT_SEC, value.coerceIn(5, 120))
        }
    }

    fun setMinChars(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_MIN_CHARS, value.coerceIn(0, 20))
        }
    }

    fun setMaxChars(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_MAX_CHARS, value.coerceIn(50, 4000))
        }
    }

    fun setShowStatus(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_SHOW_STATUS, value)
        }
    }

    /** 恢复本页全部默认（设置页「恢复本页默认」用）。 */
    fun resetAll(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit { clear() }
    }
}
