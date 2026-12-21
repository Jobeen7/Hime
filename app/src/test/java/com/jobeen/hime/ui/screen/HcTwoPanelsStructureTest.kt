// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.ui.screen

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** 双选卡结构守门：两栏等高、标签独立行、未选边框走主题分隔色。 */
class HcTwoPanelsStructureTest {
    @Test fun structure() {
        val f = File("src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt")
        assertTrue(f.isFile)
        val s = f.readText()
        val block = s.substringAfter("fun HcTwoPanels").substringBefore("fun HcSingleRowCard")
        assertTrue(block.contains("IntrinsicSize.Min"))
        assertTrue(block.contains("fillMaxHeight"))
        assertTrue(block.contains("prismColors.separator"))
        // 标签独立行：标签渲染在内容行之后的两栏标签行内居中
        assertTrue(block.contains("textAlign = TextAlign.Center"))
    }

    @Test fun singleRowCardWholeRowClickable() {
        val f = File("src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/jobeen/hime/ui/screen/SettingsControls.kt")
        val s = f.readText()
        val block = s.substringAfter("fun HcSingleRowCard").substringBefore("fun HcDropdownText")
        assertTrue(block.contains("onClick: (() -> Unit)?"))
    }
}
