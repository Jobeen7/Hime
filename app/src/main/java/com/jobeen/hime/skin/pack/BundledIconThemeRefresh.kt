// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import android.content.Context
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.data.keyboard.theme.BoundThemeOverrides
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.IconThemeStore
import com.jobeen.hime.skin.icon.bundledCopyNeedsRefresh
import com.jobeen.hime.skin.library.SkinLibraryPrefs

/**
 * 已激活/绑定图标主题的旧落盘副本升级对齐（2026-12-14 再核查）：
 * 补槽只改随包 asset，渲染侧只读落盘副本，已激活套确认钮又
 * 禁用重应用——升级前激活的那套会永远缺槽回落内置图，绑定
 * 副本同理（同家族切换去重早返，不重应用）。
 *
 * 启动时对用户所选包 id 与绑定覆盖包 id 各做一次哈希比对：
 * 副本缺失则按 asset 补落盘；副本是未编辑过的旧随包版则
 * 刷新为 asset 全文；用户编辑过的副本永不覆盖（判定见
 * [bundledCopyNeedsRefresh]）。绑定覆盖名是旧 slug 时一并
 * 自愈为真实主题名。任一副本变化即丢缓存并 bump 代次，
 * 已建键盘重读覆盖。单套失败只记日志，不堵启动。
 */
object BundledIconThemeRefresh {

    /** 返回实际刷新/补落盘的副本数。 */
    fun refreshBundledCopies(context: Context): Int {
        // 空串图标覆盖启动自愈（三修 H1）。
        val healed = BoundThemeOverrides.healBlankIconOverride(context)
        val ids = listOfNotNull(
            SkinLibraryPrefs.getActiveIconTheme(context),
            BoundThemeOverrides.iconThemeId(context)?.takeIf { it.isNotBlank() },
        ).distinct()
        var changed = 0
        for (id in ids) {
            val refreshed = runCatching { refreshOne(context, id) }
                .onFailure { e ->
                    DiagLog.w(
                        "icon-theme", "bundled_copy_refresh_failed",
                        mapOf("id" to id, "error" to e.javaClass.simpleName),
                    )
                }
                .getOrDefault(false)
            if (refreshed) changed++
        }
        // 绑定名自愈与副本刷新同路：覆盖名与真实主题名不一致
        // 时按 id 对应 asset 名改写（旧 slug 名按名加载不到文件）。
        val boundId = BoundThemeOverrides.iconThemeId(context)
            ?.takeIf { it.isNotBlank() }
        if (boundId != null) {
            runCatching {
                val full = bundledThemeOf(context, boundId)
                if (full != null &&
                    BoundThemeOverrides.iconThemeName(context) != full.name
                ) {
                    BoundThemeOverrides.setIconThemeName(context, full.name)
                    changed++
                }
            }.onFailure { e ->
                DiagLog.w(
                    "icon-theme", "bound_name_heal_failed",
                    mapOf("id" to boundId, "error" to e.javaClass.simpleName),
                )
            }
        }
        // 无变化也丢缓存允许重试加载（三修）：首帧瞬时失败不再
        // 粘住；代次只在真变化/自愈时 bump，避免无谓重建。
        IconThemeManager.invalidate()
        if (changed > 0 || healed) {
            SkinLibraryPrefs.bumpIconThemeRevision(context)
        }
        return changed
    }

    private fun refreshOne(context: Context, iconThemeId: String): Boolean {
        val full = bundledThemeOf(context, iconThemeId) ?: return false
        val stored = runCatching { IconThemeStore.load(context, full.name) }
            .getOrNull()
        if (stored == null) {
            // 选中/绑定指向随包套但副本不在盘上：补落盘，
            // 不让生效主题静默回落默认。
            IconThemeStore.save(context, full)
            IconThemeStore.recordBundledHash(context, full)
            return true
        }
        val needs = bundledCopyNeedsRefresh(
            stored = stored,
            bundled = full,
            storedHash = IconThemeStore.canonicalHash(stored),
            bundledHash = IconThemeStore.canonicalHash(full),
            recordedHash = IconThemeStore.recordedBundledHash(context, full.name),
        )
        if (!needs) return false
        IconThemeStore.save(context, full)
        IconThemeStore.recordBundledHash(context, full)
        DiagLog.i(
            "icon-theme", "bundled_copy_refreshed",
            mapOf("id" to iconThemeId),
        )
        return true
    }

    /** 按包 id（icon:<slug>）或 slug 直读随包 asset 全文，不依赖元数据已加载。 */
    private fun bundledThemeOf(
        context: Context,
        iconThemeId: String,
    ): com.jobeen.hime.skin.icon.HimeIconTheme? {
        val entry = ThemePackStore.BUNDLED_ICON_THEMES.firstOrNull { (_, id) ->
            id == iconThemeId || id.removePrefix("icon:") == iconThemeId
        } ?: return null
        val bytes = runCatching {
            context.assets.open(
                "${ThemePackStore.ICON_THEME_ASSET_DIR}/${entry.first}",
            ).use { it.readBytes() }
        }.getOrNull() ?: return null
        return IconThemeParser.parseFullTheme(bytes)
    }
}
