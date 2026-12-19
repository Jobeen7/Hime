// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-U6 接线守门：桌面图标两处写须分胜负——外观页显式选择获胜。
 * 图标主题应用时，若用户已在外观页显式选过桌面图标，不覆写；
 * `clearActive` 只在当前桌面图标确由本主题所设时才重置回默认。
 * （`LauncherIcon` 需 Context／PackageManager，JVM 单测跑不了行为
 * 测试，本批以接线扫描守门；真机验收以 Lee 为准。）
 */
class DesktopIconWiringTest {

    @Test fun launcherIcon_tracksExplicitChoice() {
        val source = mainSource("ui/theme/LauncherIcon.kt")
        assertTrue(source.contains("isExplicit("))
        assertTrue(source.contains("explicit"))
    }

    @Test fun applyTheme_doesNotOverwriteExplicitChoice() {
        val source = mainSource("skin/icon/IconThemeManager.kt")
        val body = source.substringAfter("fun applyTheme(context: Context, theme: HimeIconTheme, bundled: Boolean = false) {")
        assertTrue(body.substringBefore("\n    }\n").contains("isExplicit(context)"))
    }

    @Test fun clearActive_resetsOnlyWhenSetByThisTheme() {
        val source = mainSource("skin/icon/IconThemeManager.kt")
        val body = source.substringAfter("fun clearActive(context: Context) {")
        val block = body.substringBefore("\n    }\n")
        assertTrue(block.contains("activeTheme(context)"))
        assertTrue(block.contains("launcherIcon"))
        assertTrue(block.contains("getSelected(context)"))
    }

    @Test fun appearancePage_marksExplicitChoice() {
        // 桌面图标并入外观与主题页后，显式选择在该页标记。
        val source = mainSource("ui/screen/HimeThemeScreen.kt")
        assertTrue(
            source.contains(
                "LauncherIcon.setSelected(context, LauncherIcon.SLUGS[index], explicit = true)",
            ),
        )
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
