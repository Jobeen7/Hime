// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.data.keyboard.theme.FontChoice
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * 主题音效绑定：全局按键音效选择里本主题要覆盖的字段，全空＝不绑音效。
 * - enabled：按键音开关；
 * - volume：按键音量 0..100；
 * - customSoundPath：非空＝启用自定义音效并用该路径（文件缺失时
 *   反馈层按既有口径播出厂音，不空白、不崩）。
 * 只覆盖写明的字段，其余音效设置不动。
 */
data class ThemeSoundBinding(
    val enabled: Boolean? = null,
    val volume: Int? = null,
    val customSoundPath: String? = null,
    /** 音效集名（对端 boundSoundSet 名字段）；Hime 无音效集注册表时只记名、回用户音效。 */
    val setName: String? = null,
) {
    val isEmpty: Boolean get() =
        enabled == null && volume == null && customSoundPath == null && setName == null

    /** 按字段合并（this 优先；合并后全空返回 null）。 */
    fun mergedWith(other: ThemeSoundBinding?): ThemeSoundBinding? {
        val merged = ThemeSoundBinding(
            enabled = enabled ?: other?.enabled,
            volume = volume ?: other?.volume,
            customSoundPath = customSoundPath ?: other?.customSoundPath,
            setName = setName ?: other?.setName,
        )
        return if (merged.isEmpty) null else merged
    }
}

/**
 * 主题绑定（§3.2-9，皮肤第一批 A 补齐 5 项）：主题包可选携带的
 * 5 个绑定字段，与对端 bound* 五字段一一对应：
 * - font（bindFont／boundFont）：一个字体选择，生效时覆盖全局
 *   8 角色（包里只带一个值，全角色同值）；
 * - fontSet（bindFontSet／boundFontSet）：字体集名，独立于单字体；
 *   生效优先级字体集＞单字体（来源仓 D FontSets.syncThemeBinding：
 *   字体集在时清遗留单字体）；名字解析不到回用户选择，不空白；
 * - iconThemeId（bindIconTheme／boundIconTheme）：图标主题 id
 *   （`icon:<slug>`）或对端名字；空串＝绑“无图标主题”；
 * - layoutId（bindLayout／boundKeyboardLayout）：自创布局 id；
 *   空串＝绑“不用自创布局，走方案默认”；
 * - sound（bindSound 对象／boundSoundSet 名）：音效绑定
 *   （见 [ThemeSoundBinding]）。
 * null＝该项无绑定；isEmpty＝整包无绑定。
 * 分层衔接：绑定只写覆盖层（[ThemeBindingApplier]），不改写用户
 * 全局选择；生效值＝绑定覆盖＞用户选择，切走清覆盖即回用户选择。
 */
data class ThemeBinding(
    val font: FontChoice? = null,
    val fontSet: String? = null,
    val iconThemeId: String? = null,
    val layoutId: String? = null,
    val sound: ThemeSoundBinding? = null,
) {
    val isEmpty: Boolean get() =
        font == null && fontSet == null && iconThemeId == null &&
            layoutId == null && (sound == null || sound.isEmpty)

    /** 按字段合并（this 优先）。 */
    fun mergedWith(other: ThemeBinding): ThemeBinding = ThemeBinding(
        font = font ?: other.font,
        fontSet = fontSet ?: other.fontSet,
        iconThemeId = iconThemeId ?: other.iconThemeId,
        layoutId = layoutId ?: other.layoutId,
        sound = sound?.mergedWith(other.sound) ?: other.sound,
    )
}

/** 主题绑定解析结果：成功带绑定，失败带稳定原因码与诊断细节。 */
sealed class ThemeBindingResult {
    data class Ok(val binding: ThemeBinding) : ThemeBindingResult()
    data class Failed(val reason: String, val detail: String) : ThemeBindingResult()
}

/**
 * 自定义按键音路径只认包内相对路径：绝对路径/穿越段/反斜杠一律拒，
 * 防主题包把任意可读音频文件绑成按键音。
 */
fun isSafeRelativeSoundPath(path: String): Boolean {
    val p = path.trim()
    if (p.isEmpty() || p.length > 256) return false
    if (p.startsWith("/") || p.startsWith("~") || p.contains('\\') || p.contains(':')) {
        return false
    }
    return p.split('/').none { it.isEmpty() || it == "." || it == ".." }
}

object ThemeBindingParser {

