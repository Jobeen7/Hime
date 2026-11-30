// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.appearance

import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 覆盖层 JSON 深合并与样式编解码（纯函数，不碰文件）。 */
class AppearanceOverlayTest {

    @Test
    fun deepMerge_scalarReplaces_nestedMerges_nullDeletes_untouchedKept() {
        val base = buildJsonObject {
            put("colors", buildJsonObject {
                put("panel", "#FFFFFF")
                put("key", "#EEEEEE")
            })
            put("backgroundColor", "#000000")
            put("keep", "yes")
        }
        val patch = buildJsonObject {
            put("colors", buildJsonObject {
                put("key", "#ABCDEF")
                put("accent", JsonNull)
            })
            put("backgroundColor", JsonNull)
        }
        val merged = AppearanceJsonMerge.deepMerge(base, patch)
        val colors = merged["colors"] as JsonObject
        assertEquals("#FFFFFF", (colors["panel"] as JsonPrimitive).content)
        assertEquals("#ABCDEF", (colors["key"] as JsonPrimitive).content)
        assertNull(colors["accent"])
        assertNull(merged["backgroundColor"])
        assertEquals("yes", (merged["keep"] as JsonPrimitive).content)
    }

    @Test
    fun resolveStyle_partialOverlayMergesIntoBase_nullOverlayIsBase() {
        val base = SkinStyle(
            colors = mapOf("panel" to "#FFFFFF", "key" to "#EEEEEE"),
            darkColors = mapOf("panel" to "#111111", "key" to "#222222"),
        )
        // colors 键是对象：嵌套对象补丁只改 key 一角。
        val overlay = buildJsonObject {
            put("colors", buildJsonObject { put("key", "#ABCDEF") })
        }
        val resolved = AppearanceJsonMerge.resolveStyle(base, overlay)
        assertEquals("#ABCDEF", resolved.colors["key"])
        assertEquals("#FFFFFF", resolved.colors["panel"])
        assertEquals("#222222", resolved.darkColors["key"])
        assertEquals(base, AppearanceJsonMerge.resolveStyle(base, null))
    }

    @Test
    fun encodeDecode_roundTrip() {
        val style = SkinStyle(
            colors = mapOf("panel" to "#FFFFFF", "key" to "#EEEEEE"),
            darkColors = mapOf("panel" to "#111111"),
            keycap = SkinStyle.Keycap(cornerRadius = 8.0, borderWidth = 1.0, shadow = "none"),
        )
        val decoded = AppearanceJsonMerge.decodeStyle(AppearanceJsonMerge.encodeStyle(style))
        assertEquals(style.colors, decoded.colors)
        assertEquals(style.darkColors, decoded.darkColors)
        assertEquals(8.0, decoded.keycap.cornerRadius!!, 0.0)
        assertEquals(1.0, decoded.keycap.borderWidth!!, 0.0)
    }

    @Test
    fun decode_ignoresUnknownKeys() {
        val element = buildJsonObject {
            put("colors", buildJsonObject { put("panel", "#FFFFFF") })
            put("futureField", "ignored")
        }
        val decoded = AppearanceJsonMerge.decodeStyle(element)
        assertEquals("#FFFFFF", decoded.colors["panel"])
        assertTrue(decoded.validate().isEmpty())
    }
}
