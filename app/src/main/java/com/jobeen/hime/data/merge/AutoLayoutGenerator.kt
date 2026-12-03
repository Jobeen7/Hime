// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.merge

import com.jobeen.hime.skin.layout.CompactLayoutGenerator
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction

/**
 * 自动键位生成（F05，纯函数，JVM 可验证）。
 *
 * 口径（按方案卡，逐方案生成的只有 26 键与笔画板）：
 * - 26 键：内置 26 键板 + 方案画像缺的码。缺的数字另起顶行（键盘
 *   顺序），其余缺码先取两个补进第二行，剩下的并进顶行（无数字
 *   时并进第一行）；每个补键都是码键，键面即码本身。万象拼音的
 *   画像只有 a–z，缺码为空，生成结果与内置 26 键板逐行逐键一致。
 * - 笔画板：画像的笔画键分两行（前三、其余 + 退格），再加底行。
 * - 9/14/18：不是逐方案生成，是内置预设 + 适用性判定——只有
 *   音节型方案（[SchemaKeyProfile.allowsFolding]）才可折叠，
 *   非音节型返回 null。分组取 Hime 既有的
 *   [CompactLayoutGenerator]（14 键分组与所参考的内置 14 键预设
 *   逐组一致；18 键分组用 Hime 引擎侧消歧的配对，不照搬参考
 *   实现的偏移配对，否则布局与引擎消歧码对不上）。
 *
 * 生成结果为 [LayoutModel]，经 [com.jobeen.hime.skin.layout.LayoutKeyDefBuilder]
 * 进通用布局键盘，与出厂布局同一条渲染/手势路径，不另建渲染引擎。
 * 键面动作口径与 Hime 既有键一致：26 键字母键点按进组字、首行
 * 长按直接提交数字；合并键点按发首字母、长按发次字母；九宫格
 * 键点按发数字进组字、长按直接提交数字。
 *
 * 底行：五键（布局/🌐/空格/退格/回车），26/14/18/笔画板统一。
 * 所参考的 9 键预设把退格/回车放在侧栏，[LayoutModel] 没有侧栏，
 * 故折叠 9 键同样用五键底行，不把退格/回车丢掉。布局键经
 * `KeyboardType("layoutSwitch")` 打开 Hime 的布局切换板。
 */
object AutoLayoutGenerator {

    /** 生成布局 id 前缀：调用方可据此识别出布局需要安装。 */
    const val ID_PREFIX = "auto."

    const val KEYS26_SUFFIX = ".keys26"
    const val STROKES_SUFFIX = ".strokes"

    fun keys26Id(schemaId: String): String = "$ID_PREFIX$schemaId$KEYS26_SUFFIX"

    fun strokesId(schemaId: String): String = "$ID_PREFIX$schemaId$STROKES_SUFFIX"

    fun foldedId(schemaId: String, keyCount: Int): String = "$ID_PREFIX$schemaId.folded$keyCount"

    fun isGeneratedId(id: String): Boolean = id.startsWith(ID_PREFIX)

    /**
     * 一个预设可生成的全部布局 id（纯字符串拼接，不建 LayoutModel；
     * 布局编辑器列表行“已添加”计数用：生成 id 由方案 id 唯一确定，
     * 未生成的档位不可能已安装，故计数不需要调 optionsFor）。
     */
    fun generatedIdsForPreset(presetId: String): List<String> {
        val schemaId = schemaIdForPreset(presetId) ?: return emptyList()
        return listOf(
            keys26Id(schemaId),
            strokesId(schemaId),
            foldedId(schemaId, 9),
            foldedId(schemaId, 14),
            foldedId(schemaId, 18),
        )
    }

    /** 内置 26 键板的三行字母（QWERTY 行序）。 */
    private val QWERTY_ROWS: List<String> = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    /** 首行字母键的角标数字（q→1 … p→0）。 */
    private val ROW_ONE_DIGITS: Map<Char, String> =
        "qwertyuiop".zip("1234567890").associate { (letter, digit) -> letter to digit.toString() }

