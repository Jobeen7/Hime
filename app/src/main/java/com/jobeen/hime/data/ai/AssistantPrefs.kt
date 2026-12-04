// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai

import android.content.Context
import androidx.core.content.edit
import java.io.File

/**
 * F12 助手偏好（`assistant_prefs`）：引擎偏好、本地模型目录、翻译默认项。
 * 只存配置，不存密钥（服务商 token 仍走 [AiRepository] 的加密存储）。
 */
object AssistantPrefs {
    private const val PREFS_NAME = "assistant_prefs"
    private const val KEY_ENGINE_PREFERENCE = "engine_preference"
    private const val KEY_LOCAL_MODEL_DIR = "local_model_dir"
    private const val KEY_TRANSLATE_VENDOR = "translate_vendor"
    private const val KEY_TRANSLATE_SOURCE = "translate_source"
    private const val KEY_TRANSLATE_TARGET = "translate_target"
    /** 在线翻译一次性提示是否已展示（P1-3）：展示过即不再打扰。 */
    private const val KEY_TRANSLATE_ONLINE_NOTICE_SHOWN = "translate_online_notice_shown"
    private const val KEY_LAST_WRITE_MODE = "last_write_mode"
    private const val KEY_LAST_ASK_MODE = "last_ask_mode"

    const val DEFAULT_TRANSLATE_VENDOR = "microsoft"
    const val DEFAULT_TRANSLATE_SOURCE = "auto"
    const val DEFAULT_TRANSLATE_TARGET = "en"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getEnginePreference(context: Context): EnginePreference {
        val raw = prefs(context).getString(KEY_ENGINE_PREFERENCE, null)
        return runCatching { EnginePreference.valueOf(raw ?: "") }.getOrDefault(EnginePreference.CLOUD)
    }

    fun setEnginePreference(context: Context, preference: EnginePreference) {
        prefs(context).edit { putString(KEY_ENGINE_PREFERENCE, preference.name) }
    }

    /** 本地模型目录（用户自带导入的 `.gguf` 所在目录；空＝未指定）。 */
    fun getLocalModelDir(context: Context): File? {
        val raw = prefs(context).getString(KEY_LOCAL_MODEL_DIR, "").orEmpty().trim()
        if (raw.isEmpty()) return null
        return File(raw)
    }

    fun setLocalModelDir(context: Context, path: String) {
        prefs(context).edit { putString(KEY_LOCAL_MODEL_DIR, path.trim()) }
    }

    fun getTranslateVendor(context: Context): String =
        prefs(context).getString(KEY_TRANSLATE_VENDOR, DEFAULT_TRANSLATE_VENDOR)
            ?: DEFAULT_TRANSLATE_VENDOR

    fun setTranslateVendor(context: Context, vendorId: String) {
        prefs(context).edit { putString(KEY_TRANSLATE_VENDOR, vendorId) }
    }

    /** 在线翻译一次性提示是否已展示过。 */
    fun isTranslateOnlineNoticeShown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRANSLATE_ONLINE_NOTICE_SHOWN, false)

    fun setTranslateOnlineNoticeShown(context: Context) {
        prefs(context).edit { putBoolean(KEY_TRANSLATE_ONLINE_NOTICE_SHOWN, true) }
    }

    fun getTranslateSource(context: Context): String =
        prefs(context).getString(KEY_TRANSLATE_SOURCE, DEFAULT_TRANSLATE_SOURCE)
            ?: DEFAULT_TRANSLATE_SOURCE

    fun getTranslateTarget(context: Context): String =
        prefs(context).getString(KEY_TRANSLATE_TARGET, DEFAULT_TRANSLATE_TARGET)
            ?: DEFAULT_TRANSLATE_TARGET

    fun setTranslateLanguages(context: Context, source: String, target: String) {
        prefs(context).edit {
            putString(KEY_TRANSLATE_SOURCE, source)
            putString(KEY_TRANSLATE_TARGET, target)
        }
    }

    fun getLastWriteMode(context: Context): String =
        prefs(context).getString(KEY_LAST_WRITE_MODE, AssistantModes.HELP_WRITE_DEFAULT_MODE_ID)
            ?: AssistantModes.HELP_WRITE_DEFAULT_MODE_ID

    fun setLastWriteMode(context: Context, modeId: String) {
        prefs(context).edit { putString(KEY_LAST_WRITE_MODE, modeId) }
    }

    fun getLastAskMode(context: Context): String =
        prefs(context).getString(KEY_LAST_ASK_MODE, AssistantModes.DEFAULT_MODE_ID)
            ?: AssistantModes.DEFAULT_MODE_ID

    fun setLastAskMode(context: Context, modeId: String) {
        prefs(context).edit { putString(KEY_LAST_ASK_MODE, modeId) }
    }
}
