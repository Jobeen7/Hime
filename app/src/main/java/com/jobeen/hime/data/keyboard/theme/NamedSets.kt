// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.keyboard.theme

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * 命名字体集／音效集注册表（皮肤再核查 C 组）。
 *
 * 来源仓对照：D 字体集管理（命名多套、角色字体、改名同步绑定，
 * input/font/FontSet.kt:11-165）与 A/G 音效包选择
 * （data/soundeffect/SoundEffectManager.kt）；虎鹅解包 boundFontSet／
 * boundSoundSet 为名字段、覆盖不改写用户选择。此前 Hime 只有绑定
 * 字段与覆盖层，名字解析不到注册表即回用户值——集本体不存在，
 * 选择入口也不存在。本注册表补齐：保存当前选择为命名集、按名
 * 解析（大小写不敏感）、改名、删除；绑定生效读口经此解析。
 * 存储：appearance_settings 内两键 JSON，损坏一律空表不崩。
 */
object NamedSets {
    private const val KEY_FONT_SETS = "named.font_sets"
    private const val KEY_SOUND_SETS = "named.sound_sets"
    const val MAX_NAME = 64
    const val MAX_SETS = 64

    data class SoundSet(
        val enabled: Boolean,
        val volume: Int,
        val customEnabled: Boolean,
        val customPath: String,
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(GlobalFonts.PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeName(raw: String): String = raw.trim().take(MAX_NAME)

    // ---- 字体集：名 -> (角色 stored -> FontChoice 存储串) ----
    fun encodeFontSets(sets: Map<String, Map<String, String>>): String =
        buildJsonObject {
            for ((name, roles) in sets) {
                put(name, buildJsonObject { for ((r, v) in roles) put(r, v) })
            }
        }.toString()

    fun decodeFontSets(raw: String?): Map<String, Map<String, String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }
            .getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Map<String, String>>()
        for ((name, value) in root) {
            val roles = runCatching { value.jsonObject }.getOrNull() ?: continue
            val map = roles.entries.mapNotNull { (role, v) ->
                if (FontRole.entries.none { it.stored == role }) null
                else v.jsonPrimitive.contentOrNull?.let { role to it }
            }.toMap()
            if (map.isNotEmpty()) out[normalizeName(name)] = map
            if (out.size >= MAX_SETS) break
        }
        return out
    }

    fun fontSets(context: Context): Map<String, Map<FontRole, FontChoice>> =
        decodeFontSets(prefs(context).getString(KEY_FONT_SETS, null))
            .mapValues { (_, roles) ->
                roles.entries.associate { (stored, raw) ->
                    FontRole.entries.first { it.stored == stored } to
                        FontChoice.parse(raw)
                }
            }

    /** 按名解析字体集（大小写不敏感）；未知返回 null，调用方回落。 */
    fun fontSet(context: Context, name: String): Map<FontRole, FontChoice>? {
        val key = normalizeName(name)
        if (key.isEmpty()) return null
        val sets = fontSets(context)
        return sets[key] ?: sets.entries.firstOrNull {
            it.key.equals(key, ignoreCase = true)
        }?.value
    }

    fun saveFontSet(
        context: Context,
        name: String,
        choices: Map<FontRole, FontChoice>,
    ): Boolean {
        val key = normalizeName(name)
        if (key.isEmpty() || choices.isEmpty()) return false
        val sets = decodeFontSets(prefs(context).getString(KEY_FONT_SETS, null))
            .toMutableMap()
        if (key !in sets && sets.size >= MAX_SETS) return false
        sets[key] = choices.entries.associate {
            it.key.stored to FontChoice.store(it.value)
        }
        prefs(context).edit { putString(KEY_FONT_SETS, encodeFontSets(sets)) }
        return true
    }

