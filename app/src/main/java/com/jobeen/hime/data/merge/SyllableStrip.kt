// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

/**
 * 音节条模型（纯函数）：把当前组字串切为音节，供键盘上方的音节条显示。
 *
 * 形态为横向一条、每段一个音节、有组字才显示、无组字隐藏；但 Hime 没有引擎下发的音节选项卡
 * （引擎的选拼音动作是空实现，点选无处可发），故本条只做显示、
 * 不可点选；切分走 Hime 自有的 [SyllableSegmenter]（标准音节表
 * 最长匹配），不依赖引擎分词。
 * 组字串里已确认的汉字不成音节：只取其中的字母段（ü 按 Hime
 * 拼写归一为 v），逐段切分后拼接；无字母段时返回空表（条隐藏）。
 */
object SyllableStrip {

    /** 组字串 → 待显示音节段；空表 = 条隐藏。 */
    fun segmentsFor(joinedPreedit: String): List<String> {
        if (joinedPreedit.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        val run = StringBuilder()
        fun flush() {
            if (run.isEmpty()) return
            out.addAll(SyllableSegmenter.segment(run.toString()))
            run.clear()
        }
        for (ch in joinedPreedit) {
            when {
                ch in 'a'..'z' -> run.append(ch)
                ch == 'ü' -> run.append('v')
                else -> flush()
            }
        }
        flush()
        return out
    }

    /** 条是否显示：至少一段。 */
    fun visible(segments: List<String>): Boolean = segments.isNotEmpty()
}
