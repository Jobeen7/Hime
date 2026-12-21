package com.jobeen.hime.skin.library

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.pack.ThemeBindingApplier
import com.jobeen.hime.skin.pack.ThemePackStore

/**
 * 皮肤库页颜色模式与开发模式开关（第三组：库页改版＋开发模式）。
 *
 * 颜色模式取值（与另一分流约定的后端接口口径一致）：
 * SYSTEM（跟随系统）/ LIGHT（浅色）/ DARK（深色），持久化在独立
 * 偏好文件 `skin_library`（键 `color_mode`），不复用
 * [KeyboardManager.Theme] 的 mode 键——后者当前被有意锁定为恒跟随
 * 系统（getMode 恒返 SYSTEM 并迁移旧值），本分流不擅自恢复已被
 * 删除的全局主题设置。当前生效范围：① 皮肤库页与开发屏的 Compose
 * 主题（经 ImeTheme 的 themeMode）；② 无 v3 快照时的内置键盘主题
 * （经 KeyboardColors.themeFor：LIGHT/DARK 强制取对应主题 id，
 * SYSTEM 走现行跟随系统路径）；有快照的自定义皮肤仍以快照配色
 * 优先（KeyboardColors.resolve 的快照分支），不受模式影响。
 *
 * 后端分流接管时：若双色板以后落地，自定义皮肤的浅色/深色两套
 * 配色由快照侧按模式选取，本偏好值即为模式源；迁移时必须把
 * 此处已持久化的用户选择带过去，不得静默丢弃。
 */
enum class SkinColorMode(val stored: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    /** 在给定系统深浅下的实际深色与否（纯函数，可单测）。 */
    fun effectiveDark(isSystemDark: Boolean): Boolean = when (this) {
        SYSTEM -> isSystemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun parse(raw: String?): SkinColorMode =
            entries.firstOrNull { it.stored == raw } ?: SYSTEM
    }
}

object SkinLibraryPrefs {
    const val PREFS_NAME = "skin_library"
    private const val KEY_COLOR_MODE = "color_mode"
    /** 生效的内置主题包家族 id（null = 未选包，走内置主题；F09b）。
     * 公开常量：KeyboardWindowView.onConfigChanged 引用它走配色刷新，
     * 切包后已建键盘即时换板。 */
    const val KEY_ACTIVE_PACK_FAMILY = "active_pack_family"
    /** 生效的图标主题 id（null = 未选；F09b 登记，渲染消费是 C25）。
     * 公开常量：KeyboardWindowView.onConfigChanged 的 BL-6 分支引用它
     * （服务侧 skin_library 偏好监听把键变化转发到窗口）。 */
    const val KEY_ACTIVE_ICON_THEME = "active_icon_theme"
    /** 图标主题应用代次：每次应用／清除图标主题 +1。公开常量：
     * KeyboardWindowView.onConfigChanged 引用它走 force 刷新——
     * 编辑器自建主题、绑定应用等不写 KEY_ACTIVE_ICON_THEME 的
     * 路径靠它通知已建键盘重读工具栏覆盖，否则换了不生效。 */
    const val KEY_ICON_THEME_REVISION = "icon_theme_revision"

