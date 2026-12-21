package com.jobeen.hime.skin.runtime

import com.jobeen.hime.input.keyboard.impl.EmojiKeyboard
import com.jobeen.hime.input.keyboard.impl.FloatPanelKeyboard
import com.jobeen.hime.input.keyboard.impl.LayoutSwitchKeyboard
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.impl.QwertyKeyboard
import com.jobeen.hime.input.keyboard.impl.ReturnPathKeyboard
import com.jobeen.hime.input.keyboard.impl.SymbolKeyboard
import com.jobeen.hime.input.keyboard.impl.T14Keyboard
import com.jobeen.hime.input.keyboard.impl.T15Keyboard
import com.jobeen.hime.input.keyboard.impl.T17Keyboard
import com.jobeen.hime.input.keyboard.impl.T18Keyboard
import com.jobeen.hime.input.keyboard.impl.T9Keyboard
import com.jobeen.hime.skin.model.KeyboardTypes
import com.jobeen.hime.skin.model.WhitelistAction

/** Custom layouts and named skin pages use the same keyboard factory. */
object LayoutTypeRouting {

    /** 自创布局运行时名前缀：`custom:<layoutId>`。 */
    const val PREFIX: String = WhitelistAction.CUSTOM_LAYOUT_PREFIX

    fun nameFor(layoutId: String): String = PREFIX + layoutId

    /** 运行时名 → layoutId；非自创布局名返回 null。 */
    fun layoutIdOf(name: String): String? =
        if (name.startsWith(PREFIX)) {
            name.removePrefix(PREFIX).takeIf { it.isNotEmpty() }
        } else {
            null
        }

    /** An explicitly declared skin page wins; otherwise retain the built-in fallback. */
    fun resolveTypeTarget(type: String, schemaDefault: String): String =
        KeyboardSkinRuntime.resolveType(type, schemaDefault) ?: builtinKeyboardName(type, schemaDefault)

    /**
     * 类型 → 内置出厂键盘名（回退链末级，永不返回未知名）：
     * createKeyboard 对未知名亦回落全键盘，故本表外再无空白
     * 路径。images 暂指表情键盘是过渡口径，不是类型语义。
     */
    fun builtinKeyboardName(type: String, schemaDefault: String): String = when (type) {
        KeyboardTypes.ALPHABETIC -> QwertyKeyboard.NAME
        KeyboardTypes.PINYIN -> schemaDefault
        KeyboardTypes.EMOJIS -> EmojiKeyboard.NAME
        KeyboardTypes.IMAGES -> EmojiKeyboard.NAME
        KeyboardTypes.NUMERIC, KeyboardTypes.NUMBER_PAD -> NumberKeyboard.NAME
        KeyboardTypes.SYMBOLIC -> SymbolKeyboard.NAME
        // 颜文字板已删，但老皮肤的 keyboards.kaomoji 类型仍应开一块
        // 语义最接近的板：符号板（A-33；不复活颜文字板）。
        "kaomoji" -> SymbolKeyboard.NAME
        // 工具类型无绑定时走内置工具板（不再回落方案默认主键盘，
        // 否则用户要点工具板却看到主键盘，且无从察觉切错了类型）。
        KeyboardTypes.LAYOUT_SWITCH -> LayoutSwitchKeyboard.NAME
        KeyboardTypes.RETURN_PATH -> ReturnPathKeyboard.NAME
        KeyboardTypes.FLOAT_PANEL -> FloatPanelKeyboard.NAME
        else -> schemaDefault
    }


    /** Skin pages preserve their declared type; standalone user layouts remain alphabetic. */
    fun typeForLayoutName(name: String): String? {
        KeyboardSkinRuntime.typeForPageName(name)?.let { return it }
        // 自定义布局为字母布局：按字母类型参与面板/类型逻辑。
        if (layoutIdOf(name) != null) return KeyboardTypes.ALPHABETIC
        return builtinTypeForLayoutName(name)
    }

    /** Pure built-in lookup, also used by skin routing without recursively querying itself. */
    internal fun builtinTypeForLayoutName(name: String): String? = when (name) {
            QwertyKeyboard.NAME -> KeyboardTypes.ALPHABETIC
            T9Keyboard.NAME, T14Keyboard.NAME, T15Keyboard.NAME, T17Keyboard.NAME, T18Keyboard.NAME -> KeyboardTypes.PINYIN
            SymbolKeyboard.NAME -> KeyboardTypes.SYMBOLIC
            EmojiKeyboard.NAME -> KeyboardTypes.EMOJIS
            NumberKeyboard.NAME -> KeyboardTypes.NUMERIC
            else -> null
    }

    /** Named built-in requests can target a skin page, including forced number keyboards. */
    fun resolveSwitchTarget(requested: String, schemaDefault: String): String =
        KeyboardSkinRuntime.resolveSwitchTarget(requested, schemaDefault) ?: requested
}
