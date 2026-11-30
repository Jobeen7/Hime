// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

/**
 * 方案按键画像：一个输入方案的拼写器需要哪些键、属于哪种编码。
 * 布局按本画像与布局可发送的码做比对：26 键板覆盖不了的码不得
 * 被静默丢掉；折叠布局（9/14/18）只对音节型方案开放。
 *
 * 画像来源：方案预设目录（[SchemePresets]）的静态推导——
 * 拼音类方案按音节拼写，形码类方案按字根编码，笔画方案只有
 * 五个笔画码；未装外置包的预设只认目录给出的期望画像，不读
 * 磁盘方案文件（画像错了宁可保守地判不可折叠，不伪造）。
 */
data class SchemaKeyProfile(
    val kind: Kind,
    /** 拼写器需要的码，按声明顺序、无重复。 */
    val codes: List<String> = emptyList(),
    /** 笔画键（码 + 键面文案）；仅 [Kind.STROKES] 有值。 */
    val strokes: List<Stroke> = emptyList(),
    /**
     * [codes] 中仅分隔符/翻译前后缀/识别模式会用到的部分：布局
     * 可以没有它们；其余（拼写字母与声母）是布局必须能发送的。
     * null = 画像早于该拆分，未区分。
     */
    val optionalCodes: List<String>? = null,
) {
    enum class Kind {
        /** 按音节拼写（拼音、粤语拼音）：折叠 14/18/9 键布局可用。 */
        SYLLABIC,

        /** 一码一字根（五笔、仓颉）：只有逐码可达的布局可用。 */
        SHAPE_CODE,

        /** 少数笔画符号，码与键面文案由方案给定。 */
        STROKES,

        /** 无拼写器，或无法证明主翻译器是哪一个。 */
        UNKNOWN,
    }

    data class Stroke(
        val code: String,
        val label: String,
    )

    /** 折叠 14/18/9 键布局能否用于本方案。 */
    val allowsFolding: Boolean get() = kind == Kind.SYLLABIC
}
