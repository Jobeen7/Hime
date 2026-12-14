// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.KeyStyleRole
import com.jobeen.hime.skin.model.SkinAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 补缺批三机制行为测试（2026-12-14）：逐键颜色优先级链、
 * 按输入状态 variants、布局按方案选面；附指数音量曲线。
 */
class KeyStateMechanismsTest {

    @Test fun colorChainPriorityOrder() {
        val layers = KeyColorChain.Layers(
            theme = mapOf(KeyStyleRole.FACE to 1),
            keyType = mapOf(KeyStyleRole.FACE to 2),
            key = mapOf(KeyStyleRole.FACE to 3),
            modifierActive = mapOf(KeyStyleRole.FACE to 4),
            modifierLocked = mapOf(KeyStyleRole.FACE to 5),
            pressed = mapOf(KeyStyleRole.FACE to 6),
        )
        assertEquals(3, KeyColorChain.resolve(KeyStyleRole.FACE, layers))
        assertEquals(
            4,
            KeyColorChain.resolve(
                KeyStyleRole.FACE, layers,
                KeyColorChain.State(modifierActive = true),
            ),
        )
        assertEquals(
            5,
            KeyColorChain.resolve(
                KeyStyleRole.FACE, layers,
                KeyColorChain.State(modifierActive = true, modifierLocked = true),
            ),
        )
        assertEquals(
            6,
            KeyColorChain.resolve(
                KeyStyleRole.FACE, layers,
                KeyColorChain.State(
                    modifierActive = true, modifierLocked = true, pressed = true,
                ),
            ),
        )
        // 未指定角色全层缺席返回 null；低层值不被空高层清掉。
        assertNull(KeyColorChain.resolve(KeyStyleRole.TEXT, layers))
        val sparse = KeyColorChain.Layers(
            theme = mapOf(KeyStyleRole.FACE to 1),
            pressed = mapOf(KeyStyleRole.TEXT to 9),
        )
        assertEquals(
            1,
            KeyColorChain.resolve(
                KeyStyleRole.FACE, sparse, KeyColorChain.State(pressed = true),
            ),
        )
    }

    @Test fun variantConditionCombinations() {
        val composing = InputStateSnapshot(composing = true)
        val ascii = InputStateSnapshot(asciiMode = true, options = setOf("ascii_mode"))
        assertTrue(VariantCondition(allOf = listOf("composing")).matches(composing))
        assertFalse(VariantCondition(allOf = listOf("composing")).matches(ascii))
        assertTrue(
            VariantCondition(anyOf = listOf("composing", "ascii_mode"))
                .matches(ascii),
        )
        assertFalse(
            VariantCondition(
                allOf = listOf("ascii_mode"), noneOf = listOf("option:ascii_mode"),
            ).matches(ascii),
        )
        assertTrue(VariantCondition().matches(InputStateSnapshot()))
        assertFalse(
            VariantCondition(allOf = listOf("bogus_atom")).matches(composing),
        )
        assertTrue(
            VariantCondition(allOf = listOf("disabled"))
                .matches(InputStateSnapshot(disabled = true)),
        )
    }

    @Test fun variantLastMatchWins() {
        val variants = listOf(
            KeyVariant(
                condition = VariantCondition(allOf = listOf("composing")),
                styleOverrides = mapOf(KeyStyleRole.FACE to "#111111"),
                label = "A",
            ),
            KeyVariant(
                condition = VariantCondition(anyOf = listOf("composing", "ascii_mode")),
                styleOverrides = mapOf(
                    KeyStyleRole.FACE to "#222222",
                    KeyStyleRole.TEXT to "#333333",
                ),
                label = "B",
            ),
        )
        val (overrides, label) = KeyVariant.apply(
            variants, InputStateSnapshot(composing = true),
            mapOf(KeyStyleRole.BORDER to "#000000"), "base",
        )
        assertEquals("#222222", overrides?.get(KeyStyleRole.FACE))
        assertEquals("#333333", overrides?.get(KeyStyleRole.TEXT))
        assertEquals("#000000", overrides?.get(KeyStyleRole.BORDER))
        assertEquals("B", label)
        val (none, baseLabel) = KeyVariant.apply(
            variants, InputStateSnapshot(), null, "base",
        )
        assertNull(none)
        assertEquals("base", baseLabel)
    }

