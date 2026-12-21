// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.theme

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.edit
import com.jobeen.hime.R

/**
 * 桌面启动器图标（logo pack v2，2026-11-28）。
 *
 * 42 个变体（月／风／翔 x 14 色）各一个 activity-alias
 * （`.ui.IconAlias_<slug>`），默认只启用风青（feng_tile_cyan），
 * 其余禁用；Flare 式单选：切换时禁用全部别名（含历史保留的
 * `.ui.LauncherAlias`）再启用所选一个，保证桌面上永远只有一个
 * Hime 入口。偏好文件 `appearance_settings`，键 `app.launcher_icon`
 * 存 slug，缺省／未知值回落风青。
 */
object LauncherIcon {
    const val DEFAULT_SLUG = "feng_tile_cyan"
    const val PREFS_NAME = "appearance_settings"
    private const val KEY_ICON = "app.launcher_icon"
    /** M-U6：用户在外观页显式选过桌面图标（显式选择获胜，不被主题应用／清除覆写）。 */
    private const val KEY_ICON_EXPLICIT = "app.launcher_icon_explicit"

    /** 42 个 slug，按 logo pack 顺序（与 manifest 一致）。 */
    val SLUGS: List<String> = listOf(
        "yue_wbg_teal",
        "yue_wbg_blue",
        "yue_wbg_ruby",
        "yue_wbg_orange",
        "yue_tile_black",
        "yue_tile_blue",
        "yue_tile_cyan",
        "yue_tile_lightblue",
        "yue_tile_orange",
        "yue_tile_red",
        "yue_tile_violet",
        "yue_tile_white",
        "yue_tile_yellow",
        "yue_tile_mint",
        "feng_wbg_teal",
        "feng_wbg_blue",
        "feng_wbg_ruby",
        "feng_wbg_orange",
        "feng_tile_black",
        "feng_tile_blue",
        "feng_tile_cyan",
        "feng_tile_lightblue",
        "feng_tile_orange",
        "feng_tile_red",
        "feng_tile_violet",
        "feng_tile_white",
        "feng_tile_yellow",
        "feng_tile_mint",
        "xiang_wbg_teal",
        "xiang_wbg_blue",
        "xiang_wbg_ruby",
        "xiang_wbg_orange",
        "xiang_tile_black",
        "xiang_tile_blue",
        "xiang_tile_cyan",
        "xiang_tile_lightblue",
        "xiang_tile_orange",
        "xiang_tile_red",
        "xiang_tile_violet",
        "xiang_tile_white",
        "xiang_tile_yellow",
        "xiang_tile_mint",
    )

    /** slug → 中文名 string 资源 id（静态引用，shrinker 无条件保留）。 */
    internal val NAME_RES_IDS: Map<String, Int> = mapOf(
        "yue_wbg_teal" to R.string.hime_icon_yue_wbg_teal,
        "yue_wbg_blue" to R.string.hime_icon_yue_wbg_blue,
        "yue_wbg_ruby" to R.string.hime_icon_yue_wbg_ruby,
        "yue_wbg_orange" to R.string.hime_icon_yue_wbg_orange,
        "yue_tile_black" to R.string.hime_icon_yue_tile_black,
        "yue_tile_blue" to R.string.hime_icon_yue_tile_blue,
        "yue_tile_cyan" to R.string.hime_icon_yue_tile_cyan,
        "yue_tile_lightblue" to R.string.hime_icon_yue_tile_lightblue,
        "yue_tile_orange" to R.string.hime_icon_yue_tile_orange,
        "yue_tile_red" to R.string.hime_icon_yue_tile_red,
        "yue_tile_violet" to R.string.hime_icon_yue_tile_violet,
        "yue_tile_white" to R.string.hime_icon_yue_tile_white,
        "yue_tile_yellow" to R.string.hime_icon_yue_tile_yellow,
        "yue_tile_mint" to R.string.hime_icon_yue_tile_mint,
        "feng_wbg_teal" to R.string.hime_icon_feng_wbg_teal,
        "feng_wbg_blue" to R.string.hime_icon_feng_wbg_blue,
        "feng_wbg_ruby" to R.string.hime_icon_feng_wbg_ruby,
        "feng_wbg_orange" to R.string.hime_icon_feng_wbg_orange,
        "feng_tile_black" to R.string.hime_icon_feng_tile_black,
        "feng_tile_blue" to R.string.hime_icon_feng_tile_blue,
        "feng_tile_cyan" to R.string.hime_icon_feng_tile_cyan,
        "feng_tile_lightblue" to R.string.hime_icon_feng_tile_lightblue,
        "feng_tile_orange" to R.string.hime_icon_feng_tile_orange,
        "feng_tile_red" to R.string.hime_icon_feng_tile_red,
        "feng_tile_violet" to R.string.hime_icon_feng_tile_violet,
        "feng_tile_white" to R.string.hime_icon_feng_tile_white,
        "feng_tile_yellow" to R.string.hime_icon_feng_tile_yellow,
        "feng_tile_mint" to R.string.hime_icon_feng_tile_mint,
        "xiang_wbg_teal" to R.string.hime_icon_xiang_wbg_teal,
        "xiang_wbg_blue" to R.string.hime_icon_xiang_wbg_blue,
        "xiang_wbg_ruby" to R.string.hime_icon_xiang_wbg_ruby,
        "xiang_wbg_orange" to R.string.hime_icon_xiang_wbg_orange,
        "xiang_tile_black" to R.string.hime_icon_xiang_tile_black,
        "xiang_tile_blue" to R.string.hime_icon_xiang_tile_blue,
        "xiang_tile_cyan" to R.string.hime_icon_xiang_tile_cyan,
        "xiang_tile_lightblue" to R.string.hime_icon_xiang_tile_lightblue,
        "xiang_tile_orange" to R.string.hime_icon_xiang_tile_orange,
        "xiang_tile_red" to R.string.hime_icon_xiang_tile_red,
        "xiang_tile_violet" to R.string.hime_icon_xiang_tile_violet,
        "xiang_tile_white" to R.string.hime_icon_xiang_tile_white,
        "xiang_tile_yellow" to R.string.hime_icon_xiang_tile_yellow,
        "xiang_tile_mint" to R.string.hime_icon_xiang_tile_mint,
    )

