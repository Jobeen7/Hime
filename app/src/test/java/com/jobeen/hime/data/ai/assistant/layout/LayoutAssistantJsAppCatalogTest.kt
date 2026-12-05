/* SPDX-License-Identifier: Apache-2.0 */

package com.jobeen.hime.data.ai.assistant.layout

import com.jobeen.hime.data.merge.JsPluginApp
import com.jobeen.hime.data.merge.JsPluginCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JS 应用目录测试（来源 LayoutAssistantJsAppCatalogTest 的 Hime 版）。
 *
 * 来源按语音插件 Spec 取应用；Hime 版按 [JsPluginCatalog.Spec]
 * （已导入＋内置预设同一批）取应用，命令即工具栏既有命令
 * `js.<appId>`。安全口径相同：脚本不可读／无应用的插件不进
 * 目录、指纹含脚本摘要、id 撞车丢弃、身份检查不重读脚本。
 */
class LayoutAssistantJsAppCatalogTest {

    private fun spec(
        id: String,
        apps: List<JsPluginApp>,
        version: String = "1",
        hosts: Set<String> = emptySet(),
        sourceName: String = "imported:$id",
    ) = JsPluginCatalog.Spec(
        id = id,
        label = "Plugin $id",
        version = version,
        hosts = hosts,
        apps = apps,
        sourceName = sourceName,
        importedAt = 0L,
    )

    private fun capture(
        specs: List<JsPluginCatalog.Spec>,
        scripts: Map<String, String>,
    ): LayoutAssistantJsAppCatalog = LayoutAssistantJsAppCatalog.capture(
        providers = { specs },
        readScript = { scripts[it.id] },
    )

    @Test
    fun onlyCurrentWellFormedAppPairsWithReadableScriptsBecomeBindable() {
        val formatter = spec("formatter", listOf(JsPluginApp("format", "Format", emptySet())))
        val silent = spec("silent", listOf(JsPluginApp("hush", "Hush", emptySet())))
        val empty = spec("empty", emptyList())
        val catalog = capture(
            listOf(formatter, silent, empty),
            mapOf("formatter" to "foxy.plugin.register({})", "empty" to "x"),
        )
        assertEquals(listOf("js.format"), catalog.actions.map { it.id })
        val action = catalog.actions.single()
        assertEquals("formatter", action.pluginId)
        assertEquals("format", action.appId)
        assertEquals("Format", action.label)
        assertEquals("Plugin formatter", action.pluginLabel)
        assertTrue(action.sourceFingerprint.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun equalStableIdsStillCarryDifferentScriptSourceAndPermissionFingerprints() {
        val a = spec("p", listOf(JsPluginApp("go", "Go", emptySet())), version = "1")
        val b = spec("p", listOf(JsPluginApp("go", "Go", emptySet())), version = "2")
        val first = capture(listOf(a), mapOf("p" to "script-one")).actions.single()
        val second = capture(listOf(b), mapOf("p" to "script-two")).actions.single()
        assertNotEquals(first.sourceFingerprint, second.sourceFingerprint)
        assertEquals(first.id, second.id)
    }

    @Test
    fun capturedCatalogIdentityDetectsRemovalAndSourceSwitchWithoutReadingScriptAgain() {
        val specs = mutableListOf(
            spec("formatter", listOf(JsPluginApp("format", "Format", emptySet()))),
        )
        var reads = 0
        val catalog = LayoutAssistantJsAppCatalog.capture(
            providers = { specs.toList() },
            readScript = { reads++; "script-body" },
        )
        assertTrue(catalog.isCurrent())
        assertEquals(1, reads)
        // 身份检查不重读脚本。
        assertTrue(catalog.isCurrent())
        assertEquals(1, reads)
        specs.clear()
        assertFalse(catalog.isCurrent())
    }

    @Test
    fun duplicateStablePairsCannotAuthorizeAnAmbiguousAppBinding() {
        val first = spec("one", listOf(JsPluginApp("go", "Go One", emptySet())))
        val second = spec("two", listOf(JsPluginApp("go", "Go Two", emptySet())))
        val catalog = capture(listOf(first, second), mapOf("one" to "s1", "two" to "s2"))
        assertEquals(emptyList<LayoutAssistantJsAppAction>(), catalog.actions)
    }
}
