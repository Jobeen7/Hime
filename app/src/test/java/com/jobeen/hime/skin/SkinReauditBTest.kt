// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.panel.PanelAction
import com.jobeen.hime.input.panel.toolbar.ToolbarConfig
import com.jobeen.hime.skin.icon.TOOLBAR_SLOT_CANDIDATES
import com.jobeen.hime.skin.image.SceneryKeycaps
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.pack.SkinBundleArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 皮肤再核查 B 组行为测试：随机主题动作、风景键帽、整套包音效、GIF 判定。 */
class SkinReauditBTest {

    @Test fun randomThemeIsToolbarPoolActionWithIconSlot() {
        val item = ToolbarConfig.item("random_theme")
        assertNotNull(item)
        assertEquals(PanelAction.RandomTheme, item!!.action)
        assertTrue(
            TOOLBAR_SLOT_CANDIDATES["random_theme"].orEmpty()
                .contains("toolbar.random_theme"),
        )
    }

    private fun textKey(label: String, action: KeyboardAction, width: Float = 0.1f) = KeyDef(
        KeyDef.Appearance.Text(label, 22f, percentWidth = width),
        setOf(KeyDef.Behavior.Press(action)),
    )

    @Test fun sceneryKeycapsAssignPerKeyMaterials() {
        val rows = listOf(
            listOf(
                textKey("Q", KeyboardAction.KeyCodeAction('q'.code)),
                textKey(",", KeyboardAction.CommitAction(",")),
                textKey("空格", KeyboardAction.SpaceAction, width = 0.4f),
                textKey("⌫", KeyboardAction.BackspaceAction),
                textKey("↵", KeyboardAction.ReturnAction()),
                textKey("⇧", KeyboardAction.CapsAction),
                textKey("中/英", KeyboardAction.LangSwitchAction),
                textKey("123", KeyboardAction.LayoutSwitchAction("num")),
            ),
        )
        val out = SceneryKeycaps.applyToRows(rows, "scenery/black_gold.png")
        val ids = out[0].map { it.appearance.skinImageAssetId }
        assertEquals(
            listOf(
                "scenery/black-gold/q.png",
                "scenery/black-gold/comma.png",
                "scenery/black-gold/space.png",
                "scenery/black-gold/delete.png",
                "scenery/black-gold/enter.png",
                "scenery/black-gold/shift.png",
                "scenery/black-gold/mode.png",
                // v0.0.1.34：布局切换键（?123）同为模式键，补 mode
                // 键帽，不再留深色块（旧断言钉 null 已随行为更新）。
                "scenery/black-gold/mode.png",
            ),
            ids,
        )
        // 非风景背景原样返回同一对象（零开销、不误伤普通主题）。
        assertTrue(SceneryKeycaps.applyToRows(rows, "user/bg.png") === rows)
        assertTrue(SceneryKeycaps.applyToRows(rows, null) === rows)
        // 已有逐键贴图的键不被风景键帽覆盖。
        val preset = textKey("a", KeyboardAction.KeyCodeAction('a'.code))
        preset.appearance.skinImageAssetId = "custom/a.png"
        val kept = SceneryKeycaps.applyToRows(
            listOf(listOf(preset)), "scenery/moon_sea.png",
        )
        assertEquals("custom/a.png", kept[0][0].appearance.skinImageAssetId)
    }

    @Test fun bundleCarriesKeySoundFiles() {
        val stream = SkinReauditBTest::class.java
            .getResourceAsStream("/bundled-themes/minimal-light.json")
        assertNotNull(stream)
        val theme = stream!!.readBytes().toString(Charsets.UTF_8)
            .replace(
                "\"isDark\": false",
                "\"isDark\": false, \"keySounds\": {\"click\": \"sounds/click.wav\"}",
            ).toByteArray(Charsets.UTF_8)
        val bytes = SkinBundleArchive.export(
            SkinBundleArchive.Components(
                name = "音效整套",
                lightThemeJson = theme,
                sounds = mapOf("sounds/click.wav" to byteArrayOf(1, 2, 3)),
            ),
        )
        assertNotNull(bytes)
        val bundle = SkinBundleArchive.import(bytes!!)
        assertNotNull(bundle)
        assertTrue(
            bundle!!.sounds["sounds/click.wav"]!!.contentEquals(byteArrayOf(1, 2, 3)),
        )
        // 主题引用了音效但包里没带文件：导出拒收，不静默丢。
        assertNull(
            SkinBundleArchive.export(
                SkinBundleArchive.Components(
                    name = "音效整套",
                    lightThemeJson = theme,
                ),
            ),
        )
        // 包里带了主题没引用的孤儿音效：拒收。
        assertNull(
            SkinBundleArchive.export(
                SkinBundleArchive.Components(
                    name = "音效整套",
                    lightThemeJson = theme,
                    sounds = mapOf(
                        "sounds/click.wav" to byteArrayOf(1),
                        "sounds/orphan.wav" to byteArrayOf(2),
                    ),
                ),
            ),
        )
    }

    @Test fun gifAssetDetection() {
        assertTrue(SkinImageStoreLogic.isGifAsset("user_background/abc.gif"))
        assertTrue(SkinImageStoreLogic.isGifAsset("x.GIF"))
        assertTrue(!SkinImageStoreLogic.isGifAsset("x.png"))
        assertTrue(!SkinImageStoreLogic.isGifAsset("gif"))
    }
}
