package com.jobeen.hime.skin.frontend

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrontendFullTest {
    @Test fun defaultPaletteFromPackageResources() {
        // resources.arsc 品牌色（default/night 两配置坐实值）
        assertEquals(0xFF6F4A3A.toInt(), DefaultPalette.LIGHT.primary)
        assertEquals(0xFFFFF8F6.toInt(), DefaultPalette.LIGHT.surface)
        assertEquals(0xFF211A17.toInt(), DefaultPalette.LIGHT.onSurface)
        assertEquals(0xFFF5DCCF.toInt(), DefaultPalette.LIGHT.primaryContainer)
        assertEquals(0xFFE9BBA6.toInt(), DefaultPalette.DARK.primary)
        assertEquals(0xFF191210.toInt(), DefaultPalette.DARK.surface)
        assertEquals(0xFFF1DFD8.toInt(), DefaultPalette.DARK.onSurface)
        // 内置静态默认色（dex 反汇编常量坐实）
        assertEquals(0xFFFAFAFA.toInt(), ThemeOverrides.DEFAULT_LIGHT.keyboardColor)
        assertEquals(0xFF4285F4.toInt(),
            ThemeOverrides.DEFAULT_LIGHT.colorsFor("ACTION").background)
        assertEquals(0xFFE1E1E1.toInt(),
            ThemeOverrides.DEFAULT_LIGHT.colorsFor("FUNCTION").background)
        assertEquals(0xFFD2E3FC.toInt(), ThemeOverrides.DEFAULT_LIGHT.candidateHighlightColor)
        assertEquals(0xFF2D2D2D.toInt(), ThemeOverrides.DEFAULT_DARK.keyboardColor)
        assertEquals(0xFF5E97F6.toInt(), ThemeOverrides.DEFAULT_DARK.accentColor)
        assertEquals(0xFF3D4A6B.toInt(), ThemeOverrides.DEFAULT_DARK.candidateHighlightColor)
    }

    @Test fun builtinIconsExtracted() {
        for (id in listOf("schema", "deploy", "settings", "clipboard", "text_services",
            "keyboard_tools", "hide_keyboard", "theme", "size", "split_keyboard",
            "shift", "backspace", "enter", "voice")) {
            val icon = BuiltinIcons.forId(id)
            assertNotNull("icon $id", icon)
            assertTrue(icon!!.paths.isNotEmpty())
            assertTrue(icon.viewport > 0f)
        }
        assertNull(BuiltinIcons.forId("no_such_icon"))
    }

    @Test fun iconArtworkSvgXml() {
        val svg = IconArtwork.parse(
            """svg:<svg viewBox="0 0 24 24"><path d="M1 2 L3 4 Z" fill="#FF0000"/></svg>""",
        )!!
        assertEquals(24f, svg.viewport)
        assertEquals("M1 2 L3 4 Z", svg.paths[0].pathData)
        assertEquals(0xFFFF0000.toInt(), svg.paths[0].fillColor)
        val xml = IconArtwork.parse(
            """xml:<vector xmlns:android="http://schemas.android.com/apk/res/android"
               android:viewportWidth="48" android:viewportHeight="48">
               <path android:pathData="M0 0 H48" android:strokeColor="#00FF00"
                     android:strokeWidth="2"/></vector>""",
        )!!
        assertEquals(48f, xml.viewport)
        assertEquals(0xFF00FF00.toInt(), xml.paths[0].strokeColor)
        assertEquals(2f, xml.paths[0].strokeWidth)
        assertNull(IconArtwork.parse("plain-name"))
    }

    @Test fun keyImageSpecKinds() {
        assertEquals(KeyImageSpec.Kind.COLOR, KeyImageSpec.parse("#112233")!!.kind)
        assertEquals(0xFF112233.toInt(), KeyImageSpec.parse("#112233")!!.color)
        assertEquals(KeyImageSpec.Kind.FILE, KeyImageSpec.parse("bg/key.png")!!.kind)
        assertEquals(KeyImageSpec.Kind.ARTWORK,
            KeyImageSpec.parse("""svg:<svg viewBox="0 0 1 1"><path d="M0 0"/></svg>""")!!.kind)
        assertNull(KeyImageSpec.parse(""))
        assertNull(KeyImageSpec.parse(null))
    }

    @Test fun soundEffectInference() {
        assertEquals(SoundEffectKind.SPACEBAR,
            SoundEffectKind.forKey(JSONObject("""{"ref":"rime.space"}""")))
        assertEquals(SoundEffectKind.DELETE,
            SoundEffectKind.forKey(JSONObject("""{"ref":"rime.BackSpace"}""")))
        assertEquals(SoundEffectKind.RETURN,
            SoundEffectKind.forKey(JSONObject("""{"ref":"rime.Return"}""")))
        assertEquals(SoundEffectKind.STANDARD,
            SoundEffectKind.forKey(JSONObject("""{"ref":"rime.a"}""")))
        assertEquals(SoundEffectKind.DELETE,
            SoundEffectKind.forKey(JSONObject("""{"ref":"rime.a","soundEffect":"DELETE"}""")))
    }

    @Test fun pluginCapabilitiesAndAuthorization() {
        assertTrue("editor.read_text" in PluginCapabilities.ALL)
        assertTrue("clipboard.read" in PluginCapabilities.ALL)
        assertTrue("network.request" in PluginCapabilities.ALL)
        assertTrue("service.invoke" in PluginCapabilities.ALL)
        val auth = PluginAuthorization()
        auth.declare("p1", listOf("editor.read_text", "clipboard.read"))
        assertFalse(auth.isGranted("p1", "editor.read_text")) // 默认未授权
        assertTrue(auth.grant("p1", "editor.read_text"))
        assertTrue(auth.isGranted("p1", "editor.read_text"))
        assertFalse(auth.grant("p1", "network.request")) // 未声明不可授
        auth.revoke("p1", "editor.read_text")
        assertFalse(auth.isGranted("p1", "editor.read_text"))
        assertEquals(listOf("clipboard.read", "editor.read_text"), auth.missing("p1"))
    }

    @Test fun pluginDefinitionAndServiceRegistry() {
        val def = PluginDefinition.parse(JSONObject(
            """{"id":"demo","name":"Demo","version":"1",
               "capabilities":["editor.read_text"],
               "apps":[{"id":"hello","label":"Hello"}],
               "services":[{"id":"svc.echo","version":1,"label":"Echo",
                 "inputSchema":{"type":"object","required":["text"],
                   "properties":{"text":{"type":"string"}}}}]}""",
        ))!!
        assertEquals("demo", def.id)
        assertEquals(listOf("hello"), def.apps.map { it.id })
        assertEquals("js.hello", def.apps[0].command)
        val reg = PluginServiceRegistry()
        assertTrue(reg.register("demo", def.services[0]) { input ->
            JSONObject().put("echo", input.optString("text"))
        })
        assertFalse(reg.register("demo", def.services[0]) { it }) // 重复注册拒绝
        val ok = reg.call("demo", "svc.echo", 1, JSONObject("""{"text":"hi"}"""))
        assertEquals("hi", (ok as PluginServiceRegistry.Result.Ok).output.optString("echo"))
        assertTrue(reg.call("demo", "svc.echo", 1, JSONObject("{}"))
            is PluginServiceRegistry.Result.Invalid) // 缺必填字段
        assertTrue(reg.call("demo", "svc.nope", 1, JSONObject("{}"))
            is PluginServiceRegistry.Result.NotRegistered)
        assertTrue(reg.call("demo", "svc.echo", 2, JSONObject("""{"text":"x"}"""))
            is PluginServiceRegistry.Result.NotRegistered) // 版本不符
    }

    @Test fun aiEditProtocol() {
        val resp = AiEditProtocol.parseResponse(
            """{"message":"done","operations":[{"op":"update_key"}]}""",
        )!!
        assertEquals("done", resp.message)
        assertEquals(1, resp.operations!!.length())
        assertNull(resp.read)
        val read = AiEditProtocol.parseResponse(
            """{"message":"","operations":[],"read":{"keys":["a","b"],
               "capabilityNames":["appCommands"]}}""",
        )!!
        assertEquals(listOf("a", "b"), read.read!!.keys)
        assertEquals(listOf("appCommands"), read.read!!.capabilityNames)
        // 超限 read 拒绝（keys>24）
        val many = (1..25).joinToString(",") { "\"k$it\"" }
        assertNull(AiEditProtocol.parseResponse(
            """{"message":"","operations":[],"read":{"keys":[$many]}}"""))
        assertNull(AiEditProtocol.parseResponse("not json"))
        val session = AiEditProtocol.Session()
        repeat(6) { assertTrue(session.nextReadRound()) }
        assertFalse(session.nextReadRound()) // 最多 6 轮 read
    }

    @Test fun clipboardTokenizer() {
        assertEquals(listOf("你", "好", "world", "123", "!"),
            ClipboardTokenizer.tokenize("你好 world 123!"))
        assertEquals(emptyList<String>(), ClipboardTokenizer.tokenize("   "))
    }

    @Test fun adjustStateClamps() {
        assertEquals(0.9f, AdjustState.clampHeightPercent(2f))
        assertEquals(0.1f, AdjustState.clampHeightPercent(0f))
        assertEquals(0.5f, AdjustState.clampSplitRatio(0.5f))
        assertEquals(0.8f, AdjustState.clampSplitRatio(1f))
        assertEquals(0.2f, AdjustState.clampSplitRatio(0f))
    }

    @Test fun candidateGridBatching() {
        val style = CandidateStyle()
        assertTrue(CandidateGridModel.shouldLoadMore(
            loaded = 60, visibleEnd = 55, hasMore = true, style = style))
        assertFalse(CandidateGridModel.shouldLoadMore(
            loaded = 60, visibleEnd = 10, hasMore = true, style = style))
        assertFalse(CandidateGridModel.shouldLoadMore(
            loaded = 60, visibleEnd = 59, hasMore = false, style = style))
        assertEquals(8, CandidateGridModel.columnsForWidth(800, 100))
        assertEquals(1, CandidateGridModel.columnsForWidth(50, 100))
    }
}
