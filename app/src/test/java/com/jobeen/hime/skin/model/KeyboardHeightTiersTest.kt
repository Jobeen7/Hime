// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import com.jobeen.hime.base.util.JsonUtil
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * M-R5/M-Y3：主题包可选 `keyboardHeight` 四档百分比（手机竖 / 手机横 /
 * 平板竖 / 平板横，与布局级 `heightPercentFor` 同语义、同回落顺序）；
 * 缺失档回落布局四档 → App 设置。解析域与布局档同款 20–200
 * （百分比以整屏高为基准），
 * 越界档忽略（该档为 null，不拒整包）。
 */
class KeyboardHeightTiersTest {

    private val json = JsonUtil.lenient

    @Test fun percentFor_fallsBackLikeLayoutTiers() {
        val full = KeyboardHeightTiers(
            portrait = 100.0, landscape = 80.0,
            tabletPortrait = 140.0, tabletLandscape = 120.0,
        )
        assertEquals(100.0, full.percentFor(false, false)!!, 1e-9)
        assertEquals(80.0, full.percentFor(false, true)!!, 1e-9)
        assertEquals(140.0, full.percentFor(true, false)!!, 1e-9)
        assertEquals(120.0, full.percentFor(true, true)!!, 1e-9)
        // 平板横屏回落：手机横屏 > 平板竖屏 > 通用（与 LayoutModel 同序）。
        assertEquals(80.0, KeyboardHeightTiers(100.0, 80.0, 140.0).percentFor(true, true)!!, 1e-9)
        assertEquals(140.0, KeyboardHeightTiers(100.0, null, 140.0).percentFor(true, true)!!, 1e-9)
        assertEquals(100.0, KeyboardHeightTiers(100.0).percentFor(true, true)!!, 1e-9)
        assertNull(KeyboardHeightTiers().percentFor(true, true))
    }

    @Test fun parse_validTiers() {
        val tiers = KeyboardHeightTiers.parse(
            json.parseToJsonElement(
                """{"heightPercent": 90, "heightPercentLandscape": 70,
                   "heightPercentTablet": 130, "heightPercentTabletLandscape": 110}""",
            ),
        )
        assertEquals(
            KeyboardHeightTiers(90.0, 70.0, 130.0, 110.0),
            tiers,
        )
    }

    @Test fun parse_outOfDomainTierIgnored() {
        val tiers = KeyboardHeightTiers.parse(
            json.parseToJsonElement(
                """{"heightPercent": 10, "heightPercentLandscape": 250}""",
            ),
        )
        assertNull(tiers)
    }

    @Test fun parse_partialTiersKept() {
        val tiers = KeyboardHeightTiers.parse(
            json.parseToJsonElement("""{"heightPercentTablet": 130}"""),
        )
        assertEquals(KeyboardHeightTiers(tabletPortrait = 130.0), tiers)
    }

    @Test fun parse_nonObjectOrMissing_returnsNull() {
        assertNull(KeyboardHeightTiers.parse(null))
        assertNull(
            KeyboardHeightTiers.parse(json.parseToJsonElement("""[1]""")),
        )
        assertNull(
            KeyboardHeightTiers.parse(json.parseToJsonElement("""{}""")),
        )
    }
}
