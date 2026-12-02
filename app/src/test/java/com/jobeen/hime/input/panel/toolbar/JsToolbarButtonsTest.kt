// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel.toolbar

import com.jobeen.hime.data.merge.JsPluginApp
import com.jobeen.hime.data.merge.JsPluginCatalog
import com.jobeen.hime.input.panel.PanelAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** F16：JS 工具栏插件入口进中央区按钮池。 */
class JsToolbarButtonsTest {

    private fun spec(id: String, apps: List<String>): JsPluginCatalog.Spec =
        JsPluginCatalog.Spec(
            id = id,
            label = id,
            version = "1.0.0",
            hosts = emptySet(),
            apps = apps.map { JsPluginApp(it, it, setOf("editor.commit")) },
            sourceName = "$id.js",
            importedAt = 1L,
        )

    @Test
    fun pluginActions_mapsAppsToActions() {
        val actions = ToolbarConfig.pluginActions(
            listOf(spec("upper-case", listOf("upper", "lower"))),
            room = 4,
        )
        assertEquals(
            listOf(
                PanelAction.JsPluginApp("js:upper-case", "upper"),
                PanelAction.JsPluginApp("js:upper-case", "lower"),
            ),
            actions,
        )
    }

    @Test
    fun pluginActions_roomCapsTotal() {
        val actions = ToolbarConfig.pluginActions(
            listOf(spec("a", listOf("x", "y", "z")), spec("b", listOf("p", "q"))),
            room = 2,
        )
        assertEquals(2, actions.size)
        assertEquals(PanelAction.JsPluginApp("js:a", "x"), actions[0])
        assertEquals(PanelAction.JsPluginApp("js:a", "y"), actions[1])
    }

    @Test
    fun pluginActions_zeroRoom_none() {
        assertTrue(ToolbarConfig.pluginActions(listOf(spec("a", listOf("x"))), room = 0).isEmpty())
        assertTrue(ToolbarConfig.pluginActions(listOf(spec("a", listOf("x"))), room = -1).isEmpty())
    }

    @Test
    fun pluginItems_stableIdsAndLabels() {
        val items = ToolbarConfig.pluginItems(
            listOf(JsPluginCatalog.ToolbarAppRef("js:upper-case", "upper", "转大写")),
            room = 4,
        )
        assertEquals(1, items.size)
        assertEquals("js:upper-case:upper", items.first().id)
        assertEquals("转大写", items.first().label)
        assertEquals(PanelAction.JsPluginApp("js:upper-case", "upper"), items.first().action)
    }

    @Test
    fun defaultPlusPlugins_fitMaxItems() {
        val room = ToolbarConfig.MAX_ITEMS - ToolbarConfig.DEFAULT_IDS.size
        assertEquals(4, room)
    }
}
