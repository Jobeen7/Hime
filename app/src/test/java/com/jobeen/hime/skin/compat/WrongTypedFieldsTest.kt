// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.compat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-F1 守门（报告 FMT-M1 失败测试草图）：错型 JSON 字段不抛异常。
 * 文件头承诺“解码失败的字段一律记入 issues，不抛异常”／
 * “不合规／超预算／非 JSON 返回 null”；现状是 `?.jsonPrimitive`／
 * `?.jsonArray` 在节点类型不符时抛 IllegalArgumentException。
 */
class WrongTypedFieldsTest {

    @Test fun layoutModel_wrongTypedNameAndRows_doNotThrow() {
        assertNull(LayoutModelJson.decode("""{"name":{},"rows":[]}""", "x"))
        assertNull(LayoutModelJson.decode("""{"rows":"x"}""", "x"))
    }

    @Test fun layoutModel_wrongTypedKeyFields_doNotThrow() {
        val decoded = LayoutModelJson.decode(
            """{"rows":[{"keys":[{"label":"q","width":[],"tap":null}]}]}""",
            "x",
        )
        assertNotNull(decoded)
        assertTrue(decoded!!.issues.isNotEmpty())
        assertTrue(decoded.model.rows.flatten().any { it.label == "q" })
    }

    @Test fun layoutModel_wrongTypedStyleOverrideValue_doNotThrow() {
        val decoded = LayoutModelJson.decode(
            """{"rows":[{"keys":[{"label":"q","styleOverrides":{"panel":[]}}]}]}""",
            "x",
        )
        assertNotNull(decoded)
        assertNull(decoded!!.model.rows.flatten().first().styleOverrides)
    }

    @Test fun crossDevice_wrongTypedFields_doNotThrow() {
        assertNull(
            CrossDeviceJson.decodeLayout(
                """{"id":"a","name":"b","input":{},"rows":"x"}""",
            ),
        )
        assertNull(
            CrossDeviceJson.decodeLayout(
                """{"id":{},"name":"b","input":{},"rows":[]}""",
            ),
        )
    }

    @Test fun layoutAction_wrongTypedKind_doNotThrow() {
        val tree = Json.parseToJsonElement("""{"kind":{},"value":"q"}""").jsonObject
        assertNull(LayoutActionJson.decode(tree))
        val noKind = Json.parseToJsonElement("""{"kind":[],"value":"q"}""").jsonObject
        assertNull(LayoutActionJson.decode(noKind))
    }

    @Test fun backgroundImagePresent_wrongTypedImage_doNotThrow() {
        val tree = Json.parseToJsonElement(
            """{"skin":{"variants":{"light":{"background":{"image":{}}}}}}""",
        ).jsonObject
        assertFalse(AppearanceJsonReader.backgroundImagePresent(tree))
    }
}
