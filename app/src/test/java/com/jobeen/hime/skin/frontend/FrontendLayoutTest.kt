package com.jobeen.hime.skin.frontend

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FrontendLayoutTest {
    @Test fun themeColorsParseAlphaFirst() {
        assertEquals(0x80FF0000.toInt(), ThemeOverrides.parseColor("#80FF0000"))
        assertEquals(0xFF00FF00.toInt(), ThemeOverrides.parseColor("#00FF00"))
        assertNull(ThemeOverrides.parseColor("red"))
        assertNull(ThemeOverrides.parseColor(null))
    }

    @Test fun bundledLayoutAssetPresent() {
        val roots = listOf(File("app/src/main/assets/frontend"), File("src/main/assets/frontend"))
        val dir = roots.firstOrNull { it.isDirectory }
        assertTrue("frontend assets missing", dir != null)
        val layout = File(dir, "layouts/default.json").readText()
        assertTrue(layout.contains(".keyboard-layout"))
        assertTrue(layout.contains("\"numpad\""))
        val popup = File(dir, "popups/default.json").readText()
        assertTrue(popup.contains(".popup-profile"))
    }

    @Test fun toolbarDefaultMatchesPackage() {
        val cfg = ToolbarConfig.DEFAULT
        assertEquals(
            listOf("schema", "deploy", "settings", "clipboard", "text_services",
                "keyboard_tools", "rime_switches", "hide_keyboard"),
            cfg.main,
        )
        assertEquals(listOf("theme", "size", "one_hand", "split_keyboard"), cfg.expanded)
    }

    @Test fun toolbarConfigParses() {
        val cfg = ToolbarConfig.parse(
            """{"type":"hime.toolbar","version":1,"main":["schema","hide_keyboard"],
               "expanded":["theme"],
               "buttons":{"mine":{"id":"mine","label":"M","click":{"type":"app","command":"copy"}}},
               "containers":{"keyboard_tools":{"id":"keyboard_tools","contents":["theme"],"popup":true}},
               "builtinContainerPopups":["keyboard_tools"],"pins":["schema"]}""",
        )!!
        assertEquals(listOf("schema", "hide_keyboard"), cfg.main)
        assertEquals("M", cfg.buttons.getValue("mine").label)
        assertEquals(listOf("theme"), cfg.containers.getValue("keyboard_tools").contents)
        assertTrue(cfg.containers.getValue("keyboard_tools").popup)
        assertEquals(listOf("schema"), cfg.pins)
    }

    @Test fun appCommandsRegistryComplete() {
        assertEquals(47, AppCommands.ALL.size)
        assertEquals("symbols", AppCommands.resolve("switch_symbols")?.name)
        assertEquals("keyboard_layout", AppCommands.resolve("layout_picker")?.name)
        assertEquals("floating_keyboard", AppCommands.resolve("floating")?.name)
        assertEquals("voice", AppCommands.resolve("voice_toggle")?.name)
        assertEquals(listOf("left", "right", "up", "down"),
            AppCommands.resolve("editor_select_step")?.argumentValues)
        assertNull(AppCommands.resolve("no_such_command"))
    }

    @Test fun candidateAndPopupStyleDefaults() {
        val c = CandidateStyle()
        assertEquals(40, c.heightDp); assertEquals(18f, c.textSizeSp)
        assertEquals(10f, c.commentTextSizeSp); assertEquals(12, c.cornerRadiusDp)
        assertEquals(240, c.expandedLoadAheadDp); assertEquals(60, c.expandedBatchSize)
        val p = PopupMenuStyle()
        assertEquals(1.2f, p.focusedTextScale); assertEquals(44, p.minCellSizeDp)
        assertEquals(22, p.itemCornerRadiusDp); assertEquals(5, p.outerPaddingDp)
    }

    @Test fun themeOverridesFullFields() {
        val doc = LayoutDocument.parse(
            """{"type":"hime.keyboard-layout","keys":{},"layouts":{"default":{"sections":[]}},
               "theme":{"light":{"keyboardColor":"#112233","candidateBarColor":"#445566",
               "candidateHighlightColor":"#778899","popupBackgroundColor":"#AABBCC",
               "keyTypes":{"LETTER":{"textColor":"#010203","backgroundColor":"#040506",
               "pressedColor":"#070809","borderColor":"#0A0B0C"}}}}}""",
        )!!
        val th = ThemeOverrides.fromDocument(doc, dark = false)
        assertEquals(0xFF112233.toInt(), th.keyboardColor)
        assertEquals(0xFF445566.toInt(), th.candidateBarColor)
        assertEquals(0xFF778899.toInt(), th.candidateHighlightColor)
        assertEquals(0xFFAABBCC.toInt(), th.popupBackgroundColor)
        assertEquals(0xFF0A0B0C.toInt(), th.colorsFor("LETTER").border)
    }

    @Test fun definitionsActionsMacrosIcons() {
        val doc = LayoutDocument.parse(
            """{"type":"hime.keyboard-layout","keys":{},
               "definitions":{"keys":{},"actions":{"editor.copy":{"type":"app","command":"copy"}},
               "macros":{"cp":["editor.copy",{"type":"app","command":"paste"}]},
               "icons":{"mine":"svg:<svg/>"}},
               "layouts":{"default":{"sections":[]}}}""",
        )!!
        assertEquals("copy", doc.definitions.actions.getValue("editor.copy").optString("command"))
        assertEquals(2, doc.definitions.macros.getValue("cp").length())
        assertEquals("svg:<svg/>", doc.definitions.icons["mine"])
    }

    @Test fun builtinKeysComplete() {
        val doc = LayoutDocument.parse(
            """{"type":"hime.keyboard-layout","keys":{},"layouts":{"default":{"sections":[]}}}""",
        )!!
        assertEquals("Sel", doc.builtinKey("hime.SelectAll")!!.optString("label"))
        assertEquals("select_all",
            doc.builtinKey("hime.SelectAll")!!.optJSONObject("tap")!!.optString("command"))
        assertEquals("Paste", doc.builtinKey("hime.Paste")!!.optString("label"))
        assertEquals(";", doc.builtinKey("rime.semicolon")!!.optString("label"))
        assertEquals("?", doc.builtinKey("rime.Question")!!.optString("label"))
    }

    @Test fun symbolsCatalogParses() {
        val cat = SymbolsCatalog.parse(
            """{"type":"hime.symbols","multiLine":true,"groups":[
               {"names":{"zh":"标点","en":"Punct"},"symbols":["!","?"]}]}""",
        )!!
        assertTrue(cat.multiLine)
        assertEquals("标点", cat.groups[0].name("zh"))
        assertEquals(listOf("!", "?"), cat.groups[0].symbols)
    }

    @Test fun layoutEditingOperations() {
        val base = """{"type":"hime.keyboard-layout","keys":{},
          "layouts":{"default":{"sections":[{"type":"rows","rows":[[{"ref":"rime.a"},{"ref":"rime.b"}]]}]}}}"""
        val ops = org.json.JSONArray(
            """[{"op":"update_key","path":{"layout":"default","section":0,"row":0,"key":0},
                "fields":{"label":"A","weight":1.5}},
               {"op":"insert_row","layout":"default","section":0,"at":1,"row":[{"ref":"rime.c"}]},
               {"op":"set_definition","category":"actions","name":"x",
                "value":{"type":"app","command":"copy"}},
               {"op":"update_layout_settings","layout":"default","fields":{"sidePaddingDp":6}}]""",
        )
        val out = LayoutEditing.applyOperations(base, ops)!!
        val doc = LayoutDocument.parse(out)!!
        val rows = doc.layouts.getValue("default").optJSONArray("sections")!!
            .optJSONObject(0).optJSONArray("rows")!!
        assertEquals(2, rows.length())
        assertEquals("A", rows.optJSONArray(0).optJSONObject(0).optString("label"))
        assertEquals(6.0, doc.layouts.getValue("default").optDouble("sidePaddingDp"), 0.0)
        assertTrue(doc.definitions.actions.containsKey("x"))
        // 超限与非法操作拒绝
        assertNull(LayoutEditing.applyOperations(base,
            org.json.JSONArray("""[{"op":"delete_row","layout":"default","section":0,"row":0}]""")))
        assertNull(LayoutEditing.applyOperations(base,
            org.json.JSONArray("""[{"op":"bogus"}]""")))
    }
}
