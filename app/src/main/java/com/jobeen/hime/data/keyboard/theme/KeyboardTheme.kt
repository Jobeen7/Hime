package com.jobeen.hime.data.keyboard.theme

import java.util.Locale
import kotlinx.serialization.Serializable

@Serializable
data class KeyboardTheme(
    val id: String,
    val name: String,
    val colors: KeyboardColors.ColorScheme,
) {
    /**
     * 按语言取显示名：内置主题走双语名表（[displayNameFor]），
     * 自定义主题（不在表内）原样取 name。
     */
    fun displayName(locale: Locale = Locale.getDefault()): String =
        displayNameFor(id, locale) ?: name

    companion object {
        const val DEFAULT_ID = "amoled"
        const val LIGHT_DEFAULT_ID = "light"
        const val DARK_DEFAULT_ID = "amoled"

        /**
         * 内置主题显示名（双语名表）：内置主题名是描述性名，按语言取
         * 显示名（英文环境取英文名，其余语言取中文名）；自定义主题名
         * 是用户自定专名，不在表内，显示时原样取 theme.name。风景背景
         * 名同样是描述性名，直译（墨金流纹＝Black Gold · Flowing Lines 等）。
         * 落日已删（2026-12-05），不在表内。
         * 表放此处而不在 KeyboardThemePresets：预设对象初始化调
         * android.graphics.Color，主机单测跑不了；纯字符串表放这里
         * 才能 JVM 单测（见 KeyboardThemeDisplayNameTest）。
         */
        private val DISPLAY_NAMES: Map<String, Pair<String, String>> = mapOf(
            "amoled" to ("暗夜" to "Midnight"),
            "light" to ("素白" to "Plain White"),
            "monet" to ("莫奈色（键盘）" to "Monet (Keyboard)"),
            "native_scenic" to ("风景图片" to "Scenery"),
            "scenery_black_gold" to ("墨金流纹" to "Black Gold · Flowing Lines"),
            "scenery_ink_lotus" to ("水墨荷烟" to "Ink Wash · Lotus Mist"),
            "scenery_moon_sea" to ("月海星澜" to "Moon Sea · Star Ripples"),
            "scenery_cherry_creek" to ("樱溪春影" to "Cherry Creek · Spring Shadows"),
            "scenery_koi_pond" to ("碧池锦鲤" to "Jade Pond · Koi"),
            "scenery_spring_steed" to ("春野白驹" to "Spring Field · White Steed"),
            "scenery_crimson_wall" to ("赤焰长城" to "Crimson Flame · Great Wall"),
            "native_glass" to ("玻璃拟态" to "Glassmorphism"),
            "native_minimal" to ("简约" to "Minimal"),
        )

        /** 按语言取内置主题显示名：英文环境取英文名，其余取中文名；未知 id 返回 null（调用方回落 theme.name）。 */
        fun displayNameFor(id: String, locale: Locale = Locale.getDefault()): String? =
            DISPLAY_NAMES[id]?.let { (zh, en) -> if (locale.language == "en") en else zh }

        /** 内置主题：键盘皮肤页的选择列表（自定义主题另在自定义主题组列出）。 */
        val BUILTINS: List<KeyboardTheme>
            get() = listOf(
                KeyboardThemePresets.Amoled,
                KeyboardThemePresets.Light,
                KeyboardThemePresets.Monet,
            )

        val DEFAULT: KeyboardTheme
            get() = KeyboardThemePresets.Amoled

        /**
         * m20：未知 id 回落 DEFAULT 时记一条诊断（id 本身可记，无隐私
         * 内容）。此前静默回落暗夜，损坏／过期槽位值、未加载的自定义
         * 主题都会悄悄变暗夜，诊断难。
         */
        fun byId(id: String): KeyboardTheme {
            val found = KeyboardThemePresets.ALL.find { it.id == id }
            if (found == null) {
                com.jobeen.hime.skin.diag.DiagLog.w(
                    "theme", "theme_id_unknown_fallback_default",
                    mapOf("id" to id),
                )
            }
            return found ?: DEFAULT
        }
    }
}
