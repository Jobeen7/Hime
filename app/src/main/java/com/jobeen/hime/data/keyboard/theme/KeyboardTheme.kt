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
         * 名同样是描述性名，直译（云汐·软屿＝Cloud Tide · Soft Isle 等）。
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
            "scenery_yunxi_ruanyu" to ("云汐·软屿" to "Cloud Tide · Soft Isle"),
            "scenery_morong_gediao" to ("墨绒·格调" to "Ink Velvet · Style"),
            "scenery_shenkong_taiying" to ("深空·钛影" to "Deep Space · Titanium Shade"),
            "scenery_zhuyue_qingyou" to ("竹月·青釉" to "Bamboo Moon · Celadon Glaze"),
            "scenery_jiyin_rouguang" to ("霁银·柔光" to "Clearing Silver · Soft Light"),
            "scenery_float_generic" to ("通用" to "Generic"),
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

        fun byId(id: String) = KeyboardThemePresets.ALL.find { it.id == id } ?: DEFAULT
    }
}
