// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 返回导航守卫（2026-12-12 装机报：主页直达 RIME 部署，返回落到
 * 输入方案父页列表而不是回主页）。
 *
 * 口径：从页签/搜索直达分段，返回即离开本页（回入口页签）；
 * 从父页列表点进分段，返回回父页列表；嵌套子页逐级退。
 */
class SectionBackNavTest {

    @Test
    fun directEntry_backFinishes_notParentList() {
        val nav = SectionBackStack(initialSection = "rime")
        assertEquals("rime", nav.current)
        assertTrue("直达分段返回应离开本页", nav.back())
    }

    @Test
    fun parentEntry_backReturnsToParentList() {
        val nav = SectionBackStack(initialSection = null)
        assertNull(nav.current)
        nav.open("rime")
        assertEquals("rime", nav.current)
        assertFalse("父页点进返回应回父页列表", nav.back())
        assertNull(nav.current)
        assertTrue("父页列表返回应离开本页", nav.back())
    }

    @Test
    fun nested_directEntry_popsStepwiseThenFinishes() {
        val nav = SectionBackStack(initialSection = "rime")
        nav.open("rime_assistant")
        assertFalse(nav.back())
        assertEquals("rime", nav.current)
        assertTrue(nav.back())
    }

    @Test
    fun nested_parentEntry_popsStepwiseToParentList() {
        val nav = SectionBackStack(initialSection = null)
        nav.open("smart_learning")
        nav.open("smart_learning_words")
        assertFalse(nav.back())
        assertEquals("smart_learning", nav.current)
        assertFalse(nav.back())
        assertNull(nav.current)
    }

    @Test
    fun saveRestore_keepsStack() {
        val nav = SectionBackStack(initialSection = null)
        nav.open("rime")
        nav.open("rime_assistant")
        val restored = SectionBackStack.restore(nav.save())
        assertEquals("rime_assistant", restored.current)
        assertFalse(restored.back())
        assertEquals("rime", restored.current)
        assertFalse(restored.back())
        assertNull(restored.current)
    }

    /** 七个父页宿主必须走共享返回栈，不许再写 section=null 式返回。 */
    @Test
    fun parentHosts_useSharedBackStack() {
        val hosts = listOf(
            "SchemaSettingsActivity",
            "PredictionSettingsActivity",
            "UserDictActivity",
            "ToolbarActivity",
            "ClipboardActivity",
            "AiActivity",
            "FilesActivity",
        )
        for (host in hosts) {
            val text = sourceText("app/src/main/java/com/jobeen/hime/ui/$host.kt")
            assertTrue("$host 须用 rememberSectionNav", text.contains("rememberSectionNav"))
            assertFalse(
                "$host 不许 section=null 式返回（直达会落父页列表）",
                text.contains("section = null"),
            )
        }
    }

    private fun sourceText(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        repeat(6) {
            val current = dir ?: return@repeat
            val candidate = File(current, relative)
            if (candidate.isFile) return candidate.readText()
            dir = current.parentFile
        }
        throw AssertionError("找不到 $relative")
    }
}
