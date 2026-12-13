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
) {
    val isEmpty: Boolean get() = enabled == null && volume == null && customSoundPath == null

    /** 按字段合并（this 优先；合并后全空返回 null）。 */
    fun mergedWith(other: ThemeSoundBinding?): ThemeSoundBinding? {
        val merged = ThemeSoundBinding(
            enabled = enabled ?: other?.enabled,
            volume = volume ?: other?.volume,
            customSoundPath = customSoundPath ?: other?.customSoundPath,
        )
        return if (merged.isEmpty) null else merged
    }
}

/**
 * 主题绑定（§3.2-9）：主题包可选携带的 4 个绑定字段。
 * - font：一个字体选择，应用时写给全局 8 角色（字体是全局 8 角色，
 *   包里只带一个值，全角色同值）；
 * - iconThemeId：图标主题 id（`icon:<slug>`）；空串＝绑“无图标主题”；
 * - layoutId：自创布局 id；空串＝绑“不用自创布局，走方案默认”；
 * - sound：音效绑定（见 [ThemeSoundBinding]）。
 * null＝该项无绑定；isEmpty＝整包无绑定。
 * 分层衔接：绑定只在切主题时写用户全局选择（[ThemeBindingApplier]），
 * 不动“皮肤值＞用户全局＞系统默认”的解析分层本身；换回时恢复切前
 * 保存的用户全局选择。
 */
data class ThemeBinding(
    val font: FontChoice? = null,
    val iconThemeId: String? = null,
    val layoutId: String? = null,
    val sound: ThemeSoundBinding? = null,
) {
    val isEmpty: Boolean get() =
        font == null && iconThemeId == null && layoutId == null &&
            (sound == null || sound.isEmpty)

    /** 按字段合并（this 优先）。 */
    fun mergedWith(other: ThemeBinding): ThemeBinding = ThemeBinding(
        font = font ?: other.font,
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
     * 解析包 JSON 里的 4 个可选绑定键（`bindFont`／`bindIconTheme`／
     * `bindLayout`／`bindSound`）。缺失／null＝无绑定；类型错误或
     * 音量越界＝整包失败（与 backgroundImage 同款诚实报错口径，
     * 不静默丢弃写错的绑定）。字体串走 [FontChoice.parse]（未知串
     * 按既有口径落为跟随，不另立失败码）。
     */
    fun parse(root: JsonObject): ThemeBindingResult {
        val font = when (val v = root["bindFont"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) FontChoice.parse(v.content)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_font", "bindFont is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_font", "bindFont is not a string",
            )
        }
        val iconThemeId = when (val v = root["bindIconTheme"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) v.content.take(128)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_icon_theme", "bindIconTheme is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_icon_theme", "bindIconTheme is not a string",
            )
        }
        val layoutId = when (val v = root["bindLayout"]) {
            null, is JsonNull -> null
            is JsonPrimitive ->
                if (v.isString) v.content.take(128)
                else return ThemeBindingResult.Failed(
                    "invalid_binding_layout", "bindLayout is not a string",
                )
            else -> return ThemeBindingResult.Failed(
                "invalid_binding_layout", "bindLayout is not a string",
            )
        }
        val soundResult = parseSound(root["bindSound"])
        if (soundResult is ThemeBindingResult.Failed) return soundResult
        val sound = (soundResult as ThemeBindingResult.Ok).binding.sound
        return ThemeBindingResult.Ok(ThemeBinding(font, iconThemeId, layoutId, sound))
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
