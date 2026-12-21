package com.jobeen.hime.input.keyboard.key

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import com.jobeen.hime.R
import com.jobeen.hime.data.keyboard.theme.KeyboardTheme
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Border
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.skin.layout.CompactLayoutGenerator

/**
 * 出厂 26 键字母键（.19 原样，施工单 4：默认分支恢复此口径）：
 * 小写显示、副标为标点、字号 22；长按直接提交标点。
 */
fun alphabetKey(
    character: String,
    punctuation: String,
    altTextTranslationY: Int = 2,
    mainTextTranslationY: Int = -2,
    id: String? = null,
    /** 行宽占比；原生 26 键字母统一 0.1f，A 行两侧另留半键宽。 */
    percentWidth: Float = 0.1f,
) = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.AltText(
        displayText = character,
        altText = punctuation,
        textSize = 22f,
        altTextTranslationY = altTextTranslationY,
        mainTextTranslationY = mainTextTranslationY,
        variant = Variant.Normal,
        percentWidth = percentWidth,
    ), behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.KeySequenceAction(character)),
        KeyDef.Behavior.LongPress(KeyboardAction.CommitAction(punctuation))
    )
)

/** Native QWERTY row inset: occupies space without a visible or actionable key. */
fun qwertyRowInset() = KeyDef(
    appearance = KeyDef.Appearance.Text(
        displayText = "", textSize = 0f, percentWidth = 0.05f,
        border = Border.Off, margin = false, visibility = android.view.View.INVISIBLE,
    ),
    behaviors = emptySet(),
)

/**
 * 紧凑布局字母键（14/18 键，CompactLayoutGenerator 的分组）：
 * 主显为整组合并字母（如 "qw"），副标为长按发的字母（与 T15
 * 的“副标＝长按输出”同口径）；点按发首字母、长按发次字母
 * （KeySequenceAction，两者都进组字，与直接提交的 CommitAction
 * 不同；单字母组长按同首字母）。26 个字母全部可达。
 */
fun compactAlphabetKey(
    letters: String, percentWidth: Float = 0.134f, id: String? = null,
) = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.AltText(
        displayText = letters,
        altText = if (letters.length > 1) letters[1].toString() else letters,
        textSize = 18f,
        percentWidth = percentWidth,
        mainTextTranslationY = 4,
        altTextTranslationY = 4
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.KeySequenceAction(letters[0].toString())),
        KeyDef.Behavior.LongPress(KeyboardAction.KeySequenceAction(letters.getOrElse(1) { letters[0] }.toString())),
    ),
)

fun mixedAlphabetKey(
    digit: String, letters: String, percentWidth: Float = 0.23333f, id: String? = null,
) = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.AltText(
        displayText = letters,
        altText = digit,
        textSize = 18f,
        percentWidth = percentWidth,
        mainTextTranslationY = 4,
        altTextTranslationY = 4
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.KeySequenceAction(digit)),
        KeyDef.Behavior.LongPress(KeyboardAction.CommitAction(digit))
    ),
)

/**
 * M2：T14/T17/T18 三份 buildLayout 的共用实现。
 *
 * 三者只差三张数据表：分组数（[CompactLayoutGenerator.groupingFor] 的
 * keyCount）、字母键 id 表、行表（每行起始下标、键数、行宽）。行内结构
 * 与行尾键（行 0 退格、行 1 换行、行 2 回车跨行 2）与末行
 *（?123／句号／空格／方案切换）三者完全相同，行和均为 1.0。
 *
 * @param rows 每行 (起始下标, 键数, 行宽)，恰三行。
 */