    /** 第二行末尾可补的非数字缺码数。 */
    private const val ROW_TWO_EXTRAS = 2

    private const val DIGITS = "1234567890"

    /** 笔画码表（笔画方案的五个笔画码，与常见笔画输入口径一致）。 */
    private val STROKE_CODES: List<SchemaKeyProfile.Stroke> = listOf(
        SchemaKeyProfile.Stroke("h", "一"),
        SchemaKeyProfile.Stroke("s", "丨"),
        SchemaKeyProfile.Stroke("p", "丿"),
        SchemaKeyProfile.Stroke("n", "丶"),
        SchemaKeyProfile.Stroke("z", "乙"),
    )

    private val LATIN_ALPHABET: List<String> = ('a'..'z').map { it.toString() }

    /**
     * 预设 id → 方案按键画像。只认 [SchemePresets] 目录：
     * 万象/雾凇/小鹤/粤语拼音为音节型（a–z）；五笔/仓颉为形码型
     * （a–z）；笔画为笔画型（五码）；注音为未知（其码不是拉丁
     * 字母，折叠的拉丁合并键不能用，26 键板也不由本项生成）。
     * 目录外 id 返回 null，不猜画像。
     */
    fun profileForPreset(presetId: String): SchemaKeyProfile? {
        val preset = SchemePresets.byId(presetId) ?: return null
        return when (preset.id) {
            "wanxiang", "wusong", "xiaohe", "jyutping" ->
                SchemaKeyProfile(SchemaKeyProfile.Kind.SYLLABIC, LATIN_ALPHABET)
            "wubi", "cangjie" ->
                SchemaKeyProfile(SchemaKeyProfile.Kind.SHAPE_CODE, LATIN_ALPHABET)
            "bihu" -> SchemaKeyProfile(
                SchemaKeyProfile.Kind.STROKES,
                STROKE_CODES.map { it.code },
                STROKE_CODES,
            )
            "zhuyin" -> SchemaKeyProfile(SchemaKeyProfile.Kind.UNKNOWN)
            else -> null
        }
    }

    /** 预设 id → 生成 26 键布局用的 schema_id（内置优先，外置取期望 id）。 */
    fun schemaIdForPreset(presetId: String): String? {
        val preset = SchemePresets.byId(presetId) ?: return null
        return preset.builtinSchemaId ?: preset.externalSchemaId
    }

    /** 本方案可折叠的键数：音节型 [9, 14, 18]，其余为空。 */
    fun foldableKeyCounts(profile: SchemaKeyProfile): List<Int> =
        if (profile.allowsFolding) listOf(9, 14, 18) else emptyList()

    /**
     * 按画像生成 26 键布局：内置 26 键板 + 缺码补键。
     * 画像码为空时仍生成内置板（不返回空布局，调用方按画像
     * 为空识别出画像未知）。
     */
    fun keys26(schemaId: String, name: String, profile: SchemaKeyProfile): LayoutModel {
        val missing = profile.codes.filter { it !in LATIN_ALPHABET }
        val digits = DIGITS.map { it.toString() }.filter { it in missing }
        val symbols = missing.filter { it !in digits }
        val rows = qwertyRows().toMutableList()
        // 补键后行宽须重算均分（原行已均分过，直接追加会破行和 1.0）。
        val rowTwo = rows[1] + symbols.take(ROW_TWO_EXTRAS).map(::codeKey)
        rows[1] = equalRow(rowTwo)
        val rest = symbols.drop(ROW_TWO_EXTRAS).map(::codeKey)
        if (digits.isNotEmpty()) {
            rows.add(0, equalRow(digits.map(::codeKey) + rest))
        } else if (rest.isNotEmpty()) {
            rows[0] = equalRow(rows[0] + rest)
        }
        return LayoutModel(
            layoutId = keys26Id(schemaId),
            name = name,
            rows = rows + listOf(controlsRow()),
        )
    }

