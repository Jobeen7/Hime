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
         * 消费侧再钳制 20–100，见 resolveHeightPercent）。 */
        const val MIN_TIER = 20.0
        const val MAX_TIER = 200.0

        /**
         * 解析主题包 `keyboardHeight` 对象（M-R5/M-Y3，纯函数）：
         * 四档各取可选数字，越界档忽略（该档为 null，不拒整包）；
         * 非对象／全档无效返回 null。
         */
        fun parse(element: JsonElement?): KeyboardHeightTiers? {
            val obj = element as? JsonObject ?: return null
            fun tier(key: String): Double? {
                // M-F1：错型不 coercion——字符串 "90" 不是数字，整档忽略
                //（JsonPrimitive.doubleOrNull 会把数字串解析成数，须先拦）。
                val prim = obj[key] as? JsonPrimitive ?: return null
                if (prim.isString) return null
                val v = prim.doubleOrNull ?: return null
                if (!v.isFinite()) return null
                return v.takeIf { it in MIN_TIER..MAX_TIER }
            }
            val tiers = KeyboardHeightTiers(
                portrait = tier("heightPercent"),
                landscape = tier("heightPercentLandscape"),
                tabletPortrait = tier("heightPercentTablet"),
                tabletLandscape = tier("heightPercentTabletLandscape"),
            )
            return tiers.takeIf {
                it.portrait != null || it.landscape != null ||
                    it.tabletPortrait != null || it.tabletLandscape != null
            }
        }
    }
}
