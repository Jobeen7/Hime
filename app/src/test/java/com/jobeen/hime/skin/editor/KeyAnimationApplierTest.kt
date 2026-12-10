// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.editor

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.spaceKey
import com.jobeen.hime.skin.model.KeyAnimationDef
import com.jobeen.hime.skin.model.KeyAnimationSpec
import com.jobeen.hime.skin.model.SkinStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SK-N2 守门测试：按键动效行装配（KeyAnimationApplier）。
 *
 * 口径（决定书 SK-N2）：Spec 是主题级默认（全部键 + 空格键覆写），
 * Def 是逐键覆写；空格专属规格出现即整体取代通用规格（含
 * enabled=false 的显式关闭）；门控关闭时全写 null。
 * 先红后绿：装配器是本批新增，旧代码上编译即红。
 */
class KeyAnimationApplierTest {

    private val spec = KeyAnimationSpec(enabled = true, pressedScale = 0.9f)
    private val spaceSpec = KeyAnimationSpec(enabled = true, pressedScale = 0.95f)
    private val spaceOff = KeyAnimationSpec(enabled = false)

    private fun keyDef(styleRef: String? = null): KeyDef {
        val def = KeyDef(KeyDef.Appearance.Text("q", 20f), emptySet())
        def.skinStyleRef = styleRef
        return def
    }

    private fun style(
        keyAnimation: KeyAnimationSpec? = null,
        spaceAnimation: KeyAnimationSpec? = null,
        animations: Map<String, KeyAnimationDef> = emptyMap(),
        keyStyles: Map<String, SkinStyle.KeyFaceStyle> = emptyMap(),
    ) = SkinStyle(
        keyAnimation = keyAnimation,
        spaceAnimation = spaceAnimation,
        animations = animations,
        keyStyles = keyStyles,
    )

    @Test
    fun noAnimationDeclarations_returnsSameRows() {
        val rows = listOf(listOf(keyDef()))
        assertSame(rows, KeyAnimationApplier.applyToRows(rows, SkinStyle()))
    }

    @Test
    fun spec_appliedToAllKeys() {
        val def = keyDef()
        val out = KeyAnimationApplier.applyToRows(listOf(listOf(def)), style(keyAnimation = spec))
        assertEquals(spec, out[0][0].appearance.skinKeyAnimation)
        assertNull(out[0][0].appearance.skinAnimations)
    }

    @Test
    fun spaceKey_takesSpaceSpec_otherKeysTakeGeneralSpec() {
        val space = spaceKey(id = KeyIds.T9.T9_SPACE)
        val plain = keyDef()
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(plain, space)),
            style(keyAnimation = spec, spaceAnimation = spaceSpec),
        )
        assertEquals(spec, out[0][0].appearance.skinKeyAnimation)
        assertEquals(spaceSpec, out[0][1].appearance.skinKeyAnimation)
    }

    @Test
    fun spaceAnimation_disabledExplicitlyClosesSpaceOnly() {
        val space = spaceKey(id = KeyIds.T9.T9_SPACE)
        val plain = keyDef()
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(plain, space)),
            style(keyAnimation = spec, spaceAnimation = spaceOff),
        )
        assertEquals(spec, out[0][0].appearance.skinKeyAnimation)
        assertNull(out[0][1].appearance.skinKeyAnimation)
    }

    @Test
    fun spaceKey_detectedByBehaviorWithoutRegisteredId() {
        // 自创布局键无登记 id：按压行为 SpaceAction 即认空格键。
        val space = spaceKey()
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(space)),
            style(keyAnimation = spec, spaceAnimation = spaceSpec),
        )
        assertEquals(spaceSpec, out[0][0].appearance.skinKeyAnimation)
    }

    @Test
    fun animationsDisabled_writesNullEverywhere() {
        val space = spaceKey(id = KeyIds.T9.T9_SPACE)
        val plain = keyDef()
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(plain, space)),
            style(keyAnimation = spec, spaceAnimation = spaceSpec),
            animationsEnabled = false,
        )
        assertNull(out[0][0].appearance.skinKeyAnimation)
        assertNull(out[0][1].appearance.skinKeyAnimation)
    }

    @Test
    fun disabledSpec_writesNull() {
        val def = keyDef()
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(def)),
            style(keyAnimation = spaceOff),
        )
        assertNull(out[0][0].appearance.skinKeyAnimation)
        assertSame(def, out[0][0])
    }

    @Test
    fun defNames_resolvedViaTable_unknownNamesDropped() {
        val scale = KeyAnimationDef.Scale(0.85f, 90, 160, true)
        val def = keyDef("glow")
        val faceStyle = SkinStyle.KeyFaceStyle(animations = listOf("pop", "missing"))
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(def)),
            style(
                animations = mapOf("pop" to scale),
                keyStyles = mapOf("glow" to faceStyle),
            ),
        )
        assertEquals(listOf(scale), out[0][0].appearance.skinAnimations)
    }

    @Test
    fun defNames_allUnknown_writesNullAndKeepsDef() {
        val def = keyDef("glow")
        val faceStyle = SkinStyle.KeyFaceStyle(animations = listOf("missing"))
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(def)),
            style(
                animations = mapOf("pop" to KeyAnimationDef.Scale(0.85f, 90, 160, true)),
                keyStyles = mapOf("glow" to faceStyle),
            ),
        )
        assertNull(out[0][0].appearance.skinAnimations)
        assertSame(def, out[0][0])
    }

    @Test
    fun specAndDef_bothWrittenOnSameKey() {
        val scale = KeyAnimationDef.Scale(0.85f, 90, 160, true)
        val def = keyDef("glow")
        val faceStyle = SkinStyle.KeyFaceStyle(animations = listOf("pop"))
        val out = KeyAnimationApplier.applyToRows(
            listOf(listOf(def)),
            style(
                keyAnimation = spec,
                animations = mapOf("pop" to scale),
                keyStyles = mapOf("glow" to faceStyle),
            ),
        )
        // 渲染侧 Def.Scale 优先于 Spec（KeyView 先判定义），装配两侧都写。
        assertEquals(spec, out[0][0].appearance.skinKeyAnimation)
        assertEquals(listOf(scale), out[0][0].appearance.skinAnimations)
        assertTrue(out[0][0] !== def)
    }

    @Test
    fun noSpaceKey_spaceSpecOnly_returnsSameDefs() {
        val def = keyDef()
        val rows = listOf(listOf(def))
        val out = KeyAnimationApplier.applyToRows(rows, style(spaceAnimation = spaceSpec))
        assertSame(def, out[0][0])
    }
}
