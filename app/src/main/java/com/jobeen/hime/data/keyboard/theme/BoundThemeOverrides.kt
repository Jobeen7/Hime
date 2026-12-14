// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import androidx.core.content.edit

/**
 * 主题绑定覆盖层（皮肤第一批 A）：切到带绑定主题时，绑定值只写本层，
 * 不改写用户全局选择；各渲染入口读「生效值」＝覆盖层有值用覆盖、
 * 无值回用户选择。切走／切无绑定主题即清本层，用户选择原样生效，
 * 绑定期内用户改的全局选择也保留（解绑后生效）。
 *
 * 语义对照来源仓 D 源码：IconThemeManager 的 boundThemeOverrideName
 * 只覆盖生效主题、用户所选另存（syncThemeBinding）；FontSets 的
 * 生效优先级「预览＞主题绑定字体集＞用户全局」（snapshot）。
 * 本层落盘在 `theme_binding` 偏好文件（与旧快照同文件、键名前缀
 * `override.` 区分），进程重启后生效值仍由本层决定，不需重同步。
 */
object BoundThemeOverrides {

    const val PREFS_NAME = "theme_binding"

    private const val KEY_FAMILY = "override.family"
    private const val KEY_FONT = "override.font"
    private const val KEY_FONT_SET = "override.font_set"
    private const val KEY_ICON_THEME_ID = "override.icon_theme_id"
    private const val KEY_ICON_THEME_NAME = "override.icon_theme_name"
    private const val KEY_LAYOUT_ID = "override.layout_id"
    private const val KEY_SOUND_SET = "override.sound_set"
    private const val KEY_SOUND_ENABLED = "override.sound_enabled"
    private const val KEY_SOUND_VOLUME = "override.sound_volume"
    private const val KEY_CUSTOM_SOUND_ENABLED = "override.custom_sound_enabled"
    private const val KEY_CUSTOM_SOUND_PATH = "override.custom_sound_path"

    /** 一次绑定的全部覆盖值；null＝该项无绑定（回用户选择），空串＝无绑定（三修自愈清除）。 */
    data class Overrides(
        val familyId: String,
        val font: String? = null,
        val fontSet: String? = null,
        val iconThemeId: String? = null,
        val iconThemeName: String? = null,
        val layoutId: String? = null,
        val soundSet: String? = null,
        val soundEnabled: Boolean? = null,
        val soundVolume: Int? = null,
        val customSoundEnabled: Boolean? = null,
        val customSoundPath: String? = null,
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 写覆盖层（整层替换：旧绑定的残留字段不带进新绑定）。 */
    fun set(context: Context, overrides: Overrides) {
        prefs(context).edit {
            remove(KEY_FONT); remove(KEY_FONT_SET)
            remove(KEY_ICON_THEME_ID); remove(KEY_ICON_THEME_NAME)
            remove(KEY_LAYOUT_ID); remove(KEY_SOUND_SET)
            remove(KEY_SOUND_ENABLED); remove(KEY_SOUND_VOLUME)
            remove(KEY_CUSTOM_SOUND_ENABLED); remove(KEY_CUSTOM_SOUND_PATH)
            putString(KEY_FAMILY, overrides.familyId)
            overrides.font?.let { putString(KEY_FONT, it) }
            overrides.fontSet?.let { putString(KEY_FONT_SET, it) }
            // 空串图标绑定＝无绑定（三修）：不落盘空串覆盖，
            // 否则它会长期压住用户显式选择且永不自愈。
            overrides.iconThemeId?.takeIf { it.isNotBlank() }
                ?.let { putString(KEY_ICON_THEME_ID, it) }
            overrides.iconThemeName?.takeIf { it.isNotBlank() }
                ?.let { putString(KEY_ICON_THEME_NAME, it) }
            overrides.layoutId?.let { putString(KEY_LAYOUT_ID, it) }
            overrides.soundSet?.let { putString(KEY_SOUND_SET, it) }
            overrides.soundEnabled?.let { putBoolean(KEY_SOUND_ENABLED, it) }
            overrides.soundVolume?.let { putInt(KEY_SOUND_VOLUME, it) }
            overrides.customSoundEnabled?.let { putBoolean(KEY_CUSTOM_SOUND_ENABLED, it) }
            overrides.customSoundPath?.let { putString(KEY_CUSTOM_SOUND_PATH, it) }
        }
    }

    /** 清覆盖层（只清 override.*，不动同文件旧快照键）。 */
    fun clear(context: Context) {
        prefs(context).edit {
            remove(KEY_FAMILY); remove(KEY_FONT); remove(KEY_FONT_SET)
            remove(KEY_ICON_THEME_ID); remove(KEY_ICON_THEME_NAME)
            remove(KEY_LAYOUT_ID); remove(KEY_SOUND_SET)
            remove(KEY_SOUND_ENABLED); remove(KEY_SOUND_VOLUME)
            remove(KEY_CUSTOM_SOUND_ENABLED); remove(KEY_CUSTOM_SOUND_PATH)
        }
    }

    /**
     * 只清绑定图标覆盖（字体/布局/音效绑定不动）：用户在设置页
     * 显式切换图标主题时调——显式选择获胜，不再出现行上显示
     * 已选中、工具栏却纹丝不动的假选中。返回此前是否有绑定图标。
     */
    fun clearIconOverride(context: Context): Boolean {
        if (iconThemeId(context) == null && iconThemeName(context) == null) {
            return false
        }
        prefs(context).edit {
            remove(KEY_ICON_THEME_ID); remove(KEY_ICON_THEME_NAME)
        }
        return true
    }

    /**
     * 空串图标覆盖自愈（三修，H1）：旧版本/导入包写下的空串
     * id/name 视为无绑定并清除，用户显式选择不再被空串压住。
     * 名有效而 id 空串的残缺层保留名（渲染按名加载）。
     * 返回是否清除了空串覆盖。
     */
    fun healBlankIconOverride(context: Context): Boolean {
        val id = iconThemeId(context)
        val name = iconThemeName(context)
        val blankName = name != null && name.isBlank()
        val blankIdNoName = id != null && id.isBlank() && name.isNullOrBlank()
        if (!blankName && !blankIdNoName) return false
        prefs(context).edit {
            remove(KEY_ICON_THEME_ID); remove(KEY_ICON_THEME_NAME)
        }
        return true
    }

    /** 只改绑定图标主题名（旧 slug 名自愈为真实主题名，id 不动）。 */
    fun setIconThemeName(context: Context, name: String) {
        if (iconThemeId(context) == null) return
        prefs(context).edit { putString(KEY_ICON_THEME_NAME, name) }
    }

    /** 覆盖层是否有值（无绑定切换时免写盘/免刷新）。 */
    fun hasAny(context: Context): Boolean = familyId(context) != null

    fun familyId(context: Context): String? =
        prefs(context).getString(KEY_FAMILY, null)

    /** 绑定字体（FontChoice 存储串）；null＝无绑定。 */
    fun font(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_FONT) }?.getString(KEY_FONT, null)

