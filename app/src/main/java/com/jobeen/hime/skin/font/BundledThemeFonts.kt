// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.font

import android.content.Context
import android.graphics.Typeface
import com.jobeen.hime.skin.diag.DiagLog

/**
 * 内置主题字体（C7）：随包发行的 `assets/skin/bundled/fonts/` 下 4 套
 * 主题定制字体（与 `bundled-icon-font.otf` 同目录、同口径）。
 *
 * 登记清单（id → 盘上文件名；id 全小写，查找大小写不敏感）：
 * - fengchuihe → Fengchuihe.ttf
 * - xiaohonghua → Xiaohonghua.ttf
 * - zhijianshenghua → Zhijianshenghua.ttf
 * - zuimoren → Zuimoren.ttf
 *
 * 登记名与盘上文件名逐字一致（BL-1 守门测试钉死）。仓库口径是
 * 第三方输入法产品名一律不许存在（#277 红评；Lee 2026-10-26 已把
 * 该产品名列入清理范围）；`RimeKnowledgeAssetsTest.BANNED_NAMES`
 * 只是 rime-knowledge 资产文件的守门表（27 名），不是仓库产品名
 * 规则，未收录不等于豁免。本清单与 #288 清理（提交 a9a67448）
 * 的改名结果一致：4 个 TTF 已改名中性名且 name 表已脱敏。
 * #288 清理分支未进 staging，合入本 PR 后 #288 对应部分冗余，
 * 由主账号处理。
 *
 * 字体文件本身由资产批落盘；本文件只登记与加载。加载失败 → null
 * + 一次性 WARN（只记字体 id 与异常类名），调用方回落默认字体。
 * 主题绑定用 [com.jobeen.hime.data.keyboard.theme.FontChoice.Bundled]
 * 引用 id（`bundled:<id>`），应用／恢复走 #260 的
 * [com.jobeen.hime.skin.pack.ThemeBindingApplier]，不另立机制。
 * 本文件除 [typeface] 外均为纯函数，可 JVM 单测；字体文件有效性
 * 由交付时的 APK 内核对与真机验证。
 */
object BundledThemeFonts {

    /** 内置主题字体在 assets 内的目录。 */
    const val ASSET_DIR = "skin/bundled/fonts"

    /** 内置主题字体登记清单：id → 文件名（与盘上文件名逐字一致，见头注）。 */
    val FONTS: Map<String, String> = mapOf(
        "fengchuihe" to "Fengchuihe.ttf",
        "xiaohonghua" to "Xiaohonghua.ttf",
        "zhijianshenghua" to "Zhijianshenghua.ttf",
        "zuimoren" to "Zuimoren.ttf",
    )

    /** id 是否在登记清单内（大小写不敏感）。 */
    fun isKnown(fontId: String): Boolean =
        FONTS.containsKey(fontId.trim().lowercase())

    /** id → assets 内完整路径；未知 id 返回 null（调用方回落默认字体）。 */
    fun assetPathFor(fontId: String): String? {
        val fileName = FONTS[fontId.trim().lowercase()] ?: return null
        return "$ASSET_DIR/$fileName"
    }

    /** 展示名：文件名去扩展名；未知 id 原样返回（解析期已只放行已知 id）。 */
    fun displayName(fontId: String): String =
        FONTS[fontId.trim().lowercase()]?.removeSuffix(".ttf") ?: fontId

    private val cachedTypefaces = LinkedHashMap<String, Typeface>()
    private val loggedFailedIds = mutableSetOf<String>()

    /**
     * 内置主题字体 Typeface（按 assets 路径缓存；加载失败返回 null
     * 并按 id 记一次性日志）。
     */
    fun typeface(context: Context, fontId: String): Typeface? {
        val assetPath = assetPathFor(fontId) ?: return null
        synchronized(cachedTypefaces) {
            cachedTypefaces[assetPath]?.let { return it }
            val loaded = runCatching {
                Typeface.createFromAsset(context.assets, assetPath)
            }.getOrElse {
                if (loggedFailedIds.add(fontId.trim().lowercase())) {
                    DiagLog.w(
                        "font", "bundled_theme_font_failed",
                        mapOf(
                            "fontId" to fontId.trim().lowercase(),
                            "error" to it.javaClass.simpleName,
                        ),
                    )
                }
                null
            }
            if (loaded != null) cachedTypefaces[assetPath] = loaded
            return loaded
        }
    }
}
