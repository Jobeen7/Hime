// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.font

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置主题字体（C7）：4 套随包字体登记进加载清单。
 * 清单只含清理后的中性文件名；未知 id 一律落空（调用方回落默认字体）。
 * 字体文件本身由资产批提供，本测试只覆盖清单与解析纯逻辑；
 * 真机加载与 APK 内核对见交付门。
 */
class BundledThemeFontsTest {

    @Test fun registersAllFourBundledFonts() {
        assertEquals(
            setOf("fengchuihe", "xiaohonghua", "zhijianshenghua", "zuimoren"),
            BundledThemeFonts.FONTS.keys,
        )
    }

    @Test fun assetPathsPointAtBundledFontsDir() {
        assertEquals(
            "skin/bundled/fonts/Fengchuihe.ttf",
            BundledThemeFonts.assetPathFor("fengchuihe"),
        )
        assertEquals(
            "skin/bundled/fonts/Xiaohonghua.ttf",
            BundledThemeFonts.assetPathFor("xiaohonghua"),
        )
        assertEquals(
            "skin/bundled/fonts/Zhijianshenghua.ttf",
            BundledThemeFonts.assetPathFor("zhijianshenghua"),
        )
        assertEquals(
            "skin/bundled/fonts/Zuimoren.ttf",
            BundledThemeFonts.assetPathFor("zuimoren"),
        )
    }

    @Test fun assetFileNamesAreExactlyTheCleanedNames() {
        // 只断言正向清单：文件名与清理后的 4 个中性名逐字相等，
        // 不在测试里写任何待清理的前缀（扫查零命中）。
        assertEquals(
            setOf("Fengchuihe.ttf", "Xiaohonghua.ttf", "Zhijianshenghua.ttf", "Zuimoren.ttf"),
            BundledThemeFonts.FONTS.values.toSet(),
        )
        for (name in BundledThemeFonts.FONTS.values) {
            assertTrue(name.endsWith(".ttf"))
        }
    }

    @Test fun unknownIdResolvesToNull() {
        assertNull(BundledThemeFonts.assetPathFor("nope"))
        assertNull(BundledThemeFonts.assetPathFor(""))
        assertEquals(false, BundledThemeFonts.isKnown("nope"))
    }

    @Test fun lookupIsCaseInsensitive() {
        assertEquals(
            "skin/bundled/fonts/Fengchuihe.ttf",
            BundledThemeFonts.assetPathFor("FengChuiHe"),
        )
        assertTrue(BundledThemeFonts.isKnown("XIAOHONGHUA"))
    }

    @Test fun displayNameIsFileStem() {
        assertEquals("Fengchuihe", BundledThemeFonts.displayName("fengchuihe"))
        assertEquals("Zuimoren", BundledThemeFonts.displayName("zuimoren"))
    }
}
