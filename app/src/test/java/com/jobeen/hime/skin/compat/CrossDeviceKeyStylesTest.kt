// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I7 守门：`CrossDeviceJson` 导出不得静默丢弃单键贴图样式
 * （`keyStyles`）。修法：wire 皮肤文档保留 `keyStyles` 节点（Hime
 * 自有扩展字段），`AppearanceJsonReader.decodeSkin` 同步解析——
 * 含 BDS 键面精灵图的皮肤经跨端 JSON 导出再导入，键面图保留。
 */
class CrossDeviceKeyStylesTest {

    private fun styleWithKeyStyles() = SkinStyle(
        // M-I7：顶层 colors 须用 COLOR_ROLES 内的角色名（decodeSkin 遇未知
        // 角色整文件拒收）；单键 values 是自由 map，不受角色表约束。
        colors = mapOf("key" to "#FF112233"),
        keyStyles = mapOf(
            "q" to SkinStyle.KeyFaceStyle(
                values = mapOf("keyBackgroundColor" to "#FF445566"),
                normalImage = SkinImageRef(file = "sheet1", image = "q"),
            ),
            "w" to SkinStyle.KeyFaceStyle(
                values = mapOf("keyBackgroundColor" to "#FF778899"),
                pressedImage = SkinImageRef(file = "sheet1", image = "w-pressed"),
            ),
        ),
    )

    @Test fun appearanceFromStyleRoundTripsKeyStyles() {
        val style = styleWithKeyStyles()
        val doc = CrossDeviceJson.appearanceFromStyle(style, "mi7", "M-I7 测试")
        val encoded = doc.encode()
        assertTrue("导出 JSON 应含 keyStyles 节点", "keyStyles" in Json.parseToJsonElement(encoded).jsonObject["skin"]!!.jsonObject)
        val decoded = CrossDeviceJson.decodeAppearance(encoded)
        assertNotNull("导出后再导入应可解码：$encoded", decoded)
        assertEquals(style.keyStyles, decoded!!.style.keyStyles)
    }

    @Test fun decodeAppearanceRoundTripsKeyStylesFromSourceTree() {
        val style = styleWithKeyStyles()
        val first = CrossDeviceJson.appearanceFromStyle(style, "mi7", "M-I7 测试")
        val second = CrossDeviceJson.decodeAppearance(first.encode())
        assertNotNull(second)
        val reencoded = second!!.encode()
        val back = CrossDeviceJson.decodeAppearance(reencoded)
        assertEquals(style.keyStyles, back!!.style.keyStyles)
    }

    @Test fun emptyKeyStyles_omitsNode() {
        val doc = CrossDeviceJson.appearanceFromStyle(
            SkinStyle(colors = mapOf("keyBackgroundColor" to "#FF112233")),
            "mi7", "M-I7 测试",
        )
        val skin = Json.parseToJsonElement(doc.encode()).jsonObject["skin"]!!.jsonObject
        assertNull("无单键样式时不写 keyStyles 节点", skin["keyStyles"])
    }
}
