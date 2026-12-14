// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.pack.IconThemeRegistry
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject

/**
 * B3 键图标解析（外观全接批）：键动作＋状态 → 活动图标主题的 Drawable。
 *
 * 链路：[KeyIconSlotMap.slotFor] 取槽位 → 图标值取图口
 * （[com.jobeen.hime.skin.pack.IconThemeRegistry.svgFor]，按需解析并缓存
 * 单套主题）→ [KeyIconLoader] 解码成 Drawable。任一步无结果返回
 * null，调用方（KeyView／BaseKeyboard 键路径）回落现有文字／icon
 * 逻辑，绝不留空白键。
 *
 * 图标值来源（生产）：活动图标主题 id 取自
 * [SkinLibraryPrefs.getActiveIconTheme]，只认随包发行的内置图标主题
 * （[ThemePackStore.BUNDLED_ICON_THEMES] 清单）；未选主题／主题不
 * 在清单里／资产读失败时解析器恒返回 null（不读盘、不抛错）。
 * 主题 JSON 顶层的 `key_icon_scale`／`space_icon_scale` 在此读出
 * 经 [IconScales] 传入加载器（B2 勘误：两字段不在 HimeIconTheme 里）。
 *
 * 可测性：解析决策是纯函数（槽位→值→加载），JVM 单测经假值源与
 * 假渲染器覆盖；[forActiveTheme] 的资产 IO 只在真机／CI 编译覆盖。
 */
class KeyIconResolver(
    private val iconValueForSlot: (String) -> String?,
    private val loader: KeyIconLoader,
    private val scales: IconScales = IconScales(),
) {

    /**
     * 取键的主题图标；无图标返回 null（调用方回落）。
     *
     * @param tintColor tint=1 图标的着色（键文字色）；null = 不着色。
     * @param baseWidthPx baseHeightPx 键的基准像素尺寸（0 = 用原图尺寸）。
     */
    fun drawableFor(
        action: KeyboardAction,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: KeyIconSlotMap.CapsIconState = KeyIconSlotMap.CapsIconState.NONE,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): Drawable? {
        val slot = KeyIconSlotMap.slotFor(action, editorAction, capsState) ?: return null
        return drawableForSlot(slot, tintColor, baseWidthPx, baseHeightPx)
    }

    /** 按槽位名直取图标（布局 `iconSlot` 显式指定）；无图返回 null。 */
    fun drawableForSlot(
        slot: String,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): Drawable? {
        val value = runCatching { iconValueForSlot(slot) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            loader.load(
                value,
                slot,
                KeyIconLoadOptions(
                    tintColor = tintColor,
                    scales = scales,
                    baseWidthPx = baseWidthPx,
                    baseHeightPx = baseHeightPx,
                ),
            )
        }.getOrNull()
    }

    /**
     * 键级取图：布局显式槽位（[com.jobeen.hime.input.keyboard.key.KeyDef.skinIconSlot]）
     * 优先，显式槽无图时回落动作映射，再无图返回 null（调用方回落文字）。
     */
    fun drawableForKey(
        def: com.jobeen.hime.input.keyboard.key.KeyDef,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: KeyIconSlotMap.CapsIconState = KeyIconSlotMap.CapsIconState.NONE,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): Drawable? {
        // 出厂字形锁定键（数字底行符号／回车）不取主题图。
        if (def.factoryGlyphOnly) return null
        def.skinIconSlot?.takeIf { it.isNotBlank() }?.let { slot ->
            drawableForSlot(slot, tintColor, baseWidthPx, baseHeightPx)?.let { return it }
        }
        val action = def.behaviors.firstNotNullOfOrNull { behavior ->
            (behavior as? com.jobeen.hime.input.keyboard.key.KeyDef.Behavior.Press)?.action
        } ?: return null
        return drawableFor(action, editorAction, capsState, tintColor, baseWidthPx, baseHeightPx)
    }

    companion object {
        private val json = JsonUtil.lenient

        /**
         * 主题 JSON 顶层缩放字段（纯函数，可 JVM 单测）：缺失／非数值
         * 时按缺省 1.0 计；钳制与非法回落由 [IconScales.scaleForSlot] 管。
         */
        fun scalesFromThemeBytes(bytes: ByteArray): IconScales {
            val root = runCatching {
                json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            }.getOrNull() ?: return IconScales()
            fun scale(key: String): Float? = (root[key] as? JsonPrimitive)?.floatOrNull
            val keyScale = scale("key_icon_scale") ?: 1.0f
            return IconScales(
                keyIconScale = keyScale,
                // 对端口径：空格缩放缺失回退键面缩放，不回退 1.0。
                spaceIconScale = scale("space_icon_scale") ?: keyScale,
            )
        }

        /**
         * 生产用解析器：活动图标主题的包内资产按需读一次（解析缓存
         * 在 [IconThemeRegistry.svgFor] 内）；无活动主题／非内置主题／
         * 资产损坏时返回恒 null 的解析器（调用方全回落）。
         */
        fun forActiveTheme(context: Context): KeyIconResolver {
            val loader = KeyIconLoader(context.resources)
            val noIcon = KeyIconResolver({ null }, loader)
            val activeId = runCatching { SkinLibraryPrefs.getEffectiveIconTheme(context) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: return noIcon
            val fileName = ThemePackStore.BUNDLED_ICON_THEMES
                .firstOrNull { it.second == activeId }?.first ?: return noIcon
            val assetPath = "${ThemePackStore.ICON_THEME_ASSET_DIR}/$fileName"
            val bytes = runCatching {
                context.assets.open(assetPath).use { it.readBytes() }
            }.getOrNull() ?: return noIcon
            val sourceHash = DigestUtil.sha256Hex(bytes)
            return KeyIconResolver(
                iconValueForSlot = { slot ->
                    IconThemeRegistry.svgFor(activeId, sourceHash, bytes, slot)
                },
                loader = loader,
                scales = scalesFromThemeBytes(bytes).copy(
                    userIconScalePercent = SkinLibraryPrefs.getIconScalePercent(context),
                ),
            )
        }
    }
}