    /**
     * 笔画板：笔画键前三放第一行，其余 + 退格放第二行，再加底行。
     * 非笔画型画像或笔画为空时返回 null（不造空板）。
     */
    fun strokes(schemaId: String, name: String, profile: SchemaKeyProfile): LayoutModel? {
        if (profile.kind != SchemaKeyProfile.Kind.STROKES) return null
        if (profile.strokes.isEmpty()) return null
        val keys = profile.strokes.map { strokeKey(it) }
        val backspace = controlKey("⌫", SkinAction.Command(WhitelistAction.DELETE), "key_stroke_backspace")
        return LayoutModel(
            layoutId = strokesId(schemaId),
            name = name,
            rows = listOf(
                equalRow(keys.take(3)),
                equalRow(keys.drop(3) + backspace),
                controlsRow(),
            ),
        )
    }

    /**
     * 折叠布局（9/14/18 内置预设 + 适用性判定）：音节型才返回
     * 布局，非音节型返回 null；键数不在 9/14/18 内返回 null。
     */
    fun folded(schemaId: String, name: String, keyCount: Int, profile: SchemaKeyProfile): LayoutModel? {
        if (!profile.allowsFolding) return null
        if (keyCount != 9 && keyCount != 14 && keyCount != 18) return null
        val grouping = CompactLayoutGenerator.groupingFor(keyCount) ?: return null
        val letterRows: List<List<LayoutKeyModel>> = when (keyCount) {
            9 -> t9Rows(grouping.groups.map { it.letters })
            else -> mergedRows(grouping.groups.map { it.letters }, keyCount)
        }
        return LayoutModel(
            layoutId = foldedId(schemaId, keyCount),
            name = name,
            rows = letterRows + listOf(controlsRow()),
        )
    }

