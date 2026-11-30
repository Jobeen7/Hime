// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.layout

import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction

/**
 * 附加布局预设（C21，P1）。
 *
 * 键表来源：v0.2.0（473fc2f）`core/layout/.../BuiltinLayouts.kt`
 * （`kana12`/`zhuyin41`/`cangjie26`/`romaji26`）的键面数据——
 * 只取键表本身（键帽字符与发送码的配对），按 Hime 原生
 * [LayoutModel] 重写；不引对方的布局类型、引擎分支与输入逻辑。
 *
 * 接入方式：[LayoutModel] 预设，经 `custom:<id>` 由通用布局键盘
 * （[LayoutKeyDefBuilder] → GenericLayoutKeyboard，与自创布局
 * 同一条构建/渲染/手势路径）渲染；切换见布局切换板第二行与
 * 布局编辑器的附加布局组。
 *
 * 口径（仅作布局，不含输入逻辑）：
 * - 注音 41 键：键帽为注音符号，点按喂引擎 ASCII 码（与源实现
 *   同口径）；注音输入引擎本身已剔除（F04b），未装注音方案时
 *   按键只进组字、不出注音候选。
 * - 仓颉 26 键：键帽为仓颉字根、角标为字母，点按喂字母码；
 *   仓颉方案未装时同理只进组字。
 * - 罗马字 26 键：QWERTY 字母行 + `ー` 键（喂 `-` 码，长音符
 *   走方案自身的标点处理，与源实现同口径）。
 * - 假名 12 键：无假名引擎，行键点按字面提交该假名（源实现
 *   的行内 flick／连打目标改由长按菜单承载）；`小゛゜` 键点按
 *   提交浊点 `゛`、长按提交半浊点 `゜`，完整的前字变音修饰
 *   需假名引擎，本项不做；`あ/A` 键暂以中英切换近似（完整
 *   假名／罗马字模式切换同样需假名引擎）。
 * - 四套的控制行与源实现一致：布局键开布局切换板、🌐 键切
 *   系统输入法；假名板无独立控制行，两条侧栏并入第 5 行。
 */
object ExtraLayouts {

    const val ZHUYIN41_ID = "zhuyin41"
    const val CANGJIE26_ID = "cangjie26"
    const val ROMAJI26_ID = "romaji26"
    const val KANA12_ID = "kana12"

    /** 注音 41 键：四行注音帽（37 符 + 4 声调）+ 退格 + 控制行。 */
    val zhuyin41: LayoutModel
        get() = LayoutModel(
            layoutId = ZHUYIN41_ID,
            name = "注音 41 键",
            rows = listOf(
                codeRow(1, "ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ", "1234567890-"),
                codeRow(2, "ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ", "qwertyuiop"),
                codeRow(3, "ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ", "asdfghjkl;"),
                codeRow(4, "ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ", "zxcvbnm,./") + listOf(
                    key("r4c11", "⌫", SkinAction.Command(WhitelistAction.DELETE)),
                ),
                controlsRow(5),
            ),
        )

    /** 仓颉 26 键：三行字根帽（角标字母）+ 控制行。 */
    val cangjie26: LayoutModel
        get() = LayoutModel(
            layoutId = CANGJIE26_ID,
            name = "仓颉 26 键",
            rows = listOf(
                radicalRow(1, "手田水口廿卜山戈人心", "qwertyuiop"),
                radicalRow(2, "日尸木火土竹十大中", "asdfghjkl"),
                radicalRow(3, "重難金女月弓一", "zxcvbnm"),
                controlsRow(4),
            ),
        )

    /** 罗马字 26 键：QWERTY 三行，第二行末附 `ー` 键 + 控制行。 */
    val romaji26: LayoutModel
        get() = LayoutModel(
            layoutId = ROMAJI26_ID,
            name = "罗马字 26 键",
            rows = listOf(
                codeRow(1, "qwertyuiop", "qwertyuiop"),
                codeRow(2, "asdfghjklー", "asdfghjkl-"),
                codeRow(3, "zxcvbnm", "zxcvbnm"),
                controlsRow(4),
            ),
        )