    fun deleteFontSet(context: Context, name: String) {
        val sets = decodeFontSets(prefs(context).getString(KEY_FONT_SETS, null))
            .toMutableMap()
        if (sets.remove(normalizeName(name)) != null) {
            prefs(context).edit { putString(KEY_FONT_SETS, encodeFontSets(sets)) }
        }
    }

    /** 改名并同步当前绑定覆盖名（D 改名同步主题绑定口径）。 */
    fun renameFontSet(context: Context, oldName: String, newName: String): Boolean {
        val old = normalizeName(oldName)
        val new = normalizeName(newName)
        if (old.isEmpty() || new.isEmpty() || old == new) return false
        val sets = decodeFontSets(prefs(context).getString(KEY_FONT_SETS, null))
            .toMutableMap()
        val value = sets.remove(old) ?: return false
        if (new in sets) return false
        sets[new] = value
        prefs(context).edit { putString(KEY_FONT_SETS, encodeFontSets(sets)) }
        BoundThemeOverrides.renameFontSet(context, old, new)
        return true
    }

    // ---- 音效集：名 -> 开关/音量/自定义 ----
    fun encodeSoundSets(sets: Map<String, SoundSet>): String =
        buildJsonObject {
            for ((name, s) in sets) {
                put(name, buildJsonObject {
                    put("enabled", s.enabled)
                    put("volume", s.volume.coerceIn(0, 100))
                    put("customEnabled", s.customEnabled)
                    put("customPath", s.customPath)
                })
            }
        }.toString()

    fun decodeSoundSets(raw: String?): Map<String, SoundSet> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }
            .getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, SoundSet>()
        for ((name, value) in root) {
            val obj = runCatching { value.jsonObject }.getOrNull() ?: continue
            out[normalizeName(name)] = SoundSet(
                enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                volume = (obj["volume"]?.jsonPrimitive?.intOrNull ?: 50)
                    .coerceIn(0, 100),
                customEnabled =
                    obj["customEnabled"]?.jsonPrimitive?.booleanOrNull ?: false,
                customPath = obj["customPath"]?.jsonPrimitive?.contentOrNull
                    ?.take(512).orEmpty(),
            )
            if (out.size >= MAX_SETS) break
        }
        return out
    }

    fun soundSets(context: Context): Map<String, SoundSet> =
        decodeSoundSets(prefs(context).getString(KEY_SOUND_SETS, null))

    fun soundSet(context: Context, name: String): SoundSet? {
        val key = normalizeName(name)
        if (key.isEmpty()) return null
        val sets = soundSets(context)
        return sets[key] ?: sets.entries.firstOrNull {
            it.key.equals(key, ignoreCase = true)
        }?.value
    }

    fun saveSoundSet(context: Context, name: String, set: SoundSet): Boolean {
        val key = normalizeName(name)
        if (key.isEmpty()) return false
        val sets = soundSets(context).toMutableMap()
        if (key !in sets && sets.size >= MAX_SETS) return false
        sets[key] = set.copy(volume = set.volume.coerceIn(0, 100))
        prefs(context).edit { putString(KEY_SOUND_SETS, encodeSoundSets(sets)) }
        return true
    }

    fun deleteSoundSet(context: Context, name: String) {
        val sets = soundSets(context).toMutableMap()
        if (sets.remove(normalizeName(name)) != null) {
            prefs(context).edit { putString(KEY_SOUND_SETS, encodeSoundSets(sets)) }
        }
    }

    fun renameSoundSet(context: Context, oldName: String, newName: String): Boolean {
        val old = normalizeName(oldName)
        val new = normalizeName(newName)
        if (old.isEmpty() || new.isEmpty() || old == new) return false
        val sets = soundSets(context).toMutableMap()
        val value = sets.remove(old) ?: return false
        if (new in sets) return false
        sets[new] = value
        prefs(context).edit { putString(KEY_SOUND_SETS, encodeSoundSets(sets)) }
        BoundThemeOverrides.renameSoundSet(context, old, new)
        return true
    }
}
