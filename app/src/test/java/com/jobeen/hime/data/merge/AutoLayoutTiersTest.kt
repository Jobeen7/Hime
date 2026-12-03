// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Job C G06：按方案生成布局的档位表（纯函数）。 */
class AutoLayoutTiersTest {

    @Test
    fun wanxiang_hasFiveTiers_keys26Id() {
        val options = AutoLayoutTiers.optionsFor("wanxiang")
        assertEquals(5, options.size)
        assertEquals("auto.wanxiang_lite.keys26", options[0].model!!.layoutId)
        // 笔画板对万象不可用（见 wanxiang_strokesUnavailable_foldedAvailable）。
    }

    @Test
    fun wanxiang_strokesUnavailable_foldedAvailable() {
        val options = AutoLayoutTiers.optionsFor("wanxiang").associateBy { it.tier }
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_STROKES,
            options.getValue(AutoLayoutTiers.Tier.STROKES).unavailableReason,
        )
        assertNull(options.getValue(AutoLayoutTiers.Tier.STROKES).model)
        assertEquals(
            "auto.wanxiang_lite.folded9",
            options.getValue(AutoLayoutTiers.Tier.FOLDED9).model!!.layoutId,
        )
        assertEquals(
            "auto.wanxiang_lite.folded14",
            options.getValue(AutoLayoutTiers.Tier.FOLDED14).model!!.layoutId,
        )
        assertEquals(
            "auto.wanxiang_lite.folded18",
            options.getValue(AutoLayoutTiers.Tier.FOLDED18).model!!.layoutId,
        )
    }

    @Test
    fun bihu_strokesAvailable_foldedUnavailable() {
        val options = AutoLayoutTiers.optionsFor("bihu").associateBy { it.tier }
        assertEquals(
            "auto.stroke.strokes",
            options.getValue(AutoLayoutTiers.Tier.STROKES).model!!.layoutId,
        )
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE,
            options.getValue(AutoLayoutTiers.Tier.FOLDED9).unavailableReason,
        )
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE,
            options.getValue(AutoLayoutTiers.Tier.FOLDED14).unavailableReason,
        )
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE,
            options.getValue(AutoLayoutTiers.Tier.FOLDED18).unavailableReason,
        )
    }

    @Test
    fun wubi_foldedUnavailable_keys26Available() {
        val options = AutoLayoutTiers.optionsFor("wubi").associateBy { it.tier }
        assertTrue(options.getValue(AutoLayoutTiers.Tier.KEYS26).model != null)
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE,
            options.getValue(AutoLayoutTiers.Tier.FOLDED9).unavailableReason,
        )
    }

    @Test
    fun zhuyin_allTiersUnavailableWithReasons() {
        val options = AutoLayoutTiers.optionsFor("zhuyin").associateBy { it.tier }
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_LATIN,
            options.getValue(AutoLayoutTiers.Tier.KEYS26).unavailableReason,
        )
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_STROKES,
            options.getValue(AutoLayoutTiers.Tier.STROKES).unavailableReason,
        )
        assertEquals(
            AutoLayoutTiers.UnavailableReason.NOT_FOLDABLE,
            options.getValue(AutoLayoutTiers.Tier.FOLDED18).unavailableReason,
        )
        assertTrue(options.values.all { it.model == null })
    }

    @Test
    fun unknownPreset_allTiersNoProfile() {
        val options = AutoLayoutTiers.optionsFor("not-a-preset")
        assertTrue(options.all { it.unavailableReason == AutoLayoutTiers.UnavailableReason.NO_PROFILE })
    }

    @Test
    fun generatedName_hasAutoPrefix() {
        assertEquals(
            "自动·万象拼音·26键",
            AutoLayoutTiers.generatedName("万象拼音", AutoLayoutTiers.Tier.KEYS26),
        )
        assertEquals(
            "自动·笔画·笔画板",
            AutoLayoutTiers.generatedName("笔画", AutoLayoutTiers.Tier.STROKES),
        )
        assertEquals(
            "自动·万象拼音·折叠14键",
            AutoLayoutTiers.generatedName("万象拼音", AutoLayoutTiers.Tier.FOLDED14),
        )
    }

    @Test
    fun uniqueName_addsSuffixOnCollision() {
        assertEquals("自动·万象拼音·26键", AutoLayoutTiers.uniqueName("自动·万象拼音·26键", emptySet()))
        assertEquals(
            "自动·万象拼音·26键（2）",
            AutoLayoutTiers.uniqueName("自动·万象拼音·26键", setOf("自动·万象拼音·26键")),
        )
        assertEquals(
            "自动·万象拼音·26键（3）",
            AutoLayoutTiers.uniqueName(
                "自动·万象拼音·26键",
                setOf("自动·万象拼音·26键", "自动·万象拼音·26键（2）"),
            ),
        )
    }
}
