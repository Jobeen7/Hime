// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.data

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * D17：offline flavor 冒烟测试——离线包的联网关闭除 Manifest
 * remove 外无任何 Kotlin 分支（旧 offlineDisablesNetwork() 恒返
 * true 且零生产调用，已删），故直接断言 flavor 产物本身：
 * offline Manifest 移除 INTERNET 权限，且 build.gradle 仍声明
 * offline flavor。路径兼容两种单测工作目录（模块目录／仓库根）。
 */
class OfflineFlavorTest {
    private fun offlineManifest(): File {
        val direct = File("src/offline/AndroidManifest.xml")
        if (direct.isFile) return direct
        return File("app/src/offline/AndroidManifest.xml")
    }

    private fun buildGradle(): File {
        val direct = File("build.gradle.kts")
        if (direct.isFile) return direct
        return File("app/build.gradle.kts")
    }

    @Test fun offlineManifestRemovesInternetPermission() {
        val manifest = offlineManifest()
        assertTrue("offline Manifest 缺失：${manifest.path}", manifest.isFile)
        val text = manifest.readText()
        assertTrue(text.contains("android.permission.INTERNET"))
        assertTrue(text.contains("tools:node=\"remove\""))
    }

    @Test fun offlineFlavorDeclared() {
        val gradle = buildGradle()
        assertTrue("build.gradle.kts 缺失：${gradle.path}", gradle.isFile)
        assertTrue(gradle.readText().contains("create(\"offline\")"))
    }
}