    /**
     * 解析包 JSON 里的 5 个可选绑定项。Hime 键（`bindFont`／
     * `bindFontSet`／`bindIconTheme`／`bindLayout`／`bindSound`）与
     * 对端用户主题键（`boundFont`／`boundFontSet`／`boundIconTheme`／
     * `boundKeyboardLayout`／`boundSoundSet`，均为名字符串）同认，
     * 导入对端用户主题绑定不丢；两键同在时 Hime 键优先。
     * 缺失／null＝无绑定；类型错误或音量越界＝整包失败（与
     * backgroundImage 同款诚实报错口径，不静默丢弃写错的绑定）。
     * 字体串走 [FontChoice.parse]（未知串按既有口径落为跟随，
     * 不另立失败码）。
     */
    fun parse(root: JsonObject): ThemeBindingResult {
        val font = when (val v = root["bindFont"] ?: root["boundFont"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) FontChoice.parse(v.content)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_font", "bindFont/boundFont is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_font", "bindFont is not a string",
            )
        }
        val fontSet = when (val v = root["bindFontSet"] ?: root["boundFontSet"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) v.content.trim().take(128).takeIf { it.isNotEmpty() }
                else return ThemeBindingResult.Failed(
                    "invalid_binding_font_set", "bindFontSet/boundFontSet is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_font_set", "bindFontSet/boundFontSet is not a string",
            )
        }
        val iconThemeId = when (val v = root["bindIconTheme"] ?: root["boundIconTheme"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) v.content.take(128)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_icon_theme", "bindIconTheme/boundIconTheme is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_icon_theme", "bindIconTheme is not a string",
            )
        }
        val layoutId = when (val v = root["bindLayout"] ?: root["boundKeyboardLayout"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) v.content.take(128)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_layout", "bindLayout/boundKeyboardLayout is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_layout", "bindLayout is not a string",
            )
        }
        val soundResult = parseSound(root["bindSound"])
        if (soundResult is ThemeBindingResult.Failed) return soundResult
        var sound = (soundResult as ThemeBindingResult.Ok).binding.sound
        when (val v = root["boundSoundSet"]) {
            null, is JsonNull -> Unit
            is JsonPrimitive -> {
                if (!v.isString) return ThemeBindingResult.Failed(
                    "invalid_binding_sound", "boundSoundSet is not a string",
                )
                val setName = v.content.trim().take(128).takeIf { it.isNotEmpty() }
                if (setName != null) {
                    sound = (sound ?: ThemeSoundBinding()).copy(
                        setName = sound?.setName ?: setName,
                    )
                }
            }
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_sound", "boundSoundSet is not a string",
            )
        }
        return ThemeBindingResult.Ok(
            ThemeBinding(font, fontSet, iconThemeId, layoutId, sound),
        )
    }

    private fun parseSound(raw: JsonElement?): ThemeBindingResult {
        when (raw) {
            null, is JsonNull -> return ThemeBindingResult.Ok(ThemeBinding())
            is JsonObject -> {
                val enabled = when (val v = raw["enabled"]) {
                    null, is JsonNull -> null
                    is JsonPrimitive -> v.booleanOrNull
                        ?: return ThemeBindingResult.Failed(
                            "invalid_binding_sound", "sound.enabled is not a boolean",
                        )
                    else -> return ThemeBindingResult.Failed(
                        "invalid_binding_sound", "sound.enabled is not a boolean",
                    )
                }
                val volume = when (val v = raw["volume"]) {
                    null, is JsonNull -> null
                    is JsonPrimitive -> v.intOrNull?.takeIf { it in 0..100 }
                        ?: return ThemeBindingResult.Failed(
                            "invalid_binding_sound", "sound.volume is not an int in 0..100",
                        )
                    else -> return ThemeBindingResult.Failed(
                        "invalid_binding_sound", "sound.volume is not an int in 0..100",
                    )
                }
                val customSoundPath = when (val v = raw["customSoundPath"]) {
                    null, is JsonNull -> null
                    is JsonPrimitive -> when {
                        !v.isString -> return ThemeBindingResult.Failed(
                            "invalid_binding_sound", "sound.customSoundPath is not a string",
                        )
                        v.content.isBlank() -> null
                        isSafeRelativeSoundPath(v.content) -> v.content.trim()
                        else -> return ThemeBindingResult.Failed(
                            "invalid_binding_sound",
                            "sound.customSoundPath is not a pack-relative path",
                        )
                    }
                    else -> return ThemeBindingResult.Failed(
                        "invalid_binding_sound", "sound.customSoundPath is not a string",
                    )
                }
                return ThemeBindingResult.Ok(
                    ThemeBinding(sound = ThemeSoundBinding(enabled, volume, customSoundPath)),
                )
            }
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_sound", "bindSound is not an object",
            )
        }
    }
}

/**
 * 家族绑定：浅／深变体按字段合并，当前深浅的变体优先（单变体取其自身）。
 * m7：此前恒浅色优先，深色模式下深色变体的绑定永不赢（16 套内置包
 * 今天无一含 bind* 键，故潜伏；一旦包带绑定即错）。
 */
fun ThemePackFamily.binding(isDark: Boolean = false): ThemeBinding {
    val lightBinding = light?.binding ?: ThemeBinding()
    val darkBinding = dark?.binding ?: ThemeBinding()
    return if (isDark) darkBinding.mergedWith(lightBinding)
    else lightBinding.mergedWith(darkBinding)
}