    /** 历史保留别名（禁用态；图标同默认）。 */
    const val LEGACY_ALIAS = ".ui.LauncherAlias"

    /** 全部桌面入口别名（含历史保留别名），供单选切换枚举。 */
    val ALL_COMPONENTS: List<String> by lazy { SLUGS.map { aliasName(it) } + LEGACY_ALIAS }

    fun aliasName(slug: String): String = ".ui.IconAlias_$slug"

    fun parse(raw: String?): String = if (raw != null && raw in SLUGS) raw else DEFAULT_SLUG

    fun getSelected(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return parse(prefs.getString(KEY_ICON, null))
    }

    /** M-U6：当前桌面图标是否用户在外观页的显式选择（缺省 false：老版本无此键）。 */
    fun isExplicit(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_ICON_EXPLICIT, false)

    /**
     * 切换图标：exactly-one 启用所选 alias，其余禁用（含历史保留别名），
     * 并落偏好。先落偏好再切换，保证状态与桌面一致。
     * M-U6：`explicit` 记本次切换是否用户在外观页的显式选择；
     * 主题应用／清除的切换一律 explicit=false。
     */
    fun setSelected(context: Context, slug: String, explicit: Boolean = false) {
        val chosen = parse(slug)
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(KEY_ICON, chosen)
            putBoolean(KEY_ICON_EXPLICIT, explicit)
        }
        val pm = context.packageManager
        // debug 构建的 applicationId 带 .debug 后缀：ComponentName 的包名要用
        // applicationId（context.packageName），类名仍是清单里按 namespace
        // （com.jobeen.hime）声明的 .ui.IconAlias_*。原来两段都拼 packageName，
        // debug 下变成 com.jobeen.hime.debug.ui.IconAlias_*（类不存在）→ 抛
        // IllegalArgumentException，菜单「重置应用图标」直接崩。
        val pkg = context.packageName
        val classBase = pkg.removeSuffix(".debug")
        for (alias in ALL_COMPONENTS) {
            val state = if (alias == aliasName(chosen)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(
                ComponentName(pkg, classBase + alias),
                state,
                PackageManager.DONT_KILL_APP,
            )
        }
    }

    /** 当前中文名（静态引用 NAME_RES_IDS，缺省回风青）。
     * 静态引用 R.string.hime_icon_<slug>，shrinker 对 R 引用无条件保留，
     * 42 个中文名不靠 res/values/keep.xml 也不会被 isShrinkResources 剥掉。 */
    fun displayName(context: Context, slug: String = getSelected(context)): String {
        val key = parse(slug)
        val id = NAME_RES_IDS[key] ?: return key
        return context.resources.getString(id)
    }

    /** 图标图资源名（纯函数）：ic_<slug>，未知 slug 回落默认。 */
    fun iconResName(slug: String): String = "ic_" + parse(slug)

    /**
     * 图标图资源 id（与 displayName 同款写法：mipmap/ic_<slug>，
     * 查不到回落默认图；两者皆无时返回 0）。
     * 同为动态 getIdentifier，无静态引用，42 个图标图只靠
     * res/values/keep.xml 免于被 isShrinkResources 剥掉。
     */
    fun iconRes(context: Context, slug: String = getSelected(context)): Int {
        val res = context.resources
        val id = res.getIdentifier(iconResName(slug), "mipmap", context.packageName)
        if (id != 0) return id
        return res.getIdentifier(iconResName(DEFAULT_SLUG), "mipmap", context.packageName)
    }
}
