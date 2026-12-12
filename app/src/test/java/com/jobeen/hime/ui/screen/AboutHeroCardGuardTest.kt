// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 关于页顶部大卡删除守卫（2026-12-12）：logo＋应用名＋简介大卡整删，
 * 版本号改设置卡内小行（标题「版本」＋右侧灰字，点按检查更新保留）。
 * 页签版与深链版两份同口径。
 */
class AboutHeroCardGuardTest {

    @Test fun heroCardRemovedFromBothAboutPages() {
        for (file in listOf("AboutTabContent.kt", "AboutScreen.kt")) {
            val source = read("src/main/java/com/jobeen/hime/ui/screen/$file")
            assertFalse("$file 仍有大卡 logo", source.contains("ic_about_logo"))
            assertFalse("$file 仍有大卡简介", source.contains("about_description_text"))
            assertFalse("$file 仍有旧版本号药丸", source.contains("about_version_pill"))
        }
    }

    @Test fun versionRowRetainedInSettingsCard() {
        for (file in listOf("AboutTabContent.kt", "AboutScreen.kt")) {
            val source = read("src/main/java/com/jobeen/hime/ui/screen/$file")
            assertTrue("$file 缺版本行标题", source.contains("R.string.about_version_title"))
            assertTrue("$file 缺版本号灰字", source.contains("R.string.about_version_value"))
            assertTrue("$file 版本行点按检查更新须保留", source.contains("checkUpdate()"))
        }
    }

    private fun read(relative: String): String {
        val root = resolveModuleRoot()
        val file = File(root, relative)
        assertTrue("$relative not found under $root", file.isFile)
        return file.readText()
    }

    private fun resolveModuleRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/ui/screen/AboutTabContent.kt").isFile) return dir
            dir = dir.parentFile
        }
        throw IllegalStateException("module root not found")
    }
}
