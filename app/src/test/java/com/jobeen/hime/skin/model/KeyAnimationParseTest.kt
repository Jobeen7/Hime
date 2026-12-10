// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SK-N2 守门测试：按键动效双模型的解析（产生方）。
 *
 * - Spec（主题级）：非法字段逐项回退默认值，绝不拒包；
 * - Def（逐键四类）：scale/cartoon/physics 缺关键字段整条丢弃；
 *   transform 其余字段非法时逐项回退默认值。
 * 先红后绿：解析函数是本批新增，旧代码上编译即红。
 */
class KeyAnimationParseTest {

    private fun obj(text: String) = Json.parseToJsonElement(text).jsonObject

    // ---- Spec ----

    @Test
    fun spec_fullObject_parsesAllFields() {
        val spec = parseKeyAnimationSpec(obj(
            """{"enabled":true,"pressedScale":0.9,"durationMs":150,"easing":"easeInOut",
               |"pressDurationMs":100,"releaseDurationMs":200,"autoReverse":false,
               |"pressedSinkDp":3}""".trimMargin(),
        ))!!
        assertTrue(spec.enabled)
        assertEquals(0.9f, spec.pressedScale, 0.001f)
        assertEquals(150, spec.durationMs)
        assertEquals(KeyAnimationEasing.EASE_IN_OUT, spec.easing)
        assertEquals(100, spec.pressDurationMs)
        assertEquals(200, spec.releaseDurationMs)
        assertFalse(spec.autoReverse)
        assertEquals(3f, spec.pressedSinkDp, 0.001f)
    }

    @Test
    fun spec_missingFields_fallBackToDefaults() {
        val spec = parseKeyAnimationSpec(obj("{}"))!!
        assertFalse(spec.enabled)
        assertEquals(KeyAnimationSpec.DEFAULT_PRESSED_SCALE, spec.pressedScale, 0.001f)
        assertEquals(KeyAnimationSpec.DEFAULT_DURATION_MS, spec.durationMs)
        assertEquals(KeyAnimationEasing.EASE_OUT, spec.easing)
        assertNull(spec.pressDurationMs)
        assertNull(spec.releaseDurationMs)
        assertTrue(spec.autoReverse)
        assertEquals(KeyAnimationSpec.DEFAULT_PRESSED_SINK_DP, spec.pressedSinkDp, 0.001f)
    }

    @Test
    fun spec_outOfRange_clampedPerField() {
        val spec = parseKeyAnimationSpec(obj(
            """{"enabled":true,"pressedScale":0.5,"durationMs":10,
               |"easing":"nope","pressedSinkDp":99}""".trimMargin(),
        ))!!
        assertEquals(KeyAnimationSpec.MIN_PRESSED_SCALE, spec.pressedScale, 0.001f)
        assertEquals(KeyAnimationSpec.MIN_DURATION_MS, spec.durationMs)
        assertEquals(KeyAnimationEasing.EASE_OUT, spec.easing)
        assertEquals(KeyAnimationSpec.MAX_PRESSED_SINK_DP, spec.pressedSinkDp, 0.001f)
    }

    @Test
    fun spec_nullInput_returnsNull() {
        assertNull(parseKeyAnimationSpec(null))
    }

    // ---- Def ----

    @Test
    fun def_scale_parses() {
        val def = parseKeyAnimationDef(obj(
            """{"type":"scale","scale":0.85,"pressDuration":90,
               |"releaseDuration":160,"autoReverse":false}""".trimMargin(),
        )) as KeyAnimationDef.Scale
        assertEquals(0.85f, def.scale, 0.001f)
        assertEquals(90, def.pressDurationMs)
        assertEquals(160, def.releaseDurationMs)
        assertFalse(def.autoReverse)
    }

    @Test
    fun def_scale_missingScale_dropped() {
        assertNull(parseKeyAnimationDef(obj("""{"type":"scale"}""")))
        assertNull(parseKeyAnimationDef(obj("""{"type":"scale","scale":"x"}""")))
    }

    @Test
    fun def_cartoon_parsesAndDropsWithoutImages() {
        val def = parseKeyAnimationDef(obj(
            """{"type":"cartoon","images":["a","b"],"fps":24,
               |"targetScale":1.2,"zPosition":0.5}""".trimMargin(),
        )) as KeyAnimationDef.Cartoon
        assertEquals(listOf("a", "b"), def.images)
        assertEquals(24, def.fps)
        assertEquals(1.2f, def.targetScale!!, 0.001f)
        assertEquals(0.5f, def.zPosition!!, 0.001f)
        assertNull(parseKeyAnimationDef(obj("""{"type":"cartoon","images":[]}""")))
        assertNull(parseKeyAnimationDef(obj("""{"type":"cartoon"}""")))
    }

    @Test
    fun def_physics_parsesAndDropsWithoutImages() {
        val def = parseKeyAnimationDef(obj(
            """{"type":"physics","images":["p"],"randomImage":true,
               |"startX":0,"startY":0,"endX":10,"endY":-20,
               |"useOpacity":true,"useRotation":false,"duration":500,
               |"unit":"fraction"}""".trimMargin(),
        )) as KeyAnimationDef.Physics
        assertEquals(listOf("p"), def.images)
        assertTrue(def.randomImage)
        assertEquals(10f, def.endX!!, 0.001f)
        assertTrue(def.useOpacity)
        assertEquals(500, def.durationMs)
        assertEquals(KeyAnimationPositionUnit.FRACTION, def.positionUnit)
        assertNull(parseKeyAnimationDef(obj("""{"type":"physics","images":[]}""")))
    }

    @Test
    fun def_transform_invalidFields_fallBackToDefaults() {
        val def = parseKeyAnimationDef(obj(
            """{"type":"transform","target":"label","trigger":"release",
               |"duration":1,"delay":-5,"bezier":[0.1,0.2],
               |"easing":"weird","repeat":-1,"endAlpha":2.5,
               |"endScale":1.5}""".trimMargin(),
        )) as KeyAnimationDef.Transform
        assertEquals("label", def.target)
        assertEquals(KeyAnimationTrigger.RELEASE, def.trigger)
        assertEquals(KeyAnimationSpec.MIN_DURATION_MS, def.durationMs)
        assertEquals(0, def.delayMs)
        assertNull(def.bezier)
        assertEquals(KeyAnimationEasing.EASE_OUT, def.easing)
        assertEquals(0, def.repeatCount)
        assertEquals(1f, def.endAlpha!!, 0.001f)
        assertEquals(1.5f, def.endScale!!, 0.001f)
        assertTrue(def.autoReverse)
        assertTrue(def.restoreOnFinish)
    }

    @Test
    fun def_unknownType_returnsNull() {
        assertNull(parseKeyAnimationDef(null))
        assertNull(parseKeyAnimationDef(obj("""{"type":"breathe"}""")))
        assertNull(parseKeyAnimationDef(obj("""{}""")))
    }
}
