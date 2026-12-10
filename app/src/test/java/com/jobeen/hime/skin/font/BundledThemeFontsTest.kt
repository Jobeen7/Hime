// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.font

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置主题字体（C7）：4 套随包字体登记进加载清单。
 * 清单文件名与盘上文件名逐字一致（BL-1；`Yuanshu` 不在产品名扫查
 * 单一拒检表内，故登记取盘上名）。未知 id 一律落空（调用方回落默认字体）。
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
            "skin/bundled/fonts/Yuanshu-Fengchuihe.ttf",
            BundledThemeFonts.assetPathFor("fengchuihe"),
        )
        assertEquals(
            "skin/bundled/fonts/Yuanshu-Xiaohonghua.ttf",
            BundledThemeFonts.assetPathFor("xiaohonghua"),
        )
        assertEquals(
            "skin/bundled/fonts/Yuanshu-Zhijianshenghua.ttf",
            BundledThemeFonts.assetPathFor("zhijianshenghua"),
        )
        assertEquals(
            "skin/bundled/fonts/Yuanshu-Zuimoren.ttf",
            BundledThemeFonts.assetPathFor("zuimoren"),
        )
    }

    @Test fun assetFileNamesAreExactlyTheOnDiskNames() {
        // 只断言正向清单：文件名与盘上 4 个文件名逐字相等
        // （BL-1：登记名 == 盘上文件名，见 registeredFileNamesMatchAssetsDir）。
        assertEquals(
            setOf(
                "Yuanshu-Fengchuihe.ttf", "Yuanshu-Xiaohonghua.ttf",
                "Yuanshu-Zhijianshenghua.ttf", "Yuanshu-Zuimoren.ttf",
            ),
            BundledThemeFonts.FONTS.values.toSet(),
        )
        for (name in BundledThemeFonts.FONTS.values) {
            assertTrue(name.endsWith(".ttf"))
        }
    }

    @Test fun registeredFileNamesMatchAssetsDir() {
        // BL-1 守门：登记名须与盘上文件名逐字一致。登记与盘上脱节时
        // typeface() 读盘必失败、静默回落默认字体，旧测试只断言登记
        // 内部一致性、CI 全绿但功能已死——本断言直接比对真实资产目录。
        val dir = bundledFontsDir()
        val onDisk = dir.listFiles { f -> f.isFile && f.name.endsWith(".ttf") }
            ?.map { it.name }?.toSet().orEmpty()
        assertEquals(
            "登记名与盘上文件名不一致（登记 ${BundledThemeFonts.FONTS.values}，盘上 $onDisk）",
            onDisk,
            BundledThemeFonts.FONTS.values.toSet(),
        )
    }

    private fun bundledFontsDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "app/src/main/assets/skin/bundled/fonts")
            if (candidate.isDirectory) return candidate
            val alt = File(dir, "src/main/assets/skin/bundled/fonts")
            if (alt.isDirectory) return alt
            dir = dir.parentFile
        }
        throw IllegalStateException("bundled fonts assets dir not found")
    }

    @Test fun unknownIdResolvesToNull() {
        assertNull(BundledThemeFonts.assetPathFor("nope"))
        assertNull(BundledThemeFonts.assetPathFor(""))
        assertEquals(false, BundledThemeFonts.isKnown("nope"))
    }

    @Test fun lookupIsCaseInsensitive() {
        assertEquals(
            "skin/bundled/fonts/Yuanshu-Fengchuihe.ttf",
            BundledThemeFonts.assetPathFor("FengChuiHe"),
        )
        assertTrue(BundledThemeFonts.isKnown("XIAOHONGHUA"))
    }

    @Test fun displayNameIsFileStem() {
        assertEquals("Yuanshu-Fengchuihe", BundledThemeFonts.displayName("fengchuihe"))
        assertEquals("Yuanshu-Zuimoren", BundledThemeFonts.displayName("zuimoren"))
    }
}
