// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SK-N2 守门测试：外观 JSON 直读的动效接线（皮肤顶层
 * `keyAnimation` / `spaceAnimation` / `animations` 表进 SkinStyle）。
 *
 * 先红后绿：三字段与解析映射是本批新增，旧代码上 SkinDoc 无此字段。
 */
class AppearanceJsonReaderAnimationTest {

    private val skinJson = """
        {
          "formatVersion": 1, "id": "anim-skin", "name": "Anim",
          "variants": {},
          "keyAnimation": {"enabled": true, "pressedScale": 0.9, "durationMs": 150},
          "spaceAnimation": {"enabled": true, "pressedScale": 0.95},
          "animations": {
            "pop": {"type": "scale", "scale": 0.85, "pressDuration": 90, "releaseDuration": 160},
            "bad": {"type": "cartoon", "images": []}
          }
        }
    """.trimIndent()

    @Test
    fun skinDoc_decodesAnimationsIntoStyle() {
        val decoded = AppearanceJsonReader.decode(skinJson)
        assertNotNull(decoded)
        val style = decoded!!.style!!
        val spec = style.keyAnimation!!
        assertTrue(spec.enabled)
        assertEquals(0.9f, spec.pressedScale, 0.001f)
        assertEquals(150, spec.durationMs)
        val space = style.spaceAnimation!!
        assertTrue(space.enabled)
        assertEquals(0.95f, space.pressedScale, 0.001f)
        assertEquals(1, style.animations.size)
        val pop = style.animations["pop"] as com.jobeen.hime.skin.model.KeyAnimationDef.Scale
        assertEquals(0.85f, pop.scale, 0.001f)
        assertEquals(90, pop.pressDurationMs)
        // 缺关键字段的定义整条丢弃并记 issue，不拒整包。
        assertTrue(decoded.issues.any { it.code == "key_animation_dropped" && it.detail == "bad" })
    }

    @Test
    fun skinDoc_withoutAnimations_decodesWithNulls() {
        val decoded = AppearanceJsonReader.decode(
            """{"formatVersion":1,"id":"plain-skin","name":"Plain","variants":{}}""",
        )
        assertNotNull(decoded)
        val style = decoded!!.style!!
        assertNull(style.keyAnimation)
        assertNull(style.spaceAnimation)
        assertTrue(style.animations.isEmpty())
        assertTrue(decoded.issues.none { it.code == "key_animation_dropped" })
    }

    @Test
    fun animationKeys_notFlaggedUnknown() {
        val tree = Json.parseToJsonElement(skinJson).jsonObject
        val unknown = AppearanceJsonReader.collectUnknownKeys(tree, AppearanceJsonReader.Sniffed.SKIN)
        assertTrue(unknown.none { it.contains("keyAnimation") })
        assertTrue(unknown.none { it.contains("spaceAnimation") })
        assertTrue(unknown.none { it.contains("animations") })
    }
}
