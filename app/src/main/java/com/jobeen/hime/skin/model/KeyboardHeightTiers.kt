// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * 键盘高度四档百分比（M-R5/M-Y3，纯模型，可 JVM 单测）：
 * 手机竖 / 手机横 / 平板竖 / 平板横，与布局级 heightPercentFor
 * 同语义、同回落顺序（平板横屏 > 手机横屏 > 平板竖屏 > 通用）。
 * 百分比以整屏高为基准（与布局档、App 设置同一单位）；null = 未指定。
 */
@Serializable
data class KeyboardHeightTiers(
    /** 手机竖屏档（文件键 `heightPercent`），也是其余三档的回落基线。 */
    val portrait: Double? = null,
    /** 手机横屏档（`heightPercentLandscape`）。 */
    val landscape: Double? = null,
    /** 平板竖屏档（`heightPercentTablet`）。 */
    val tabletPortrait: Double? = null,
    /** 平板横屏档（`heightPercentTabletLandscape`）。 */
    val tabletLandscape: Double? = null,
) {
    /**
     * 按设备/方向取生效档（与 LayoutModel.heightPercentFor 同序）：
     * 平板横屏 > 手机横屏 > 平板竖屏 > 通用；全未指定返回 null
     *（调用方回落下一级：布局四档 → App 设置）。
     */
    fun percentFor(isTablet: Boolean, isLandscape: Boolean): Double? =
        if (isTablet) {
            if (isLandscape) {
                tabletLandscape ?: landscape ?: tabletPortrait ?: portrait
            } else {
                tabletPortrait ?: portrait
            }
        } else {
            if (isLandscape) landscape ?: portrait else portrait
        }

    companion object {
        /** 单档解析域（与布局档同款 20–200；百分比以整屏高为基准，
         * 消费侧再按方向钳制，见 resolveHeightPercent）。 */
        const val MIN_TIER = 20.0
        const val MAX_TIER = 200.0

        /** 竖屏档生效上限（与 App 竖屏滑杆域 20–50 同口径）。 */
        const val MAX_PORTRAIT = 50.0

        /** 横屏档生效上限（与 App 横屏滑杆域 30–70 同口径）。 */
        const val MAX_LANDSCAPE = 70.0

        /**
         * 已落盘旧值自愈（纯函数）：早期外部包转换把键盘面 pt 按
         * 216pt=100 写成约 97–118 的 heightPercent 落盘，升级只改
         * 新导入转换、旧包不刷新，消费侧按屏高百分比读即铺满全屏
         * 并截断底行。解析时把远超生效上限的值按旧换算逆推：
         * 键盘面 pt = 值×2.16，总高 ≈ 键盘面+工具栏/预编辑约
         * 66pt，再按参考屏高 844pt 折屏高百分比（97.2→约 32.7，
         * 与新转换一致）。仅略超上限（上限 < 值 ≤ 上限+10）按
         * 上限钳制，不误伤作者写的大高度；域内值原样。
         */
        fun healTier(value: Double, max: Double): Double = when {
            value <= max -> value
            value <= max + 10.0 -> max
            else -> ((value * 2.16 + 66.0) / 844.0 * 100.0)
                .coerceIn(MIN_TIER, max)
        }

        /**
         * 解析主题包 `keyboardHeight` 对象（M-R5/M-Y3，纯函数）：
         * 四档各取可选数字，越界档忽略（该档为 null，不拒整包）；
         * 非对象／全档无效返回 null。
         */
        fun parse(element: JsonElement?): KeyboardHeightTiers? {
            val obj = element as? JsonObject ?: return null
            fun tier(key: String, max: Double): Double? {
                // M-F1：错型不 coercion——字符串 "90" 不是数字，整档忽略
                //（JsonPrimitive.doubleOrNull 会把数字串解析成数，须先拦）。
                val prim = obj[key] as? JsonPrimitive ?: return null
                if (prim.isString) return null
                val v = prim.doubleOrNull ?: return null
                if (!v.isFinite()) return null
                return v.takeIf { it in MIN_TIER..MAX_TIER }
                    ?.let { healTier(it, max) }
            }
            val tiers = KeyboardHeightTiers(
                portrait = tier("heightPercent", MAX_PORTRAIT),
                landscape = tier("heightPercentLandscape", MAX_LANDSCAPE),
                tabletPortrait = tier("heightPercentTablet", MAX_PORTRAIT),
                tabletLandscape = tier("heightPercentTabletLandscape", MAX_LANDSCAPE),
            )
            return tiers.takeIf {
                it.portrait != null || it.landscape != null ||
                    it.tabletPortrait != null || it.tabletLandscape != null
            }
        }
    }
}