    fun getColorMode(context: Context): SkinColorMode {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_COLOR_MODE, null)
        return SkinColorMode.parse(raw)
    }

    fun setColorMode(context: Context, mode: SkinColorMode) {
        setColorModeRaw(context, mode)
        // 整链同步 App 界面深浅（主页太阳/月亮、皮肤页三段共用此入口）。
        com.jobeen.hime.ui.theme.AppAppearanceState.setModeFromSkin(context, mode)
    }

    /** 只写皮肤侧（App 侧同步调用，防递归）。 */
    fun setColorModeRaw(context: Context, mode: SkinColorMode) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_COLOR_MODE, mode.stored)
        }
    }

    /** 生效的内置主题包家族（null = 未选包）。 */
    fun getActivePackFamily(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_PACK_FAMILY, null)?.takeIf { it.isNotBlank() }

    /**
     * 设生效的内置主题包家族。S14 setter 去重：与当前值相同（含同为
     * null）时不写盘——激活主题 id 常驻内存，写盘只在切换时发生。
     * 值真正变化后走 [ThemeBindingApplier.onThemeSwitch]：切到带绑定
     * 的主题时应用绑定，换回时恢复用户全局选择（§3.2-9）；去重命
     * 中的同值调用不触发绑定应用。
     */
    fun setActivePackFamily(context: Context, familyId: String?) {
        val normalized = familyId?.takeIf { it.isNotBlank() }
        if (getActivePackFamily(context) == normalized) {
            // 同家族重选也重同步绑定（三修）：覆盖层丢失/与家族
            // 脱节时重选同一皮肤即可自愈，不再被去重早返挡住。
            // 覆盖层与家族一致时重同步为无操作，不写盘。
            val isDark = com.jobeen.hime.skin.runtime.SkinColorMode.isDark(context)
            ThemeBindingApplier.resyncCurrentBinding(
                context,
                bindingOf = { id ->
                    ThemePackStore.bindingForFamily(context, id, isDark)
                },
                iconPackOf = { id -> ThemePackStore.iconPackFor(context, id) },
                clearManualIcon = true,
            )
            return
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (normalized == null) remove(KEY_ACTIVE_PACK_FAMILY)
            else putString(KEY_ACTIVE_PACK_FAMILY, normalized)
        }
        // m7：切主题时把当前深浅传给绑定——深色模式下深色变体的绑定赢。
        val isDark = com.jobeen.hime.skin.runtime.SkinColorMode.isDark(context)
        ThemeBindingApplier.onThemeSwitch(
            context, normalized,
            bindingOf = { id -> ThemePackStore.bindingForFamily(context, id, isDark) },
            iconPackOf = { id -> ThemePackStore.iconPackFor(context, id) },
        )
        // M-Y1：绑定切换后装／卸主题按键音（无音家族切走时卸载旧音）。
        ThemeBindingApplier.installThemeKeySounds(context, normalized)
        // M-R8：包家族真切换时图片缓存世代失效（上方的未变早返守门
        // 保证同值调用不触发；主题 id 切换由 setThemeId 侧失效）。
        SkinImageStore.invalidate()
    }

    /** 生效的图标主题（null = 未选）。 */
    fun getActiveIconTheme(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ACTIVE_ICON_THEME, null)?.takeIf { it.isNotBlank() }

    /**
     * 生效图标主题 id：显式自选立即生效；跟随皮肤模式优先绑定，
     * 无绑定回用户选择。与 IconThemeManager 的按名加载保持一致。
     */
    fun getEffectiveIconTheme(context: Context): String? {
        com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
            .healBlankIconOverride(context)
        if (com.jobeen.hime.skin.icon.IconThemeStore.hasManualSelection(context)) {
            return getActiveIconTheme(context)
        }
        return com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
            .iconThemeId(context)?.takeIf { it.isNotBlank() }
            ?: getActiveIconTheme(context)
    }

    fun setActiveIconTheme(context: Context, iconThemeId: String?) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (iconThemeId.isNullOrBlank()) remove(KEY_ACTIVE_ICON_THEME)
            else putString(KEY_ACTIVE_ICON_THEME, iconThemeId)
        }
    }

    /** 图标主题应用代次（未应用过为 0）。 */
    fun getIconThemeRevision(context: Context): Int =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ICON_THEME_REVISION, 0)

    /** 应用／清除图标主题后 +1，通知已建键盘重读覆盖映射。 */
    fun bumpIconThemeRevision(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit { putInt(KEY_ICON_THEME_REVISION, prefs.getInt(KEY_ICON_THEME_REVISION, 0) + 1) }
    }

    /** 用户图标倍率偏好键（与对端 iconScalePercent 同名，百分比）。 */
    const val KEY_ICON_SCALE_PERCENT = "iconScalePercent"

    /** 用户图标倍率（70–160，缺省/非法 100；取用时双 clamp 再夹）。 */
    fun getIconScalePercent(context: Context): Int {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ICON_SCALE_PERCENT, 100)
        return if (raw > 0) raw.coerceIn(70, 160) else 100
    }

    /** 写用户图标倍率并 bump 代次，通知已建键盘按新倍率重读图标。 */
    fun setIconScalePercent(context: Context, percent: Int) {
        val value = percent.coerceIn(70, 160)
        if (getIconScalePercent(context) == value) return
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putInt(KEY_ICON_SCALE_PERCENT, value)
        }
        bumpIconThemeRevision(context)
    }
}
