// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * m6/m7：逐键上划赋值与上划提示字。
 * - m6：layout_26key.json 三套 rime 键盘（default／tiger_sentence／
 *   虎码）a=中英切换、e=表情、p=剪贴板、空格=次选上屏、回车=换行；
 *   s 保持原样（Hime 无脚本视图，不做脚本）；f/g/b/n 不动（回归锚）。
 * - m7：上划提示字读 `swipeUpLabel`，无则回落旧 `altLabel`
 *   （转换后布局的提示字旧口径全丢了）。
 */
class SwipeUpAssignmentsTest {

    private fun assetsRoot(): File {
        val candidates = listOf(
            File("app/src/main/assets"),
            File("src/main/assets"),
        )
        return candidates.firstOrNull { File(it, "skin/bundled/layouts").isDirectory }
            ?: throw AssertionError("layout pack assets dir missing (tried $candidates)")
    }

    private fun parse26Key(keyboardName: String): LayoutPack {
        val file = File(
            assetsRoot(),
            "${LayoutPackStore.LAYOUT_ASSET_DIR}/layout_26key.json",
        )
        val result = LayoutPackReader.parse(
            file.readBytes(),
            "pack-26key",
            "26键",
            "skin/bundled/layouts/layout_26key.json",
            keyboardName,
        )
        assertTrue("expected Ok for $keyboardName, got $result", result is LayoutPackResult.Ok)
        return (result as LayoutPackResult.Ok).pack
    }

    private fun keyByLabel(pack: LayoutPack, label: String) =
        pack.model.rows.flatten().first { it.label == label }

    private fun spaceKey(pack: LayoutPack) =
        pack.model.rows.flatten().first { it.tap is SkinAction.Command &&
            (it.tap as SkinAction.Command).action == WhitelistAction.SPACE }

    private fun returnKey(pack: LayoutPack) =
        pack.model.rows.flatten().first { it.tap is SkinAction.Command &&
            (it.tap as SkinAction.Command).action == WhitelistAction.ENTER }

    @Test
    fun `swipe up assignments follow source layout in all three rime keyboards`() {
        for (keyboardName in listOf("default", "tiger_sentence", "虎码")) {
            val pack = parse26Key(keyboardName)
            assertEquals(
                "a 上划应为中英切换 ($keyboardName)",
                SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE),
                keyByLabel(pack, "a").swipeUp,
            )
            assertEquals(
                "e 上划应为表情 ($keyboardName)",
                SkinAction.KeyboardType("emojis"),
                keyByLabel(pack, "e").swipeUp,
            )
            assertEquals(
                "p 上划应为剪贴板 ($keyboardName)",
                SkinAction.Command(WhitelistAction.HASH_SHOW_PASTEBOARD_VIEW),
                keyByLabel(pack, "p").swipeUp,
            )
            assertEquals(
                "空格上划应为次选上屏 ($keyboardName)",
                SkinAction.Command(WhitelistAction.HASH_SECOND_CANDIDATE),
                spaceKey(pack).swipeUp,
            )
            assertEquals(
                "回车上划应为换行 ($keyboardName)",
                SkinAction.Command(WhitelistAction.HASH_NEWLINE),
                returnKey(pack).swipeUp,
            )
            // s 保持原样：Hime 无脚本视图，不做脚本。
            assertEquals(
                "s 上划保持 tap [ ($keyboardName)",
                SkinAction.Text("["),
                keyByLabel(pack, "s").swipeUp,
            )
            // f/g/b/n 不动（回归锚）。
            assertEquals(
                "f 上划保持切符号 ($keyboardName)",
                SkinAction.KeyboardType("symbolic"),
                keyByLabel(pack, "f").swipeUp,
            )
            assertNull("g 上划保持未接 ($keyboardName)", keyByLabel(pack, "g").swipeUp)
            assertEquals(
                "b 上划保持切表情 ($keyboardName)",
                SkinAction.KeyboardType("emojis"),
                keyByLabel(pack, "b").swipeUp,
            )
            assertNull("n 上划保持未接 ($keyboardName)", keyByLabel(pack, "n").swipeUp)
        }
    }

    @Test
    fun `command step maps whitelist actions with value rules`() {
        // command 步骤走 fromFormatName + ValueRule（与 LayoutActionJson 同口径）。
        val pack = parse26Key("default")
        assertEquals(
            SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE),
            keyByLabel(pack, "a").swipeUp,
        )
    }

    @Test
    fun `rime sub-keyboard is selectable by dotted advertised name`() {
        // keyboardNames 登记为 rime.X；selectKeyboard 须认点分名，
        // 与裸名同口径（旧口径只认裸名对象套数组，点分名恒 no_keyboard）。
        val pack = parse26Key("rime.tiger_sentence")
        assertEquals(
            SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE),
            keyByLabel(pack, "a").swipeUp,
        )
    }

    @Test
    fun `swipe up label prefers swipeUpLabel and falls back to altLabel`() {
        // m7：芝士 q 键只有 swipeUpLabel（无 altLabel），旧口径读不到提示字。
        val zhishi = File(
            assetsRoot(),
            "${LayoutPackStore.LAYOUT_ASSET_DIR}/TextKeyboardLayout.芝士.json",
        )
        val result = LayoutPackReader.parse(
            zhishi.readBytes(),
            "pack-zhishi",
            "芝士",
            "skin/bundled/layouts/TextKeyboardLayout.芝士.json",
        )
        assertTrue("expected Ok for zhishi, got $result", result is LayoutPackResult.Ok)
        val zpack = (result as LayoutPackResult.Ok).pack
        assertEquals("1", keyByLabel(zpack, "q").secondaryLabel)
        // layout_26key.json 的 q 键只有 altLabel，回落口径仍读到。
        assertEquals("1", keyByLabel(parse26Key("default"), "q").secondaryLabel)
    }
}