fun buildCompactKeyboardLayout(
    keyCount: Int,
    keyIds: List<String>,
    deleteId: String,
    newlineId: String,
    enterId: String,
    numberKeyboardName: String,
    numberId: String,
    periodId: String,
    spaceId: String,
    schemaId: String,
    rows: List<Triple<Int, Int, Float>>,
    returnVariant: Variant,
): List<List<KeyDef>> {
    val groups = CompactLayoutGenerator.groupingFor(keyCount)?.groups
        ?: error("unreachable compact grouping for $keyCount keys")
    require(keyIds.size == keyCount) { "keyIds must have $keyCount entries" }
    require(rows.size == 3) { "compact layout has exactly 3 alphabet rows" }
    fun key(index: Int, width: Float) = compactAlphabetKey(
        groups[index].letters, width, id = keyIds[index],
    )
    val alphabetRows = rows.mapIndexed { rowIndex, (start, count, width) ->
        val keys = (start until start + count).map { key(it, width) }
        val trailing = when (rowIndex) {
            0 -> backspaceKey(0.18f, id = deleteId)
            1 -> newlineKey(0.18f, id = newlineId)
            else -> returnKey(percentWidth = 0.18f, rowSpan = 2, variant = returnVariant, id = enterId)
        }
        val leading = if (rowIndex == 0) {
            listOf(sidePannelKey(rowSpan = 3, visableRow = 4))
        } else {
            emptyList()
        }
        leading + keys + trailing
    }
    return alphabetRows + listOf(
        listOf(
            layoutSwitchKey("?123", numberKeyboardName, percentWidth = 0.15f, id = numberId),
            peroidKey(percentWidth = 0.13f, id = periodId),
            spaceKey(percentWidth = 0.41f, id = spaceId),
            schemaSwitchKey(0.13f, id = schemaId),
        ),
    )
}

fun commitKey(
    character: String, percentWidth: Float = 0.23333f,
    variant: Variant = Variant.Normal,
    fontSize: Float = 20f,
    id: String? = null,
) = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = character, textSize = fontSize, variant = variant, percentWidth = percentWidth
    ), behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.CommitAction(character)),
    )
)

fun sidePannelKey(percentWidth: Float = 0.15f, rowSpan: Int = 3, visableRow: Int = 4, dualColumnInLandscape: Boolean = false) = KeyDef(
    appearance = KeyDef.Appearance.SidePannel(
        rowSpan = rowSpan,
        visableRow = visableRow,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        dualColumnInLandscape = dualColumnInLandscape,
    ),
    behaviors = setOf(),
)

fun capsLockKey(id: String? = null, iconSizeDp: Float? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Image(
        src = R.drawable.ic_keyboard_capslock_none,
        viewId = KeyView.button_caps,
        percentWidth = 0.15f,
        variant = Variant.Alternative,
        iconSizeDp = iconSizeDp,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.CapsAction),
    ),
)

fun backspaceKey(
    percentWidth: Float = 0.15f,
    id: String? = null,
    @DrawableRes src: Int = R.drawable.ic_keyboard_backspace,
    iconSizeDp: Float? = null,
): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Image(
        src = src,
        viewId = KeyView.button_backspace,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        iconSizeDp = iconSizeDp,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.BackspaceAction),
        KeyDef.Behavior.Repeat(KeyboardAction.BackspaceAction),
        // 用户规格（2026-11-02）：上滑清空（组字中清组字码、不组字时
        // 清已上屏的字，见 engine.clear 分支）、下滑引擎撤销。
        // E01 上屏回退：右滑删最近一笔上屏（账本栈顶一笔，按实删量扣账）。
        KeyDef.Behavior.Swipe(
            upAction = KeyboardAction.ClearAction,
            downAction = KeyboardAction.UndoAction,
            rightAction = KeyboardAction.CommitRollbackAction,
        ),
    ),
)

fun layoutSwitchKey(
    displayText: String,
    target: String,
    percentWidth: Float = 0.15f,
    id: String? = null,
    popup: KeyDef.Popup.Keyboard? = null,
): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = displayText,
        textSize = 15f,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    behaviors = setOfNotNull(
        KeyDef.Behavior.Press(KeyboardAction.LayoutSwitchAction(target)),
        // 弹窗在位时不另挂长按“/”（弹窗接管长按槽：单项 → LongPress，
        // 多项 → Popup.Keyboard，见 BaseKeyboard 接线）。
        if (popup == null) {
            KeyDef.Behavior.LongPress(KeyboardAction.KeySequenceAction("/"))
        } else {
            null
        },
    ),
    popups = popup?.let { arrayOf(it) },
)

fun resumeLayoutKey(
    displayText: String,
    percentWidth: Float = 0.15f,
    id: String? = null,
): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = displayText,
        textSize = 15f,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.ResumeAction)),
)