    /** 内置 26 键板的三行字母键（首行带数字角标与长按提交数字）。 */
    private fun qwertyRows(): List<List<LayoutKeyModel>> =
        QWERTY_ROWS.mapIndexed { rowIdx, letters ->
            equalRow(letters.map { ch ->
                val digit = ROW_ONE_DIGITS[ch]
                letterKey(
                    stableId = "key_$ch",
                    label = ch.toString(),
                    tap = SkinAction.Text(ch.toString()),
                    secondaryLabel = if (rowIdx == 0) digit else null,
                    longPress = digit?.let { listOf(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, it)) },
                )
            })
        }

    /** 九宫格三行：首键为标点键，其余为数字字母键。 */
    private fun t9Rows(groups: List<String>): List<List<LayoutKeyModel>> {
        require(groups.size == 8)
        val first = controlKey(
            "，。？",
            SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "，"),
            "key_punct",
            secondaryLabel = "1",
            longPress = listOf(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, "1")),
        )
        val digitKeys = groups.mapIndexed { idx, letters ->
            val digit = (idx + 2).toString()
            controlKey(
                letters.uppercase(),
                SkinAction.Text(digit),
                "key_$digit",
                secondaryLabel = digit,
                longPress = listOf(SkinAction.Command(WhitelistAction.COMMIT_DIRECT, digit)),
            )
        }
        val all = listOf(first) + digitKeys
        return listOf(all.subList(0, 3), all.subList(3, 6), all.subList(6, 9)).map(::equalRow)
    }

    /** 合并键行：按 QWERTY 行切分（14 键 5/5/4 组，18 键 7/6/5 组）。 */
    private fun mergedRows(groups: List<String>, keyCount: Int): List<List<LayoutKeyModel>> {
        val rowSizes = when (keyCount) {
            14 -> listOf(5, 5, 4)
            18 -> listOf(7, 6, 5)
            else -> return emptyList()
        }
        val rows = mutableListOf<List<LayoutKeyModel>>()
        var cursor = 0
        for (size in rowSizes) {
            val rowGroups = groups.subList(cursor, cursor + size)
            cursor += size
            rows += weightedRow(rowGroups.map { group ->
                val single = group.length == 1
                mergedKey(
                    group = group,
                    // 18 键：成对键比单键宽（1.7 : 1.3），单键不致过窄；
                    // 14 键：各键等宽。
                    widthUnit = if (keyCount == 18) (if (single) 1.3 else 1.7) else 1.0,
                )
            })
        }
        return rows
    }

    /** 合并键：点按发首字母、长按发次字母（单字母组长按同首字母）。 */
    private fun mergedKey(group: String, widthUnit: Double): LayoutKeyModel {
        val first = group[0].toString()
        val second = if (group.length > 1) group[1].toString() else first
        return LayoutKeyModel(
            stableId = "key_$group",
            label = group,
            widthWeight = widthUnit,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text(first),
            swipeUp = null,
            swipeDown = null,
            longPress = listOf(SkinAction.Text(second)),
            secondaryLabel = second,
        )
    }

    /** 笔画键：点按把笔画码进组字。 */
    private fun strokeKey(stroke: SchemaKeyProfile.Stroke): LayoutKeyModel =
        LayoutKeyModel(
            stableId = "key_stroke_${stroke.code}",
            label = stroke.label,
            widthWeight = 1.0,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text(stroke.code),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )

    /** 缺码补键：键面即码，点按把码进组字。 */
    private fun codeKey(code: String): LayoutKeyModel =
        LayoutKeyModel(
            stableId = "key_code_$code",
            label = code,
            widthWeight = 1.0,
            rowSpan = 1,
            alignSpanEnd = false,
            tap = SkinAction.Text(code),
            swipeUp = null,
            swipeDown = null,
            longPress = null,
        )

    /** 底行五键：布局/🌐/空格/退格/回车。 */
    private fun controlsRow(): List<LayoutKeyModel> {
        val units = listOf(1.0, 1.0, 4.0, 1.0, 1.0)
        val keys = listOf(
            controlKey(
                "布局",
                SkinAction.KeyboardType("layoutSwitch"),
                "key_layout_switch",
            ),
            controlKey(
                "🌐",
                SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME),
                "key_globe",
            ),
            controlKey(
                "空格",
                SkinAction.Command(WhitelistAction.SPACE),
                "key_space",
            ),
            controlKey(
                "⌫",
                SkinAction.Command(WhitelistAction.DELETE),
                "key_backspace",
            ),
            controlKey(
                "⏎",
                SkinAction.Command(WhitelistAction.ENTER),
                "key_enter",
            ),
        )
        return weightedRow(keys.zip(units).map { (key, unit) -> key.copy(widthWeight = unit) })
    }

    private fun letterKey(
        stableId: String,
        label: String,
        tap: SkinAction,
        secondaryLabel: String?,
        longPress: List<SkinAction>?,
    ): LayoutKeyModel = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = 1.0,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = null,
        swipeDown = null,
        longPress = longPress,
        secondaryLabel = secondaryLabel,
    )

    private fun controlKey(
        label: String,
        tap: SkinAction,
        stableId: String,
        secondaryLabel: String? = null,
        longPress: List<SkinAction>? = null,
    ): LayoutKeyModel = LayoutKeyModel(
        stableId = stableId,
        label = label,
        widthWeight = 1.0,
        rowSpan = 1,
        alignSpanEnd = false,
        tap = tap,
        swipeUp = null,
        swipeDown = null,
        longPress = longPress,
        secondaryLabel = secondaryLabel,
    )

    /**
     * 行内均分宽度（末键吸收浮点余数，行和精确为 1.0，满足
     * 布局校验的行和上限）。
     */
    private fun equalRow(keys: List<LayoutKeyModel>): List<LayoutKeyModel> =
        weightedRow(keys.map { it.copy(widthWeight = 1.0) })

    /** 按权重单位分行宽（末键吸收余数，行和精确为 1.0）。 */
    private fun weightedRow(keys: List<LayoutKeyModel>): List<LayoutKeyModel> {
        if (keys.isEmpty()) return keys
        val total = keys.sumOf { it.widthWeight }
        if (total <= 0.0) return keys
        var used = 0.0
        return keys.mapIndexed { idx, key ->
            if (idx == keys.lastIndex) {
                key.copy(widthWeight = 1.0 - used)
            } else {
                val share = key.widthWeight / total
                used += share
                key.copy(widthWeight = share)
            }
        }
    }
}