    /** 假名 12 键：4 行 × 3 列假名格 + 底行 + 并入侧栏的控制行。 */
    val kana12: LayoutModel
        get() = LayoutModel(
            layoutId = KANA12_ID,
            name = "假名 12 键",
            rows = listOf(
                kanaRow(1, listOf("あ" to "a", "か" to "ka", "さ" to "sa")),
                kanaRow(2, listOf("た" to "ta", "な" to "na", "は" to "ha")),
                kanaRow(3, listOf("ま" to "ma", "や" to "ya", "ら" to "ra")),
                listOf(
                    key(
                        "r4c1", "小゛゜",
                        SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "゛"),
                        longPress = listOf(
                            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "゜"),
                        ),
                    ),
                    key(
                        "r4c2", "わ",
                        SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "わ"),
                    ),
                    key(
                        "r4c3", "、。?!",
                        SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "、"),
                        longPress = listOf(
                            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "。"),
                            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "？"),
                            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "！"),
                        ),
                    ),
                ),
                listOf(
                    key("r5c1", "←", SkinAction.Command(WhitelistAction.CURSOR_LEFT)),
                    key(
                        "r5c2", "記号",
                        SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "Symbol"),
                    ),
                    key("r5c3", "あ/A", SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)),
                    key("r5c4", "🌐", SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)),
                    key("r5c5", "⌫", SkinAction.Command(WhitelistAction.DELETE)),
                    key(
                        "r5c6", "空格",
                        SkinAction.Command(WhitelistAction.SPACE),
                        widthWeight = 2.0,
                    ),
                    key("r5c7", "⏎", SkinAction.Command(WhitelistAction.ENTER)),
                ),
            ),
        )

    /** 全部附加布局预设（注册顺序即切换板与编辑器列表的展示顺序）。 */
    val all: List<LayoutModel>
        get() = listOf(zhuyin41, cangjie26, romaji26, kana12)

    fun byId(id: String): LayoutModel? = all.firstOrNull { it.layoutId == id }

    /** 控制行（源实现四套共用）：布局／🌐／空格／⌫／⏎。 */
    private fun controlsRow(row: Int): List<LayoutKeyModel> = listOf(
        key(
            "r${row}c1", "布局",
            SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "layoutSwitch"),
        ),
        key("r${row}c2", "🌐", SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)),
        key(
            "r${row}c3", "空格",
            SkinAction.Command(WhitelistAction.SPACE),
            widthWeight = 4.0,
        ),
        key("r${row}c4", "⌫", SkinAction.Command(WhitelistAction.DELETE)),
        key("r${row}c5", "⏎", SkinAction.Command(WhitelistAction.ENTER)),
    )

    /**
     * 键帽与发送码一一配对的行：键帽只作显示，点按喂码进组字
     * （注音／罗马字同口径；码为数字或标点时同样进组字）。
     */
    private fun codeRow(row: Int, caps: String, codes: String): List<LayoutKeyModel> {
        require(caps.length == codes.length) { "cap/code count mismatch: $caps" }
        return codes.indices.map { index ->
            key(
                "r${row}c${index + 1}",
                caps[index].toString(),
                SkinAction.Text(codes[index].toString()),
            )
        }
    }

    /** 字根帽 + 字母角标的行：角标字母即引擎读到的码。 */
    private fun radicalRow(row: Int, radicals: String, letters: String): List<LayoutKeyModel> {
        require(radicals.length == letters.length) { "radical/letter count mismatch: $radicals" }
        return letters.indices.map { index ->
            key(
                "r${row}c${index + 1}",
                radicals[index].toString(),
                SkinAction.Text(letters[index].toString()),
                secondaryLabel = letters[index].uppercase(),
            )
        }
    }

    /**
     * 假名格行：每键点按字面提交该行首假名（无假名引擎的
     * 布局-only 口径；行 id 仅留文档，不进动作）。
     */
    private fun kanaRow(row: Int, grid: List<Pair<String, String>>): List<LayoutKeyModel> =
        grid.mapIndexed { index, (cap, _) ->
            key(
                "r${row}c${index + 1}", cap,
                SkinAction.Command(WhitelistAction.COMMIT_DIRECT, cap),
            )
        }

    private fun key(
        stableId: String,
        label: String,
        tap: SkinAction,
        widthWeight: Double = 1.0,
        secondaryLabel: String? = null,
        longPress: List<SkinAction>? = null,
    ): LayoutKeyModel = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = widthWeight,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = null,
        swipeDown = null,
        longPress = longPress,
        secondaryLabel = secondaryLabel,
    )
}
