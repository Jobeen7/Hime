// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.keyboard.window

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BL-6 回归：图标主题切换须即时生效。
 * `keyIconResolver` 是每键盘实例一次的 `by lazy`，键盘实例被
 * KeyboardStateManager 单例缓存复用；切图标主题只写偏好
 * （skin_library / active_icon_theme），服务侧经监听转发到
 * KeyboardWindowView.onConfigChanged——此处若无分支，已建键盘
 * 的键面图标直到进程重建才变。
 *
 * 主机单测无法实例化窗口与服务（无 Robolectric），故用源码扫描
 * 口径（沿 BuiltinThemeScreenStringsTest 既有做法）钉死接线：
 * onConfigChanged 有图标主题键分支，且走 force 刷新路
 * （scheduleRefreshDisplaySettings → refreshColors → 重建键盘，
 * 新实例的 lazy 解析器绑定新主题）；不走普通配色路
 * （scheduleRefreshColors 会被“配色未变”门控整份挡下）。
 */
class IconThemeSwitchWiringTest {

    @Test fun iconThemeKeyRoutesToForcedRefresh() {
        val source = windowViewSource()
        assertTrue(
            "onConfigChanged 缺图标主题分支（BL-6）：切图标主题后已建键盘不刷新",
            source.contains("SkinLibraryPrefs.KEY_ACTIVE_ICON_THEME") &&
                source.contains(
                    "SkinLibraryPrefs.KEY_ICON_THEME_REVISION -> scheduleRefreshDisplaySettings()",
                ),
        )
        assertFalse(
            "图标主题分支走了普通配色路：配色未变会被门控挡下，键盘不重建",
            source.contains(
                "SkinLibraryPrefs.KEY_ACTIVE_ICON_THEME -> scheduleRefreshColors()",
            ),
        )
    }

    @Test fun iconThemeKeyIsPublic() {
        val source = skinLibraryPrefsSource()
        assertTrue(
            "KEY_ACTIVE_ICON_THEME 须是公开常量（onConfigChanged 分支引用它）",
            source.contains("const val KEY_ACTIVE_ICON_THEME"),
        )
        assertFalse(
            "KEY_ACTIVE_ICON_THEME 仍是私有常量，onConfigChanged 分支无法引用",
            source.contains("private const val KEY_ACTIVE_ICON_THEME"),
        )
    }

    @Test fun optionPreferenceListenerFollowsWindowLifecycle() {
        val source = windowViewSource()
        val attached = source.indexOf("override fun onAttachedToWindow()")
        val detached = source.indexOf("override fun onDetachedFromWindow()")
        assertTrue("窗口缺少 attach 生命周期入口", attached >= 0)
        assertTrue("窗口缺少 detach 生命周期入口", detached > attached)

        val attachedBody = source.substring(attached, detached)
        assertTrue(
            "窗口重新挂载时必须注册选项偏好监听，否则复用窗口后切换方案不刷新",
            attachedBody.contains("registerOptionPrefsListener()"),
        )

        val detachedBody = source.substring(detached)
        assertTrue(
            "窗口销毁时必须注销选项偏好监听，避免泄漏与重复刷新",
            detachedBody.contains("unregisterOptionPrefsListener()"),
        )
        assertTrue(
            "选项偏好监听必须触发异步状态刷新",
            source.contains("OptionsApplier.isOptionDependency(key)") &&
                source.contains("refreshOptionStateAsync()"),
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
