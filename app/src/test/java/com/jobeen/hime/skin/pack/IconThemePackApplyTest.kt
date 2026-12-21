// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.pack

import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.toolbarOverridesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 随包图标主题选中应用：全文解析带图标映射，工具栏同义槽位全映射。 */
class IconThemePackApplyTest {

    private val bundledLike = """
        {
          "name": "示例",
          "author": "a",
          "version": 2,
          "thumbnail_svg": "<svg viewBox='0 0 32 32'></svg>",
          "icons": {
            "keys.emoji": "<svg viewBox='0 0 32 32'><circle cx='16' cy='16' r='8'/></svg>",
            "keys.symbols": "<svg viewBox='0 0 32 32'></svg>",
            "keys.quickphrase": "<svg viewBox='0 0 32 32'></svg>",
            "text_editor.select_all": "<svg viewBox='0 0 32 32'></svg>",
            "text_editor.copy": "<svg viewBox='0 0 32 32'></svg>",
            "text_editor.paste": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.clipboard": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.undo": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.redo": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.cursor_move": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.theme": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.ai_assistant": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.more": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.js_tools": "<svg viewBox='0 0 32 32'></svg>",
            "toolbar.chinese_conversion.traditional": "<svg viewBox='0 0 32 32'></svg>",
            "system.voice_input": "<svg viewBox='0 0 32 32'></svg>",
            "keys.backspace": "<svg viewBox='0 0 32 32'></svg>"
          }
        }
    """.trimIndent()

    @Test fun parseFullTheme_carriesEveryIcon() {
        val theme = IconThemeParser.parseFullTheme(bundledLike.toByteArray())
        assertTrue(theme != null)
        assertEquals("示例", theme!!.name)
        assertEquals(17, theme.icons.size)
        assertTrue(theme.icons.getValue("toolbar.clipboard").startsWith("<svg"))
    }

    @Test fun parseFullTheme_rejectsEmptyIcons() {
        assertNull(
            IconThemeParser.parseFullTheme(
                """{"name":"x","icons":{}}""".toByteArray(),
            ),
        )
        assertNull(IconThemeParser.parseFullTheme("not json".toByteArray()))
    }

    @Test fun toolbarOverrides_mapBundledSlotsToPool() {
        val theme = IconThemeParser.parseFullTheme(bundledLike.toByteArray())!!
        val overrides = toolbarOverridesOf(theme)
        // 出厂默认五项 + 常用池钮都须有图标，不许只剩同名三项。
        for (poolId in listOf(
            "emoji", "select_all", "copy", "paste", "clipboard",
            "symbol", "phrases", "voice", "cursor", "undo", "redo",
            "palette", "traditional_chinese", "command_panel", "assistant_panel",
        )) {
            assertTrue("missing toolbar override for $poolId", poolId in overrides)
        }
    }

    @Test fun toolbarOverrides_explicitPoolSlotWins() {
        val theme = HimeIconTheme(
            name = "t",
            icons = mapOf(
                "toolbar.emoji" to "explicit",
                "keys.emoji" to "synonym",
            ),
        )
        assertEquals("explicit", toolbarOverridesOf(theme)["emoji"])
    }
}
