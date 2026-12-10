// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.icon

import com.jobeen.hime.input.keyboard.key.KeyboardAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-H3 守门（虎鹅对照 M-3）：出厂空格键须按 `keys.space` 绘制主题图标。
 * 槽位侧早已就绪（`slotFor(SpaceAction) == "keys.space"`），断点在视图侧：
 * 空格键是 `TextKeyView`（无 `applyThemeIcon`），建键只对 `ImageKeyView`
 * 调主题图标。修法：`TextKeyView` 加主题图标能力（画图标时藏方案名文本，
 * 清除时恢复），建键对两类视图都调。
 */
class SpaceKeyThemeIconTest {

    @Test fun spaceAction_resolvesToKeysSpaceSlot() {
        assertEquals("keys.space", KeyIconSlotMap.slotFor(KeyboardAction.SpaceAction))
    }

    @Test fun textKeyView_hasApplyThemeIcon_hidingMainText() {
        val source = mainSource("input/keyboard/key/KeyView.kt")
        val textSection = source.substringAfter("class TextKeyView(")
        assertTrue(textSection.contains("fun applyThemeIcon"))
        assertTrue(textSection.contains("fun clearThemeIcon"))
        assertTrue(textSection.contains("mainText.visibility"))
        assertTrue(textSection.contains("themeIconShown"))
    }

    @Test fun buildKey_appliesThemeIconToTextKeyView() {
        val source = mainSource("input/keyboard/impl/BaseKeyboard.kt")
        assertTrue(source.contains("is TextKeyView"))
        val section = source.substringAfter("private fun applyKeyThemeIcon")
        assertTrue(section.substringBefore("\n    private fun").contains("TextKeyView"))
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
