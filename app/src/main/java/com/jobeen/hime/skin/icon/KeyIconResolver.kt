// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject

/**
 * B3 键图标解析（外观全接批）：键动作＋状态 → 活动图标主题的 Drawable。
 *
 * 链路：[KeyIconSlotMap.slotFor] 取槽位 → 生效主题逐槽取图
 * （[HimeIconTheme.resolveEnabledIcon]）→ [KeyIconLoader] 解码成
 * Drawable。任一步无结果返回
 * null，调用方（KeyView／BaseKeyboard 键路径）回落现有文字／icon
 * 逻辑，绝不留空白键。
 *
 * 图标值来源（生产，三修单源化）：与工具栏同一生效判定
 * [IconThemeManager.activeTheme]（显式自选或跟随皮肤绑定，落盘副本），
 * 自建/导入/编辑器主题与分类禁用对键面同样生效；此前键面按包 id
 * 直读随包资产的第二源已删除。缩放取主题的 key/space 字段经
 * [IconScales] 传入加载器。
 *
 * 可测性：解析决策是纯函数（槽位→值→加载），JVM 单测经假值源与
 * 假渲染器覆盖；[forActiveTheme] 只读内存生效主题，真机／CI 编译覆盖。
 */
class KeyIconResolver(
    private val iconValueForSlot: (String) -> String?,
    private val loader: KeyIconLoader,
    private val scales: IconScales = IconScales(),
    /** Registered symbol names are valid theme values alongside encoded images. */
    private val symbolLoader: ((String, Int) -> IconDrawableInfo?)? = null,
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
    ): Drawable? = drawableInfoFor(
        action, editorAction, capsState, tintColor, baseWidthPx, baseHeightPx,
    )?.drawable

    /** 键级取图 Info 化（四修）：tint 标志随图，消费侧落 tint。 */
    fun drawableInfoFor(
        action: KeyboardAction,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: KeyIconSlotMap.CapsIconState = KeyIconSlotMap.CapsIconState.NONE,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): IconDrawableInfo? {
        val slot = KeyIconSlotMap.slotFor(action, editorAction, capsState) ?: return null
        drawableInfoForSlot(slot, tintColor, baseWidthPx, baseHeightPx)?.let { return it }

        // Imported/custom icon themes often provide only the default face for
        // a functional key. Keep that icon when the host asks for a state
        // slot (IME_ACTION_SEND / caps locked) that the theme does not define.
        val fallbackSlot = when (action) {
            is KeyboardAction.ReturnAction -> "keys.return.default"
            is KeyboardAction.CapsAction -> "keys.capslock.none"
            else -> null
        }
        if (fallbackSlot != null && fallbackSlot != slot) {
            drawableInfoForSlot(fallbackSlot, tintColor, baseWidthPx, baseHeightPx)
                ?.let { return it }
        }

        return if (action is KeyboardAction.ToggleAsciiModeAction) {
            // Older themes used one language icon for both actions.
            drawableInfoForSlot("keys.language", tintColor, baseWidthPx, baseHeightPx)
        } else null
    }

    /** 按槽位名直取图标（布局 `iconSlot` 显式指定）；无图返回 null。 */
    fun drawableForSlot(
        slot: String,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): Drawable? =
        drawableInfoForSlot(slot, tintColor, baseWidthPx, baseHeightPx)?.drawable

    /** 按槽位名直取图标 Info（布局显式槽位）；无图返回 null。 */
    fun drawableInfoForSlot(
        slot: String,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): IconDrawableInfo? {
        val value = runCatching { iconValueForSlot(slot) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            val symbol = IconAlias.resolve(value.trim(), MaterialSymbols.NAMES.keys)
            if (symbol != null && MaterialSymbols.isKnown(symbol)) {
                val scale = IconScales.scaleForSlot(slot, scales)
                val size = IconScales.aspectSize(baseWidthPx, baseHeightPx, scale, 1f to 1f).first
                symbolLoader?.invoke(symbol, size)?.let { return@runCatching it }
            }
            loader.loadInfo(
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
     * 优先，显式槽无图时依次回落普通键语义槽位、动作映射；
     * 再无图返回 null（调用方回落文字）。
     */
    fun drawableForKey(
        def: com.jobeen.hime.input.keyboard.key.KeyDef,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: KeyIconSlotMap.CapsIconState = KeyIconSlotMap.CapsIconState.NONE,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): Drawable? = drawableInfoForKey(
        def, editorAction, capsState, tintColor, baseWidthPx, baseHeightPx,
    )?.drawable

    /** 显式布局槽位 → 普通键语义槽位 → 状态动作槽位。 */
    fun drawableInfoForKey(
        def: com.jobeen.hime.input.keyboard.key.KeyDef,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: KeyIconSlotMap.CapsIconState = KeyIconSlotMap.CapsIconState.NONE,
        tintColor: Int? = null,
        baseWidthPx: Int = 0,
        baseHeightPx: Int = 0,
    ): IconDrawableInfo? {
        val action = def.behaviors.firstNotNullOfOrNull { behavior ->
            (behavior as? com.jobeen.hime.input.keyboard.key.KeyDef.Behavior.Press)?.action
        }
        def.skinIconSlot?.takeIf { it.isNotBlank() }?.let { slot ->
            // Imported default return/caps slots represent the whole state family.
            // Custom slots remain fixed and retain their explicit priority.
            val stateSlot = when {
                slot == "keys.return.default" && action is KeyboardAction.ReturnAction ->
                    KeyIconSlotMap.slotFor(action, editorAction, capsState)
                slot == "keys.capslock.none" && action is KeyboardAction.CapsAction ->
                    KeyIconSlotMap.slotFor(action, editorAction, capsState)
                else -> null
            }
            if (stateSlot != null && stateSlot != slot) {
                drawableInfoForSlot(stateSlot, tintColor, baseWidthPx, baseHeightPx)
                    ?.let { return it }
            }
            drawableInfoForSlot(slot, tintColor, baseWidthPx, baseHeightPx)
                ?.let { return it }
        }
        KeyIconSlotMap.slotForKey(def.id, action)?.let { slot ->
            drawableInfoForSlot(slot, tintColor, baseWidthPx, baseHeightPx)
                ?.let { return it }
        }
        if (action == null) return null
        return drawableInfoFor(
            action, editorAction, capsState, tintColor, baseWidthPx, baseHeightPx,
        )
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
         * 生产用解析器（三修单源化）：取图与工具栏同走
         * [IconThemeManager.activeTheme] 同一份生效主题（内存缓存，
         * 无 IO）；无活动主题时主题为空、逐槽返回 null 全回落。
         */
        fun forActiveTheme(context: Context): KeyIconResolver {
            val loader = KeyIconLoader(
                context.resources,
                fileIconLoader = { value, ink ->
                    IconThemeManager.loadFileIcon(context, value, ink)
                },
            )
            val theme = runCatching { IconThemeManager.activeTheme(context) }
                .getOrNull() ?: return KeyIconResolver({ null }, loader)
            return KeyIconResolver(
                iconValueForSlot = { slot -> theme.resolveEnabledIcon(slot) },
                loader = loader,
                scales = IconScales(
                    keyIconScale = theme.keyIconScale,
                    spaceIconScale = theme.spaceIconScale ?: theme.keyIconScale,
                    toolbarIconScale = theme.toolbarIconScale,
                    userIconScalePercent =
                        SkinLibraryPrefs.getIconScalePercent(context),
                ),
                symbolLoader = { symbol, size ->
                    MaterialSymbols.drawable(context, symbol,
                        size.takeIf { it > 0 } ?: (24 * context.resources.displayMetrics.density).toInt())
                        ?.let { drawable ->
                            IconDrawableInfo((drawable.constantState?.newDrawable() ?: drawable).mutate(), tintWithTheme = true)
                        }
                },
            )
        }
    }
}