    /** 绑定字体集名；null＝无绑定。 */
    fun fontSet(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_FONT_SET) }?.getString(KEY_FONT_SET, null)

    /** 绑定图标主题 id；null＝无绑定，空串＝无绑定（三修自愈清除）。 */
    fun iconThemeId(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_ICON_THEME_ID) }
            ?.getString(KEY_ICON_THEME_ID, null)

    /** 绑定图标主题名（渲染侧按名加载）；null＝无绑定，空串＝无绑定（三修自愈清除）。 */
    fun iconThemeName(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_ICON_THEME_NAME) }
            ?.getString(KEY_ICON_THEME_NAME, null)

    /** 绑定布局 id；null＝无绑定，空串＝绑「不用自创布局」。 */
    fun layoutId(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_LAYOUT_ID) }?.getString(KEY_LAYOUT_ID, null)

    /** 绑定音效集名；null＝无绑定。 */
    fun soundSet(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_SOUND_SET) }?.getString(KEY_SOUND_SET, null)

    fun soundEnabled(context: Context): Boolean? =
        prefs(context).takeIf { it.contains(KEY_SOUND_ENABLED) }
            ?.getBoolean(KEY_SOUND_ENABLED, true)

    fun soundVolume(context: Context): Int? =
        prefs(context).takeIf { it.contains(KEY_SOUND_VOLUME) }
            ?.getInt(KEY_SOUND_VOLUME, 100)?.coerceIn(0, 100)

    fun customSoundEnabled(context: Context): Boolean? =
        prefs(context).takeIf { it.contains(KEY_CUSTOM_SOUND_ENABLED) }
            ?.getBoolean(KEY_CUSTOM_SOUND_ENABLED, false)

    /** 字体集改名同步当前绑定覆盖名（集不存在时不写）。 */
    fun renameFontSet(context: Context, oldName: String, newName: String) {
        if (fontSet(context) == oldName) {
            prefs(context).edit { putString(KEY_FONT_SET, newName) }
        }
    }

    /** 音效集改名同步当前绑定覆盖名。 */
    fun renameSoundSet(context: Context, oldName: String, newName: String) {
        if (soundSet(context) == oldName) {
            prefs(context).edit { putString(KEY_SOUND_SET, newName) }
        }
    }

    fun customSoundPath(context: Context): String? =
        prefs(context).takeIf { it.contains(KEY_CUSTOM_SOUND_PATH) }
            ?.getString(KEY_CUSTOM_SOUND_PATH, null)
}
