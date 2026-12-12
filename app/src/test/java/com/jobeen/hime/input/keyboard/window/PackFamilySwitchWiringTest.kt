// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 包家族皮肤切换须即时生效（2026-12-12 装机报：切包后键盘不变）。
 * 切包只写偏好（skin_library / active_pack_family），服务侧经监听
 * 转发到 KeyboardWindowView.onConfigChanged——此处若无分支，
 * 已建键盘直到进程重建才换板。诊断包证据：解析后主题已是
 * pack:chat-green-dark，键盘仍旧样。
 *
 * 主机单测无法实例化窗口与服务，故用源码扫描口径钉死接线
 * （沿 IconThemeSwitchWiringTest 既有做法）：onConfigChanged
 * 有包家族键分支且走配色刷新路（包主题配色不同于当前主题，
 * 普通路的“配色未变”门控不会挡）。
 */
class PackFamilySwitchWiringTest {

    @Test fun packFamilyKeyRoutesToColorRefresh() {
        val source = windowViewSource()
        assertTrue(
            "onConfigChanged 缺包家族分支：切包后已建键盘不刷新",
            source.contains("SkinLibraryPrefs.KEY_ACTIVE_PACK_FAMILY"),
        )
    }

    @Test fun packFamilyKeyIsPublic() {
        val source = skinLibraryPrefsSource()
        assertTrue(
            "KEY_ACTIVE_PACK_FAMILY 须是公开常量（onConfigChanged 分支引用它）",
            source.contains("const val KEY_ACTIVE_PACK_FAMILY"),
        )
        assertFalse(
            "KEY_ACTIVE_PACK_FAMILY 仍是私有常量，onConfigChanged 分支无法引用",
            source.contains("private const val KEY_ACTIVE_PACK_FAMILY"),
        )
    }

    private fun windowViewSource(): String {
        val root = resolveModuleRoot()
        val file = File(
            root,
            "src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt",
        )
        assertTrue("KeyboardWindowView.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun skinLibraryPrefsSource(): String {
        val root = resolveModuleRoot()
        val file = File(
            root,
            "src/main/java/com/jobeen/hime/skin/library/SkinLibraryPrefs.kt",
        )
        assertTrue("SkinLibraryPrefs.kt not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(
                    dir,
                    "src/main/java/com/jobeen/hime/input/keyboard/window/KeyboardWindowView.kt",
                ).isFile
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