fun spaceKey(percentWidth: Float = 0.23333f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = "",
        textSize = 13f,
        percentWidth = percentWidth,
        border = Border.Special,
        viewId = KeyView.button_space,
        variant = Variant.Alternative,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.SpaceAction),
        // 双击空格上句号：DoubleTap 生产者，双击超时设置由此消费。
        KeyDef.Behavior.DoubleTap(KeyboardAction.CommitAction("。")),
        // E10：出厂空格长按改为语音发 AI（与纯语音同一条按住录音链路，
        // 松手后识别结果直交当前 AI 模式）；旧皮肤绑 voice_input 时
        // 仍是 VoiceInputAction、只录音不交 AI。
        KeyDef.Behavior.LongPress(KeyboardAction.VoiceToAiAction()),
        // C20 空格滑行移光标：横滑起步移光标，抬手不打空格。
        KeyDef.Behavior.SwipeMoveCursor,
    ),
)

fun peroidKey(
    percentWidth: Float,
    id: String? = null,
    popup: KeyDef.Popup.Keyboard? = null,
    // 26 键底行键面是 !?#：点按进符号面、长按句号（真机 dt30）。
    // 九宫格等紧凑布局底行是句号键：点按句号、长按符号面（原口径）。
    pressOpensSymbol: Boolean = false,
): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.ImageText(
        displayText = ".",
        textSize = 18f,
        src = R.drawable.ic_keyboard_symbol,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        viewId = KeyView.button_peroid
    ),
    behaviors = setOfNotNull(
        KeyDef.Behavior.Press(
            if (pressOpensSymbol) {
                KeyboardAction.LayoutSwitchAction(SymbolKeyboard.NAME)
            } else {
                KeyboardAction.KeySequenceAction(".")
            },
        ),
        // 弹窗在位时不另挂长按（弹窗接管长按槽，同 layoutSwitchKey）。
        if (popup == null) {
            KeyDef.Behavior.LongPress(
                if (pressOpensSymbol) {
                    KeyboardAction.KeySequenceAction(".")
                } else {
                    KeyboardAction.LayoutSwitchAction(SymbolKeyboard.NAME)
                },
            )
        } else {
            null
        },
    ),
    popups = popup?.let { arrayOf(it) },
)

fun schemaSwitchKey(
    percentWidth: Float,
    id: String? = null,
    @DrawableRes src: Int = R.drawable.ic_keyboard_language,
    variant: Variant = Variant.Alternative,
    iconSizeDp: Float? = null,
): KeyDef = KeyDef(
    id = id,
    // 真机 dt14：中英键只有星球图标无文字、认不出。图文键：
    // 图标在上、「中/英」在下（与句号键同排布）；主题图标替换
    // 图标时文字保留（ImageTextKeyView.applyThemeIcon）。
    appearance = KeyDef.Appearance.ImageText(
        displayText = "中/英",
        textSize = 11f,
        src = src,
        viewId = KeyView.button_lang,
        percentWidth = percentWidth,
        variant = variant,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.RotateSchema),
        KeyDef.Behavior.LongPress(KeyboardAction.ShowInputMethodPickerAction),
    ),
)

fun symbolSwitchKey(percentWidth: Float, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Image(
        src = R.drawable.ic_keyboard_symbol,
        viewId = KeyView.button_lang,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.LayoutSwitchAction(SymbolKeyboard.NAME))),
)

/**
 * 回车键变体按主题取（2026-10-27 澄清的原意）：仅素白（light）
 * 与暗夜（amoled）跟随普通键；其余主题（含落日、莫奈、自定义
 * 主题）与未知 id 一律取 Accent（上游行为：落日橙色、莫奈主色）。
 * 纯逻辑：不读偏好、不碰 Android 框架，可直接单测。
 * 注意：本函数只负责无 v3 皮肤时的内置主题口径；皮肤生效时
 * 的回车变体见 [returnKeyVariantForSkin]（生产调用方走
 * skin.runtime.EnterKeyVariant，不直接调本函数）。
 */
fun returnKeyVariantForTheme(themeId: String): Variant =
    if (themeId == KeyboardTheme.LIGHT_DEFAULT_ID ||
        themeId == KeyboardTheme.DARK_DEFAULT_ID
    ) {
        Variant.Normal
    } else {
        Variant.Accent
    }