    @Test fun builderAppliesVariantByState() {
        val key = LayoutKeyModel(
            stableId = "k1",
            label = "中",
            widthWeight = 1.0,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text("中"),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
            variants = listOf(
                KeyVariant(
                    condition = VariantCondition(allOf = listOf("ascii_mode")),
                    styleOverrides = mapOf(KeyStyleRole.FACE to "#123456"),
                    label = "EN",
                ),
            ),
        )
        val model = LayoutModel(
            layoutId = "test", name = "test", rows = listOf(listOf(key)),
        )
        val asciiDefs = LayoutKeyDefBuilder.toKeyDefs(
            model, InputStateSnapshot(asciiMode = true),
        )
        val appearance = asciiDefs[0][0].appearance
            as com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Text
        assertEquals("EN", appearance.displayText)
        assertEquals(
            "#123456",
            asciiDefs[0][0].skinStyleOverrides?.get(KeyStyleRole.FACE.jsonName),
        )
        val normalDefs = LayoutKeyDefBuilder.toKeyDefs(model)
        val normalAppearance = normalDefs[0][0].appearance
            as com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Text
        assertEquals("中", normalAppearance.displayText)
        assertNull(normalDefs[0][0].skinStyleOverrides)
    }

    @Test fun variantsJsonRoundTrip() {
        val json = """
            {"name":"t","rows":[{"keys":[{
              "stableId":"k1","label":"中","text":"中","width":1,
              "tap":{"type":"text","value":"中"},
              "variants":[{"all_of":["ascii_mode"],
                "styleOverrides":{"FACE":"#123456"},"label":"EN"}]
            }]}]}
        """.trimIndent()
        val decoded = LayoutModelJson.decode(json, "t")!!
        val variants = decoded.model.rows[0][0].variants
        assertEquals(1, variants.size)
        assertEquals(listOf("ascii_mode"), variants[0].condition.allOf)
        assertEquals("#123456", variants[0].styleOverrides[KeyStyleRole.FACE])
        assertEquals("EN", variants[0].label)
        val encoded = LayoutModelJson.encode(decoded.model)
        assertTrue(encoded.contains("\"variants\""))
        val again = LayoutModelJson.decode(encoded, "t")!!
        assertEquals(1, again.model.rows[0][0].variants.size)
    }

    @Test fun schemaLayoutSelectorOrder() {
        val available = listOf("wanxiang", "MyLayout", "default")
        assertEquals(
            "wanxiang",
            SchemaLayoutSelector.select("wanxiang", "MyLayout", available),
        )
        assertEquals(
            "MyLayout",
            SchemaLayoutSelector.select("missing", "MyLayout", available),
        )
        assertNull(SchemaLayoutSelector.select("missing", "也缺", available))
        assertNull(SchemaLayoutSelector.select(null, null, available))
        assertNull(SchemaLayoutSelector.select("", "", available))
    }

    @Test fun exponentialVolumeCurve() {
        assertEquals(0.01f, InputFeedbacks.exponentialVolume(0), 0.0001f)
        assertEquals(0.1f, InputFeedbacks.exponentialVolume(50), 0.0001f)
        assertEquals(1f, InputFeedbacks.exponentialVolume(100), 0.0001f)
        assertEquals(1f, InputFeedbacks.exponentialVolume(150), 0.0001f)
        assertTrue(
            InputFeedbacks.exponentialVolume(30) <
                InputFeedbacks.exponentialVolume(60),
        )
    }
}
