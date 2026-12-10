// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.input.panel.component

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M-R1：候选选中色两路分裂——主题包 `preferredCandidateTextColor`
 * 写进 `PanelColors.selectedCandidateText`，横条高亮用它，展开网格
 * 首位只读 `preferredText`（主题包从不写）→ 网格首位不变。
 * 修法：网格首位文字色 = `preferredText ?: selectedCandidateText`
 *（外观层／编辑器显式设的首选色优先；未设时取主题选中色）。
 *
 * M-Y4 复核结论（不删四槽）：决定书称四槽“全 null 缺省、本轮所读
 * 文件内零赋值”，全树复核不成立——`preferredBackground` 由外观层
 * `AppearanceStyleMapping.kt:70`（role "selected"）与编辑器
 * `SkinColorRoles.kt:228-230`（HILITED_CANDIDATE_*）供值，横条／
 * 网格／预览三处消费；它是“首选（第 1 个候选）”档，与单通道的
 * `selectedCandidateText`（高亮候选文字色）不是同一概念。删除会
 * 删掉外观层与编辑器的首选着色能力，故只修 M-R1 网格回落，并在
 * PanelColors 头注钉死两档的区分。
 */
class CandidateGridFirstRowColorTest {

    @Test fun preferredNull_fallsBackToSelectedCandidateText() {
        assertEquals(
            0xFF112233.toInt(),
            gridFirstRowTextColor(preferredText = null, selectedCandidateText = 0xFF112233.toInt()),
        )
    }

    @Test fun preferredSet_winsOverSelectedCandidateText() {
        assertEquals(
            0xFF445566.toInt(),
            gridFirstRowTextColor(preferredText = 0xFF445566.toInt(), selectedCandidateText = 0xFF112233.toInt()),
        )
    }

    @Test fun selectedDefaultsToCandidateText_noVisualChange() {
        // 主题未设选中色时 selectedCandidateText == candidateText，首位与常态同色。
        assertEquals(
            0xFF778899.toInt(),
            gridFirstRowTextColor(preferredText = null, selectedCandidateText = 0xFF778899.toInt()),
        )
    }

    @Test fun updateColors_wiresFirstRowThroughFallback() {
        val source = File(
            resolveMainRoot(),
            "input/panel/component/CandidateGridView.kt",
        ).readText()
        assertTrue(
            "网格首位文字色应经 gridFirstRowTextColor 回落到 selectedCandidateText",
            source.contains("preferredText = gridFirstRowTextColor(pc.preferredText, pc.selectedCandidateText)"),
        )
    }

    private fun resolveMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "src/main/java/com/jobeen/hime/input/panel/component/CandidateGridView.kt").isFile) {
                return File(dir, "src/main/java/com/jobeen/hime")
            }
            dir = dir.parentFile
        }
        throw IllegalStateException("module main root not found")
    }
}
