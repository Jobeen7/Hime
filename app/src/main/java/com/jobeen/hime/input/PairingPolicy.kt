// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

/**
 * 符号成对决策（纯函数，可 JVM 单测；E09，Hime 原生实现）。
 *
 * 两套成对表（全角／半角）各自由独立开关控制，另有总开关；三开关
 * 均开时才成对。只作用于键盘按键提交（KeyActionListener 的
 * CommitAction），不作用于候选栏选词与皮肤字面提交（LiteralCommitAction
 * 必须保持字面精确）。括号类无前文要求；同形引号（" '）需前文为空
 * （行首）/空白/标点——字母数字（含中文）后不成对，避免把缩写、
 * 所有格的引号误成对；前文读不到时保守不成对。
 *
 * 右半边跳过：打右半边而光标后已是同一字符时不提交，只把光标右移
 * 一格，避免「（ → 补全 → 打内容 → 再打 ）」变成「（））」。
 *
 * 与来源方案的差异（均有意）：引号左右轮替是来源方案的 Rime 引号
 * token 路由，Hime 没有这条路，不移植，引号走本文件的「前文守卫」；
 * 右半边跳过在来源方案是开关（默认开），Hime 侧固定开启，不另设
 * 开关——三开关只对应总开关与全／半角两套（方案卡 E09 口径）。
 */
object PairingPolicy {

    /** 一次提交的处置方式。 */
    sealed interface Action {
        /** 原样提交。 */
        data object Pass : Action

        /** 不提交，只把光标右移一格。 */
        data object SkipRight : Action

        /** 提交 [text]，然后把光标左移一格（停在两符号之间）。 */
        data class Insert(val text: String) : Action
    }

    /** 半角成对表：开符号 → 闭符号。 */
    val HALF_WIDTH_PAIRS: Map<Char, Char> = mapOf(
        '(' to ')',
        '[' to ']',
        '{' to '}',
        '"' to '"',
        '\'' to '\'',
    )

    /** 全角成对表：开符号 → 闭符号。 */
    val FULL_WIDTH_PAIRS: Map<Char, Char> = mapOf(
        '（' to '）',
        '［' to '］',
        '｛' to '｝',
        '《' to '》',
        '〈' to '〉',
        '「' to '」',
        '『' to '』',
        '\u3010' to '\u3011',
        '〔' to '〕',
        '〖' to '〗',
        '“' to '”',
        '‘' to '’',
    )

    /** 同形引号（开闭同一字符，需前文守卫）。 */
    private val QUOTES = setOf('"', '\'')

    /** 所有可作「右半边」的字符。 */
    private val RIGHT_HALVES: Set<Char> =
        (HALF_WIDTH_PAIRS.values + FULL_WIDTH_PAIRS.values).toSet()

    fun isQuote(opener: Char): Boolean = opener in QUOTES

    fun isRightHalf(ch: Char): Boolean = ch in RIGHT_HALVES

    /**
     * 开符号对应的成对文本（如 "(" → "()"）；非开符号、或所属套的
     * 开关关闭时返回 null。
     */
    fun pairText(opener: Char, halfWidth: Boolean = true, fullWidth: Boolean = true): String? {
        val closer = when {
            halfWidth && opener in HALF_WIDTH_PAIRS -> HALF_WIDTH_PAIRS.getValue(opener)
            fullWidth && opener in FULL_WIDTH_PAIRS -> FULL_WIDTH_PAIRS.getValue(opener)
            else -> return null
        }
        return "$opener$closer"
    }

    /**
     * @param text 本次提交的文本（仅单字符开符号／右半边可成对或跳过）。
     * @param settings 三开关（总开关／半角／全角）。
     * @param beforeCursor 光标前 1 字（getTextBeforeCursor 结果）：
     * null = 读取失败（引号类保守不成对）；"" = 行首（可成对）。
     * @param afterCursor 光标后 1 字（getTextAfterCursor 结果）：
     * null = 读取失败（右半边不跳过）。
     */
    fun decide(
        text: String,
        settings: SymbolPairingSettings,
        isComposing: Boolean,
        isPassword: Boolean,
        beforeCursor: String?,
        afterCursor: String?,
    ): Action {
        if (!settings.enabled || isComposing || isPassword) return Action.Pass
        if (text.length != 1) return Action.Pass
        val ch = text[0]
        // 右半边重复：后面已经有一个一样的，就只把光标挪过去。
        // 这一步要在「补全」之前判断，否则同形引号会一直往后长。
        if (ch in RIGHT_HALVES) {
            val inHalfSet = ch in HALF_WIDTH_PAIRS.values
            val inFullSet = ch in FULL_WIDTH_PAIRS.values
            val setEnabled = (inHalfSet && settings.halfWidth) ||
                (inFullSet && settings.fullWidth)
            if (setEnabled && afterCursor != null && afterCursor.length == 1 &&
                afterCursor[0] == ch
            ) {
                return Action.SkipRight
            }
        }
        val pair = pairText(ch, settings.halfWidth, settings.fullWidth)
            ?: return Action.Pass
        if (ch in QUOTES) {
            if (beforeCursor == null) return Action.Pass
            if (beforeCursor.isNotEmpty()) {
                val prev = beforeCursor.last()
                if (prev.isLetterOrDigit()) return Action.Pass
            }
        }
        return Action.Insert(pair)
    }
}
