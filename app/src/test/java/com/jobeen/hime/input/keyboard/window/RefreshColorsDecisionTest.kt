// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.keyboard.window

import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * refreshColorsIfChanged 门控的纯决策（主机单测覆盖，与 decideReattach /
 * decideWindowReset 同口径：决策抽为纯函数，门控本身只做读取与调用）。
 *
 * 主断点 B（2026-12-10 风景背景真机不生效）：新鲜 KeyboardWindowView
 * 实例上 cachedColors 构造时已是当前主题，配色相等会把“背景图从未
 * 应用过”误判为无变化——applyWindowBackground 从未跑过，解码请求
 * 从未发出，全程无日志。有效背景资产（用户覆盖 ?: 主题图）非空但
 * 从未应用过时，门控须同样放行刷新；应用过一次后不再重复触发。
 */
class RefreshColorsDecisionTest {

    private val sceneryAsset = "scenery/black_gold.png"
    private val overrideAsset = "user_background/background_0123456789ab.png"

    private fun sceneryScheme() = sampleScheme().copy(backgroundImageAsset = sceneryAsset)
    private fun plainScheme() = sampleScheme().copy(backgroundImageAsset = null)

    @Test
    fun freshInstanceWithSceneryThemeRefreshes() {
        // 主断点复现：配色相等、方向未变、无覆盖，但背景图从未应用过——须刷新。
        // 基底门控：resolved == cached 且其余条件全假 → 不刷新（红）。
        val scenery = sceneryScheme()
        assertTrue(
            decideRefreshColors(
                resolved = scenery,
                cached = scenery,
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun freshInstanceWithoutBackgroundDoesNotRefresh() {
        // 无背景图的主题：新鲜实例不刷新（基底行为，锁定不回归）。
        val plain = plainScheme()
        assertFalse(
            decideRefreshColors(
                resolved = plain,
                cached = plain,
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun backgroundAlreadyAppliedDoesNotRefreshAgain() {
        // 应用过一次后不再重复触发：解码失败亦不重试（windowBackgroundAsset
        // 在请求发出前已置位），不形成每开必刷的循环。
        val scenery = sceneryScheme()
        assertFalse(
            decideRefreshColors(
                resolved = scenery,
                cached = scenery,
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = sceneryAsset,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun resolvedColorsChangedStillRefreshes() {
        // 配色变化仍刷新（既有门控主路）。
        assertTrue(
            decideRefreshColors(
                resolved = sceneryScheme(),
                cached = plainScheme(),
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun orientationChangedStillRefreshes() {
        // 方向变化仍刷新（2026-10-27 旋转加固）。
        val plain = plainScheme()
        assertTrue(
            decideRefreshColors(
                resolved = plain,
                cached = plain,
                orientationChanged = true,
                userOverride = null,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun userOverrideChangedStillRefreshes() {
        // C3：用户覆盖图变化仍刷新（既有门控）。
        val plain = plainScheme()
        assertTrue(
            decideRefreshColors(
                resolved = plain,
                cached = plain,
                orientationChanged = false,
                userOverride = overrideAsset,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    @Test
    fun userOverrideUnchangedDoesNotRefresh() {
        // C3：覆盖图未变且配色未变时不刷新。
        val plain = plainScheme()
        assertFalse(
            decideRefreshColors(
                resolved = plain,
                cached = plain,
                orientationChanged = false,
                userOverride = overrideAsset,
                windowBackgroundAsset = overrideAsset,
                windowBackgroundIsUserOverride = true,
            ),
        )
    }

    @Test
    fun clearedOverrideStillRefreshes() {
        // C3：刚清掉覆盖图（上次应用的是用户图）时必刷新回落主题图。
        val plain = plainScheme()
        assertTrue(
            decideRefreshColors(
                resolved = plain,
                cached = plain,
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = overrideAsset,
                windowBackgroundIsUserOverride = true,
            ),
        )
    }

    @Test
    fun blankThemeAssetIsNoBackground() {
        // 空白主题图 id 视同无图，不触发首刷。
        val blank = sampleScheme().copy(backgroundImageAsset = "  ")
        assertFalse(
            decideRefreshColors(
                resolved = blank,
                cached = blank,
                orientationChanged = false,
                userOverride = null,
                windowBackgroundAsset = null,
                windowBackgroundIsUserOverride = false,
            ),
        )
    }

    /** 最小 ColorScheme（纯 Int，不触 android.graphics，与 SceneryBackgroundsTest 同口径）。 */
    private fun sampleScheme() = KeyboardColors.ColorScheme(
        keyBackground = 0xFFFFFFFF.toInt(),
        keyPressed = 0xFFE6E6E6.toInt(),
        keyBorderStroke = 0x00000000,
        specialKeyBackground = 0xFFFFFFFF.toInt(),
        specialKeyPressed = 0xFFE6E6E6.toInt(),
        specialKeyBorderStroke = 0x00000000,
        accentKeyBackground = 0xFF4682C8.toInt(),
        accentKeyPressed = 0xFF376EB4.toInt(),
        accentKeyBorderStroke = 0x00000000,
        keyText = 0xFF192D50.toInt(),
        specialKeyText = 0xFF28466E.toInt(),
        accentKeyText = 0xFFFFFFFF.toInt(),
        altText = 0xFF6482AA.toInt(),
        background = 0xFF78A0D2.toInt(),
        panel = KeyboardColors.ColorScheme.PanelColors(
            background = 0xAAE6F0FF.toInt(),
            toolbarText = 0xFF192D50.toInt(),
            toolbarActived = 0xFF4682C8.toInt(),
            toolbarIcon = 0xFF3C5A82.toInt(),
            candidateBackground = 0xD2FFFFFF.toInt(),
            candidateText = 0xFF192D50.toInt(),
            candidateIndex = 0xFF6482AA.toInt(),
            candidateDivider = 0x78A0BEDC.toInt(),
            toolbarPressed = 0xFF192D50.toInt(),
        ),
        pinner = KeyboardColors.ColorScheme.PinnerColors(
            background = 0xDCFFFFFF.toInt(),
            textColor = 0xFF192D50.toInt(),
            secondaryTextColor = 0xFF6482AA.toInt(),
        ),
    )
}
