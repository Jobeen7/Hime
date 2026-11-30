// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import android.content.Context
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.skin.model.SkinSnapshot

/**
 * 皮肤渲染上下文（施工方案 §2.3 第 1 条）：
 * 把「取色/取图/取字体」从全局配色单例里抽出来的接口。
 *
 * - 真机侧 [LiveSkinRenderContext] 内部仍调 Hime 现有配色解析
 *   （[KeyboardColors.resolve]），真机行为零变化；
 * - 编辑器侧 [DraftSkinRenderContext] 按「草稿配色 → 快照回退 →
 *   内置表」自己解析，缓存 key = `skinId + revision + schemeId`，
 *   永不触碰全局配色单例。
 *
 * 预览与真机共用同一份键绘制代码时，双方都只经本接口取色：
 * 预览临时切全局单例的做法是被禁的（曾导致整块预览空白——
 * 切换时清缓存与键的惰性缓存代际错乱），此处不留那种写法。
 */
interface SkinRenderContext {
    /** 取角色键的颜色；未解析返回 null（调用方兜底，不在此处给黑）。 */
    fun color(key: String): Int?

    /** 取角色键的颜色，未解析时用 [fallback]。 */
    fun colorOr(key: String, fallback: Int): Int = color(key) ?: fallback

    /** 取角色键的背景图资产逻辑 id；null = 无背景图，走纯色。 */
    fun backgroundImageAsset(key: String): String?

    /** 字体族名；null = 系统默认字体。 */
    fun typefaceFamily(): String?
}

/**
 * 真机渲染上下文：只包一层现有解析，不改任何行为。
 * [scheme] 即 [KeyboardColors.resolve] 的返回值原样；取色经
 * [SkinColorRoles.schemeToRoleMap] 的同一张角色表，与草稿侧同源。
 */
class LiveSkinRenderContext(
    private val context: Context,
) : SkinRenderContext {
    /** 与旧调用点完全一致的解析入口（供 KeyboardWindowView 直接取方案）。 */
    fun scheme(): KeyboardColors.ColorScheme = schemeValue

    private val schemeValue: KeyboardColors.ColorScheme by lazy { KeyboardColors.resolve(context) }
    private val roleMap: Map<String, String> by lazy { SkinColorRoles.schemeToRoleMap(schemeValue) }
    private val resolver: SkinColorResolver by lazy { SkinColorResolver(roleMap) }

    override fun color(key: String): Int? = resolver.resolve(key)

    override fun backgroundImageAsset(key: String): String? =
        if (key == SkinColorRoles.BACK || key == SkinColorRoles.KEYBOARD_BACK) {
            schemeValue.backgroundImageAsset
        } else {
            null
        }

    override fun typefaceFamily(): String? = null
}

/**
 * 草稿渲染上下文：只读草稿快照的样式，不碰全局单例。
 * 每换一次草稿代次就换一个新实例（旧实例的缓存随之丢弃，
 * 不存在「旧配色残留」）；[revision] 混入缓存 key 的一部分。
 */
class DraftSkinRenderContext(
    private val snapshot: SkinSnapshot,
    /** 当前编辑的配色槽：`light` 或 `dark`。 */
    val schemeId: String,
    /** 草稿代次：每次改动 +1。 */
    val revision: Long,
) : SkinRenderContext {
    private val isDark: Boolean = schemeId == "dark"
    private val colors: Map<String, String> =
        if (isDark) snapshot.style.darkColors else snapshot.style.colors
    // 注意：不以另一配色槽作回退——跨配色借色是已知的取色事故根因
    // （缺失的键被别的配色顶替，底板与文字色错位）。缺失只沿内置
    // 回退表走，走到头仍缺失即未解析，由调用方兜底。
    private val resolver: SkinColorResolver = SkinColorResolver(colors)

    /** 缓存 key：皮肤 + 代次 + 配色槽（与真机缓存永不串味）。 */
    val cacheKey: String = "${snapshot.skinId}:$revision:$schemeId"

    override fun color(key: String): Int? = resolver.resolve(key)

    override fun backgroundImageAsset(key: String): String? =
        if (key == SkinColorRoles.BACK || key == SkinColorRoles.KEYBOARD_BACK) {
            snapshot.style.backgroundImage
        } else {
            null
        }

    override fun typefaceFamily(): String? = snapshot.style.typography.family

    /** 自证用：当前槽的角色键数（预览顶栏显示，空配色一眼可见）。 */
    fun colorCount(): Int = colors.size
}
