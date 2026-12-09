// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A1b 登记核查：[ThemePackStore.BUNDLED_ICON_THEMES] 是硬编码清单
 * （不扫 assets 目录），落盘的图标主题文件不登记不会被加载。
 * 断言 14 套全在清单内：既有 5 套（按分支原样，含 sise）+ A1 新增 9 套。
 * 文件名与 id 一一对应、无重复。
 */
class ThemePackStoreIconThemesTest {

    @Test
    fun bundledIconThemes_containsAllFourteen() {
        val expected = listOf(
            "wuti.json" to "icon:wuti",
            "sise.json" to "icon:sise",
            "changri-jiangjin.json" to "icon:changri-jiangjin",
            "pulan.json" to "icon:pulan",
            "shuicai.json" to "icon:shuicai",
            "zhijianshenghua.json" to "icon:zhijianshenghua",
            "zuimoren.json" to "icon:zuimoren",
            "xiangsumengchong.json" to "icon:xiangsumengchong",
            "xiaobaihu.json" to "icon:xiaobaihu",
            "tangguomengwu.json" to "icon:tangguomengwu",
            "mitangcaihui.json" to "icon:mitangcaihui",
            "lingshipu.json" to "icon:lingshipu",
            "songniyiduoxiaohonghua.json" to "icon:songniyiduoxiaohonghua",
            "fengchuihe.json" to "icon:fengchuihe",
        )
        assertEquals(expected, ThemePackStore.BUNDLED_ICON_THEMES)
    }

    @Test
    fun bundledIconThemes_idsAreUniqueAndPrefixed() {
        val ids = ThemePackStore.BUNDLED_ICON_THEMES.map { it.second }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it.startsWith("icon:") })
        val files = ThemePackStore.BUNDLED_ICON_THEMES.map { it.first }
        assertEquals(files.size, files.toSet().size)
    }
}
