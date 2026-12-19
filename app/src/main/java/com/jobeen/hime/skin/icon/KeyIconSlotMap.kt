// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.icon

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import com.jobeen.hime.input.keyboard.impl.EmojiKeyboard
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.model.KeyboardTypes

/**
 * 键动作 → keys.* 图标槽位中央映射（B1，外观全接批）。
 *
 * 只建映射，不接渲染：调用方（B3 接线 KeyView／BaseKeyboard 的键
 * 路径）按返回的槽位名到活动图标主题取图；返回 null 时回落到
 * 现有文字／icon 逻辑（keyOverrides.icon／MaterialSymbols／
 * symbolView／textLabel），不改变任何键行为。
 *
 * 纯函数、可单测：动作映射输入为键动作（[KeyboardAction]）＋状态
 * （回车 [EditorInfo] 动作码、大写状态 [CapsIconState]）；普通键
 * 使用登记的稳定 ID 与实际上屏动作校验。输出槽位名或 null。
 * 不读主题、不碰 Android 运行时，只比较编译期整型常量与字符串。
 *
 * 槽位来源：26 个 keys.* 槽位以 [HimeIconTheme.KEY_SLOTS] 为准，
 * 与参考实现 `风吹荷.json` 的 keys.* 集合一致（另见
 * KeyIconSlotMapTest.keySlots_containsAll26Slots）。
 *
 * 映射口径（与现有代码同源，见各条注释）：
 * - 退格／空格／语言／大小写／回车：出厂键动作（KeyPreset／
 *   QwertyKeyboard）与 BaseKeyboard 回车显示逻辑
 *   （EnterFieldBoundary.toEditorAction 的 7 态）一一对应。
 * - 方向／行首行尾／翻页：皮肤白名单动作经
 *   KeyActionMapping.toRuntime 的落点（AppKeyEventAction 122／
 *   123、KeyCodeAction 92／93）＋引擎 KeyMapping 的 DPAD 键码。
 * - 表情／数字／符号板：LayoutSwitchAction 目标为三板出厂名
 *   （Emoji／Number／Symbol）；SwitchKeyboardTypeAction 目标按
 *   LayoutTypeRouting.builtinKeyboardName 的类型→键盘表。
 * - 常用语：ShowPhraseViewAction（#showPhraseView）。
 * - `keys.unicode`：Hime 内无对应键动作（全仓无 unicode 键盘／
 *   动作），永不返回，槽位保留给将来接通——不编造映射。
 * - `text_editor.*` 10 槽位：FMT-m26 定夺——无动作映射、不编造。
 *   文本编辑器 UI 不消费本映射，图标只随布局文件的 `iconSlot`
 *   直取（见 layout_pulan.json 的 `text_editor.*`）；槽位保留，
 *   不进 [HimeIconTheme.KEY_SLOTS]，不进本表。
 */
object KeyIconSlotMap {

    /**
     * 出厂普通键的稳定语义槽位。不能把九键的 ABC/DEF 分组当数字键，
     * 也不能仅按显示文字推断，以免符号面板或自定义标签误用字母图。
     * 功能键仍走 [slotFor]，保留大小写、回车动作等状态切换。
     */
    fun slotForKeyId(keyId: String?): String? {
        if (keyId == null) return null
        if (keyId.length == 5 && keyId.startsWith("KEY_") &&
            keyId.last() in 'A'..'Z' && keyId in KeyIds.Qwerty.ALL
        ) return "keys.letter.${keyId.last().lowercaseChar()}"
        if (keyId.length == 9 && keyId.startsWith("NUM_KEY_") &&
            keyId.last() in '0'..'9' && keyId in KeyIds.Number.ALL
        ) return "keys.numpad.${keyId.last()}"
        return when (keyId) {
            KeyIds.Qwerty.KEY_PERIOD, KeyIds.T9.T9_PERIOD,
            KeyIds.T14.T14_PERIOD, KeyIds.T15.T15_PERIOD,
            KeyIds.T17.T17_PERIOD, KeyIds.T18.T18_PERIOD -> "keys.period"
            KeyIds.Number.NUM_COMMA -> "keys.comma"
            KeyIds.Number.NUM_DOT -> "keys.numpad.decimal"
            KeyIds.Number.NUM_AT -> "keys.numpad.at"
            KeyIds.Number.NUM_SPACE -> "keys.numpad.space"
            KeyIds.Number.NUM_RESUME -> "keys.numpad.layout"
            else -> null
        }
    }

