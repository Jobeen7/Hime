// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.skin.layout

import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-F6 守门（报告 FMT-M7，决定书：改文档以合实现）：
 * `LayoutKeyModel.tap` 的文档曾称 null =“沿用出厂键行为”，但
 * 实现是按 label 文字上屏，且全仓核对后无任何 null tap 模型能到达
 * 构建器——8 个解码／读入点全部默认或丢弃（JSON/YAML/CrossDevice/
 * BDS/PackReader/CompatSpecs/AutoLayout/AppearanceJsonReader），
 * 预设要求非 null tap，唯一 null tap 产生点是编辑器空新建键
 * （LayoutEditorDraft.newKey），校验器（missing_tap）拦保存，
 * 无编辑器路径调 toKeyDefs；文档引用的 LayoutValidator.allowMissingTap
 * 在代码中不存在，也无“出厂键行为”运行时查找。故文档改成实现口径。
 */
class NullTapDocTest {

    @Test fun tapDoc_matchesImplementation() {
        val source = mainSource("skin/layout/LayoutModel.kt")
        assertFalse(source.contains("沿用出厂键行为"))
        assertFalse(source.contains("allowMissingTap"))
        assertTrue(source.contains("按 label 文字上屏"))
    }

    @Test fun nullTap_buildsLabelTextAction() {
        val model = LayoutModel(
            layoutId = "demo",
            name = "Demo",
            rows = listOf(
                listOf(
                    LayoutKeyModel(
                        stableId = "r0c0", label = "123", widthWeight = 1.0,
                        rowSpan = 1, alignSpanEnd = false,
                        tap = null,
                        swipeUp = null, swipeDown = null, longPress = null,
                    ),
                ),
            ),
        )
        val defs = LayoutKeyDefBuilder.toKeyDefs(model)
        val press = defs[0][0].behaviors.filterIsInstance<KeyDef.Behavior.Press>().single()
        assertEquals(KeyboardAction.KeySequenceAction("123"), press.action)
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