/**
 * 回车变体（Lee 2026-10-28 决定：自定义皮肤生效时回车跟皮肤，
 * 判断点 9 的“跟内置主题 id”作废）：
 * 皮肤生效 → Accent（出厂回车缺省变体；渲染取皮肤色板的 accent 槽；
 * 皮肤对回车键有单键样式覆写时，渲染层 skinFaceColor 等槽已优先于
 * 变体取色，变体不影响该键外观）；
 * 无皮肤 → 沿用 returnKeyVariantForTheme（内置主题 id 口径）。
 * 本函数不读颜色模式与跟随开关：开关只决定皮肤取浅/深色板，
 * 变体本身与开关无关（双色板下回车跟当前生效色板走，单色板
 * 两模式同色）。纯逻辑：不读偏好、不碰 Android 框架，可直接单测。
 */
fun returnKeyVariantForSkin(snapshotActive: Boolean, themeId: String): Variant =
    if (snapshotActive) Variant.Accent else returnKeyVariantForTheme(themeId)

fun returnKey(
    percentWidth: Float,
    rowSpan: Int = 1,
    variant: Variant = Variant.Accent,
    id: String? = null,
    useTextLabel: Boolean = false,
): KeyDef = KeyDef(
    id = id,
    appearance = if (useTextLabel) {
        // 26 键文字回车（2026-11-06 施工单 3：源包 enterButton 按
        // $returnKeyType 出文字；初始文案“换行”，首个 updateEditorInfo
        // 按编辑框动作改写；灰分色由 QwertyKeyboard 覆写）。
        KeyDef.Appearance.Text(
            displayText = "换行",
            textSize = 16f,
            viewId = KeyView.button_return,
            percentWidth = percentWidth,
            variant = variant,
            border = Border.Special,
            rowSpan = rowSpan,
            alignSpanEnd = rowSpan > 1,
        )
    } else {
        KeyDef.Appearance.Image(
            src = R.drawable.ic_keyboard_return,
            viewId = KeyView.button_return,
            percentWidth = percentWidth,
            // 变体由调用方传入（生产路径为 EnterKeyVariant：皮肤生效取
            // Accent、无皮肤按 returnKeyVariantForTheme 取）：素白/暗夜取
            // Normal（常态/按压/描边/图标染色全部随普通键口径），其余
            // 主题取 Accent。缺省 Accent 即上游行为。
            // Accent 变体本身保留在主题模型里（方案弹窗等其他 accent
            // 用途不动），这里只改回车的取法
            variant = variant,
            border = Border.Special,
            rowSpan = rowSpan,
            alignSpanEnd = rowSpan > 1,
        )
    }, behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.ReturnAction()),
        KeyDef.Behavior.LongPress(KeyboardAction.ReturnAction(true)),
    )
)

fun segmentKey(percentWidth: Float = 0.23333f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.AltText(
        displayText = "分词",
        altText = "1",
        textSize = 16f,
        percentWidth = percentWidth,
        mainTextTranslationY = 4,
        altTextTranslationY = 3
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(
            KeyboardAction.KeyCodeAction(KeyEvent.KEYCODE_APOSTROPHE)
        ), KeyDef.Behavior.LongPress(KeyboardAction.CommitAction("1"))
    ),
)

fun clearKey(percentWidth: Float = 0.15f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = "清空",
        textSize = 15f,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.ClearAction)
    ),
)

fun newlineKey(percentWidth: Float = 0.15f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = "换行",
        textSize = 15f,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.CommitAction("\n"))
    ),
)

fun zeroKey(percentWidth: Float = 0.15f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = "@",
        textSize = 18f,
        percentWidth = percentWidth,
        variant = Variant.Alternative
    ),
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.CommitAction("@")),
        KeyDef.Behavior.LongPress(KeyboardAction.CommitAction("0")),
    ),
)

fun miniSpaceKey(percentWidth: Float = 0.15f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Image(
        src = R.drawable.ic_keyboard_space,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ),
    // C20 空格滑行移光标：数字键盘的小空格同款横滑移光标。
    behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.SpaceAction),
        KeyDef.Behavior.DoubleTap(KeyboardAction.CommitAction("。")),
        KeyDef.Behavior.SwipeMoveCursor,
    ),
)

fun atKey(percentWidth: Float = 0.15f, id: String? = null): KeyDef = KeyDef(
    id = id,
    appearance = KeyDef.Appearance.Text(
        displayText = "@",
        textSize = 18f,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
    ), behaviors = setOf(
        KeyDef.Behavior.Press(KeyboardAction.CommitAction("@")),
    )
)

