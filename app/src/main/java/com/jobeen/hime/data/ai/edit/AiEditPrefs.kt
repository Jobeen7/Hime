// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.ai.edit

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.builtins.ListSerializer

/**
 * AI 编辑面板的偏好（D06）：选中润色提示词 id、用户自定义预设、
 * 是否默认取上次语音文本作编辑目标。存 SharedPreferences，与 AiPrefs
 * 同风格；面板总开关/自动选提示词两开关入口在命令面板页
 * （AiSettingsScreen）。default_to_last_asr 键保留 PREVIEW：语音指令
 * 入口未接线、无消费端，故不设开关行（复核关口 G7-02），接线时再上入口。
 *
 * 编解码是纯函数（[encodeCustomPresets]／[decodeCustomPresets]），
 * 可主机单测；损坏的 JSON 诚实丢弃（返回空表），不崩溃、不静默编造。
 */
object AiEditPrefs {
    private const val PREFS_NAME = "ai_edit_prefs"
    private const val KEY_SELECTED_PRESET_ID = "selected_polish_preset_id"
    private const val KEY_CUSTOM_PRESETS_JSON = "custom_polish_presets_json"
    private const val KEY_DEFAULT_TO_LAST_ASR = "default_to_last_asr"
    private const val KEY_PANEL_ENABLED = "panel_enabled"
    private const val KEY_AUTO_SELECT_PRESET = "auto_select_polish_preset"

    const val DEFAULT_TO_LAST_ASR = true
    const val DEFAULT_PANEL_ENABLED = true

    /** 自动选提示词开关：默认关闭，由用户显式开启（入口在命令面板页）。 */
    const val DEFAULT_AUTO_SELECT_PRESET = false

    private val json = JsonUtil.lenient

    fun encodeCustomPresets(presets: List<AiEditPromptPreset>): String =
        json.encodeToString(ListSerializer(AiEditPromptPreset.serializer()), presets)

    fun decodeCustomPresets(raw: String?): List<AiEditPromptPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer(AiEditPromptPreset.serializer()), raw)
        }.getOrElse { emptyList() }
            .filter { it.id.isNotBlank() && it.title.isNotBlank() && !it.builtin }
    }

    /** 全部可用预设：内置 4 个在前，用户自定义在后。 */
    fun allPresets(context: Context): List<AiEditPromptPreset> =
        BUILTIN_POLISH_PRESETS + getCustomPresets(context)

    fun getSelectedPresetId(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SELECTED_PRESET_ID, DEFAULT_POLISH_PRESET_ID)
            ?: DEFAULT_POLISH_PRESET_ID

    fun setSelectedPresetId(context: Context, presetId: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_SELECTED_PRESET_ID, presetId)
        }
    }

    fun getCustomPresets(context: Context): List<AiEditPromptPreset> =
        decodeCustomPresets(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CUSTOM_PRESETS_JSON, null),
        )

    fun setCustomPresets(context: Context, presets: List<AiEditPromptPreset>) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_CUSTOM_PRESETS_JSON, encodeCustomPresets(presets))
        }
    }

    /** PREVIEW：无消费端，设置页无开关行；语音指令入口接线后启用。 */
    fun isDefaultToLastAsr(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DEFAULT_TO_LAST_ASR, DEFAULT_TO_LAST_ASR)

    fun setDefaultToLastAsr(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_DEFAULT_TO_LAST_ASR, value)
        }
    }

    /** 面板总开关：关了识别后不弹面板（识别文本照常上屏）。 */
    fun isPanelEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PANEL_ENABLED, DEFAULT_PANEL_ENABLED)

    fun setPanelEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_PANEL_ENABLED, value)
        }
    }

    /** 自动选提示词开关：开时面板润色前先分类选预设（用户手动选过预设时不分类）。 */
    fun isAutoSelectPreset(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SELECT_PRESET, DEFAULT_AUTO_SELECT_PRESET)

    fun setAutoSelectPreset(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_AUTO_SELECT_PRESET, value)
        }
    }
}
