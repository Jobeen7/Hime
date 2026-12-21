// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 皮肤第一批 D 组：布局编辑逐键选图标槽链路。
 * 选择（编辑器写 iconSlot）→ 落盘（LayoutModelJson 往返）→
 * 解析（decode 读回模型）→ 渲染装配（LayoutKeyDefBuilder 写进
 * KeyDef.skinIconSlot，渲染层显式槽优先于动作映射）。
 */
class IconSlotChainTest {

    private fun key(iconSlot: String?) = LayoutKeyModel(
        stableId = "k1",
        label = ",",
        widthWeight = 0.1,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = SkinAction.Text(","),
        swipeUp = null,
        swipeDown = null,
        longPress = null,
        iconSlot = iconSlot,
    )

    @Test fun iconSlotRoundTripsThroughLayoutJson() {
        val model = LayoutModel("l1", "测试", listOf(listOf(key("keys.comma"))))
        val text = LayoutModelJson.encode(model)
        assertTrue(text.contains("\"iconSlot\":\"keys.comma\""))
        val decoded = LayoutModelJson.decode(text, "l1")!!.model
        assertEquals("keys.comma", decoded.rows[0][0].iconSlot)
    }

    @Test fun iconSlotClearRemovesField() {
        val withSlot = LayoutModel("l1", "测试", listOf(listOf(key("keys.comma"))))
        val baseTree = kotlinx.serialization.json.Json.parseToJsonElement(
            LayoutModelJson.encode(withSlot),
        ) as kotlinx.serialization.json.JsonObject
        val cleared = LayoutModel("l1", "测试", listOf(listOf(key(null))))
        val text = LayoutModelJson.encode(cleared, baseTree)
        val decoded = LayoutModelJson.decode(text, "l1")!!.model
        assertNull(decoded.rows[0][0].iconSlot)
    }

    @Test fun builderCarriesIconSlotIntoKeyDef() {
        val model = LayoutModel(
            "l1", "测试",
            listOf(
                listOf(
                    key("keys.comma"),
                    key(null).copy(
                        stableId = "k2",
                        label = "删除",
                        tap = SkinAction.Command(WhitelistAction.DELETE),
                    ),
                ),
            ),
        )
        val defs = LayoutKeyDefBuilder.toKeyDefs(model)
        assertEquals("keys.comma", defs[0][0].skinIconSlot)
        assertNull(defs[0][1].skinIconSlot)
    }

    @Test fun pickerSlotsAreKnownSlots() {
        // 编辑器槽选择器词表 = KEY_SLOTS，每项都须是已知槽前缀，
        // 否则选了也过不了图标主题校验。
        for (slot in HimeIconTheme.KEY_SLOTS) {
            assertTrue(slot, HimeIconTheme.isKnownSlot(slot))
        }
    }
}
