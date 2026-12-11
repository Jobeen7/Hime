// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-I9 接线守门：随机主题应用前须备份当前配色（`activateRandomTheme`
 * 内调 `ThemeStore.saveRandomBackup`）；皮肤页随机分组有“恢复上一次”行，
 * 有备份时可用，无备份时置灰。
 */
class RandomBackupWiringTest {

    @Test fun activateRandomTheme_backsUpBeforeApplying() {
        val source = mainSource("ui/screen/BuiltinThemeScreen.kt")
        assertTrue(source.contains("ThemeStore.saveRandomBackup("))
        val body = source.substringAfter("fun activateRandomTheme(")
        assertTrue(
            "备份须在应用随机主题前写入",
            body.substringBefore("UserThemePack.savePack").contains("saveRandomBackup("),
        )
    }

    @Test fun randomSection_hasRestoreRow() {
        val source = mainSource("ui/screen/BuiltinThemeScreen.kt")
        assertTrue(source.contains("random_theme_restore"))
        assertTrue(source.contains("restoreRandomBackup("))
    }

    private fun mainSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/jobeen/hime/$relative")
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found: $relative")
    }
}
