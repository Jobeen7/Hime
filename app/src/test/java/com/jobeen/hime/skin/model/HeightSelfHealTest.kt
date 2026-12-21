// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.model

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.window.resolveHeightPercent
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 已落盘旧转换包高度自愈（真机 .29 截图：键盘铺满全屏、底行被截、
 * 左侧整列空白）：旧换算把键盘面 pt 按 216pt=100 写成约 97 的
 * heightPercent 落盘，升级只改新导入转换、旧包不刷新。消费与
 * 解析两端必须自愈，不得要求删包重导。
 */
class HeightSelfHealTest {

    @Test fun legacyThemeHeightHealsOnParse() {
        // 旧包主题档 97.2（210pt/216）→ 新口径总高占比约 32.7。
        val tiers = KeyboardHeightTiers.parse(
            JsonUtil.lenient.parseToJsonElement("""{"heightPercent": 97.2}"""),
        )
        val pct = tiers!!.portrait!!
        assertTrue("portrait=$pct", pct in 30.0..36.0)
    }

    @Test fun legacyLayoutHeightHealsOnDecode() {
        // 旧包布局文件同值 97.2，解码即自愈（布局档优先于主题档）。
        val decoded = LayoutModelJson.decode(
            """{"name":"x","heightPercent":97.2,"rows":[{"keys":[
                {"stableId":"a","label":"q","width":1.0,
                 "tap":{"kind":"text","value":"q"}}]}]}""",
            "x",
        )
        val pct = decoded!!.model.heightPercent!!
        assertTrue("heightPercent=$pct", pct in 30.0..36.0)
    }

    @Test fun consumerClampsPortraitToSliderDomain() {
        // 任一来源的异常竖屏值不得超过竖屏滑杆域上限 50，
        // 否则条区+内边距叠加后整卡超屏、底行被截。
        assertEquals(50, resolveHeightPercent(97, null, null, false, 24, 44))
        assertEquals(50, resolveHeightPercent(null, 118, null, false, 24, 44))
        assertEquals(70, resolveHeightPercent(118, null, null, true, 24, 44))
        // 正常值原样通过。
        assertEquals(33, resolveHeightPercent(33, null, null, false, 24, 44))
    }

    @Test fun symbolCollectionKeyBecomesSidePanel() {
        // 左侧符号集合键（空标签、跨 3 行）必须建成侧栏外观喂符号项，
        // 不得渲染成整列空白键面。
        val model = LayoutModel(
            layoutId = "demo",
            name = "Demo",
            rows = listOf(
                listOf(
                    LayoutKeyModel(
                        stableId = "t9SymbolsCollection", label = "",
                        widthWeight = 0.18, rowSpan = 3, alignSpanEnd = false,
                        tap = SkinAction.Command(WhitelistAction.NONE),
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                    LayoutKeyModel(
                        stableId = "a", label = "ABC",
                        widthWeight = 0.82, rowSpan = 1, alignSpanEnd = false,
                        tap = SkinAction.Text("2"),
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                ),
            ),
        )
        val defs = LayoutKeyDefBuilder.toKeyDefs(model)
        val appearance = defs[0][0].appearance
        assertTrue(
            "appearance=$appearance",
            appearance is KeyDef.Appearance.SidePannel,
        )
        assertEquals(3, (appearance as KeyDef.Appearance.SidePannel).rowSpan)
    }
}