    /** 逐键动作被皮肤改写后，原 ID 的字母/数字图不能覆盖新动作含义。 */
    fun slotForKey(keyId: String?, action: KeyboardAction?): String? {
        val slot = slotForKeyId(keyId) ?: return null
        if (slot == "keys.numpad.space") {
            return slot.takeIf { action is KeyboardAction.SpaceAction }
        }
        if (slot == "keys.numpad.layout") {
            return slot.takeIf { action is KeyboardAction.ResumeAction }
        }
        val text = when (action) {
            is KeyboardAction.KeySequenceAction -> action.sequence
            is KeyboardAction.CommitAction -> action.text
            is KeyboardAction.LiteralCommitAction -> action.text
            else -> return null
        }
        val matches = when {
            slot.startsWith("keys.letter.") -> text.equals(slot.takeLast(1), ignoreCase = true)
            slot.startsWith("keys.numpad.") && slot.last() in '0'..'9' ->
                text == slot.takeLast(1)
            slot == "keys.period" -> text == "." || text == "。"
            slot == "keys.comma" -> text == "," || text == "，"
            slot == "keys.numpad.decimal" -> text == "."
            slot == "keys.numpad.at" -> text == "@"
            else -> false
        }
        return slot.takeIf { matches }
    }

    /**
     * 大写图标状态（3 态，对应 keys.capslock.none／once／lock）。
     * B3 接线时由 QwertyKeyboard.CapsState 翻译：
     * None→NONE、Once→ONCE、Lock→LOCK、Momentary→ONCE
     * （按住上档期间大写生效，显示与 Once 同态）。
     */
    enum class CapsIconState { NONE, ONCE, LOCK }

    /**
     * 键动作＋状态 → 槽位名；无对应图标返回 null（调用方回落）。
     *
     * @param action 键的 Press 动作（取自 KeyDef.Behavior.Press）。
     * @param editorAction 回车动作码（EditorInfo.IME_ACTION_*；
     *   仅 ReturnAction 用；默认 UNSPECIFIED → keys.return.default）。
     * @param capsState 大写状态（仅 CapsAction 用；默认 NONE）。
     */
    fun slotFor(
        action: KeyboardAction,
        editorAction: Int = EditorInfo.IME_ACTION_UNSPECIFIED,
        capsState: CapsIconState = CapsIconState.NONE,
    ): String? = when (action) {
        // 退格（KeyPreset／各键盘出厂退格键）。
        is KeyboardAction.BackspaceAction -> "keys.backspace"

        // 大写：3 态随状态切（QwertyKeyboard.CapsState 循环）。
        is KeyboardAction.CapsAction -> when (capsState) {
            CapsIconState.NONE -> "keys.capslock.none"
            CapsIconState.ONCE -> "keys.capslock.once"
            CapsIconState.LOCK -> "keys.capslock.lock"
        }

        // 回车：7 态随编辑框动作切（BaseKeyboard.updateEditorInfo
        // 同一映射：EnterFieldBoundary.toEditorAction → 图标／文案）。
        is KeyboardAction.ReturnAction -> when (editorAction) {
            EditorInfo.IME_ACTION_GO -> "keys.return.go"
            EditorInfo.IME_ACTION_SEARCH -> "keys.return.search"
            EditorInfo.IME_ACTION_SEND -> "keys.return.send"
            EditorInfo.IME_ACTION_NEXT -> "keys.return.next"
            EditorInfo.IME_ACTION_PREVIOUS -> "keys.return.previous"
            EditorInfo.IME_ACTION_DONE -> "keys.return.done"
            // UNSPECIFIED／NONE／其他一律默认回车。
            else -> "keys.return.default"
        }

        // 空格。
        is KeyboardAction.SpaceAction -> "keys.space"

        // 中英切换（LangSwitchAction）→ 语言键图标。
        is KeyboardAction.LangSwitchAction, is KeyboardAction.RotateSchema -> "keys.language"

        // FMT-m26：ascii 模式切换（ToggleAsciiModeAction）不再与语言切换
        // 共用 keys.language——随包图标主题（pulan/shuicai）有专用的
        // keys.language_ascii 图，动作与图标一一对应。
        is KeyboardAction.ToggleAsciiModeAction -> "keys.language_ascii"

        // 皮肤 cursor_left／cursor_right（KeyActionMapping：
        // CursorMoveAction(-1／+1)）；0 方向无意义，回落。
        is KeyboardAction.CursorMoveAction -> when {
            action.direction < 0 -> "keys.cursor_left"
            action.direction > 0 -> "keys.cursor_right"
            else -> null
        }

        // 直送应用的按键事件（皮肤 SendKeyEvent／HOME／END／
        // TAB／ESCAPE 等）：只认方向／行首行尾／翻页键码，
        // 修饰键（shift 选区移动等）不改变槽位。
        is KeyboardAction.AppKeyEventAction -> when (action.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> "keys.cursor_up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "keys.cursor_down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "keys.cursor_left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "keys.cursor_right"
            KeyEvent.KEYCODE_MOVE_HOME -> "keys.home"
            KeyEvent.KEYCODE_MOVE_END -> "keys.end"
            KeyEvent.KEYCODE_PAGE_UP -> "keys.pageup"
            KeyEvent.KEYCODE_PAGE_DOWN -> "keys.pagedown"
            else -> null
        }

        // 经引擎按键通道的键码（KeyMapping：DPAD ↔ Key_Up／Down／
        // Left／Right；92／93 为 #verticalPageUp／Down 的落点）。
        is KeyboardAction.KeyCodeAction -> when (action.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> "keys.cursor_up"
            KeyEvent.KEYCODE_DPAD_DOWN -> "keys.cursor_down"
            KeyEvent.KEYCODE_DPAD_LEFT -> "keys.cursor_left"
            KeyEvent.KEYCODE_DPAD_RIGHT -> "keys.cursor_right"
            KeyEvent.KEYCODE_PAGE_UP -> "keys.pageup"
            KeyEvent.KEYCODE_PAGE_DOWN -> "keys.pagedown"
            else -> null
        }

        // 切板：目标为出厂板名（Emoji／Number／Symbol）。
        // FMT-m26：切回主键盘（Qwerty）→ keys.numpad.layout——随包布局
        // （layout_pulan.json 数字/符号层的 ABC 键）的 iconSlot 同名，
        // 动作与图标一一对应。
        is KeyboardAction.LayoutSwitchAction -> when (action.target) {
            EmojiKeyboard.NAME -> "keys.emoji"
            NumberKeyboard.NAME -> "keys.numpad"
            SymbolKeyboard.NAME -> "keys.symbols"
            QwertyKeyboard.NAME -> "keys.numpad.layout"
            else -> null
        }

        // 切类型：目标按 LayoutTypeRouting.builtinKeyboardName
        // 的类型→键盘表折叠（images 暂指表情键盘是过渡口径；
        // kaomoji 老类型开符号板，与路由一致）。
        is KeyboardAction.SwitchKeyboardTypeAction -> when (action.type) {
            KeyboardTypes.EMOJIS, KeyboardTypes.IMAGES -> "keys.emoji"
            KeyboardTypes.NUMERIC, KeyboardTypes.NUMBER_PAD -> "keys.numpad"
            KeyboardTypes.SYMBOLIC, "kaomoji" -> "keys.symbols"
            else -> null
        }

        // 常用语（#showPhraseView）。
        is KeyboardAction.ShowPhraseViewAction -> "keys.quickphrase"

        // 二级集合翻页（#subCollectionPageUp／Down）。
        is KeyboardAction.SubCollectionPageUpAction -> "keys.pageup"
        is KeyboardAction.SubCollectionPageDownAction -> "keys.pagedown"

        // 其余动作无键图标：回落（文字／icon 逻辑）。
        // 含 keys.unicode：Hime 内无对应动作，永不返回。
        else -> null
    }
}
