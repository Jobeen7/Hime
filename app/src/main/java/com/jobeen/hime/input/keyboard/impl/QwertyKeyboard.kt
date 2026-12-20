package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import com.jobeen.hime.R
import com.jobeen.hime.base.util.PunctuationUtil
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.engine.event.KeyEvent
import com.jobeen.hime.input.keyboard.key.AltTextKeyView
import com.jobeen.hime.input.keyboard.key.KeyView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.ImageKeyView
import com.jobeen.hime.input.keyboard.key.TextKeyView
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.icon.KeyIconSlotMap
import com.jobeen.hime.skin.model.StyleStatePriority
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.input.keyboard.key.alphabetKey
import com.jobeen.hime.input.keyboard.key.qwertyRowInset
import com.jobeen.hime.input.keyboard.key.backspaceKey
import com.jobeen.hime.input.keyboard.key.capsLockKey
import com.jobeen.hime.input.keyboard.key.layoutSwitchKey
import com.jobeen.hime.input.keyboard.key.peroidKey
import com.jobeen.hime.input.keyboard.key.returnKey
import com.jobeen.hime.skin.runtime.EnterKeyVariant
import com.jobeen.hime.input.keyboard.key.schemaSwitchKey
import com.jobeen.hime.input.keyboard.key.spaceKey

@SuppressLint("ViewConstructor")
class QwertyKeyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(
        context,
        EnterKeyVariant.resolve(context),
    ),
    private val previewMode: Boolean = false,
) : BaseKeyboard(
    context,
    colors,
    layout,
    NAME,
) {

    enum class CapsState {
        None, Once, Lock,

        /** 按住上档（审计 E：momentary shift）：按住期间大写，抬手即回。 */
        Momentary,
    }

    var punctuationState: PunctuationMode = PunctuationMode.FullWidth

    companion object {
        const val NAME = "Qwerty"

        /**
         * 生效布局（详设 §4.2 接缝）：出厂布局经当前皮肤快照的覆写
         * 装配；无快照/无命中时恒等返回出厂布局。编辑器预览传入
         * 显式 layout 时不走此路（不碰全局快照槽，详设 §10.2-7）。
         * 出厂布局带 returnVariant（EnterKeyVariant 现算：皮肤生效跟
         * 皮肤、无皮肤跟内置主题），覆写在其结果上做。
         */
        fun effectiveLayout(context: Context, returnVariant: Variant): List<List<KeyDef>> {
            val raw = buildLayout(returnVariant)
            return raw
        }

        /**
         * onAction 变换的纯逻辑（自 onAction 抽取，行为逐项等价）：
         * 返回（下发动作， 目标 Caps 状态）——下发动作为 null 表示
         * 就地消费；目标 Caps 状态为 null 表示不切换。
         *
         * 裁定 B2 的字面通道在此成立：LiteralCommitAction 不命中
         * CommitAction 的标点转换、也不命中 KeySequenceAction 的
         * Caps 大写，原样下发（详设 §3.4）；出厂两类型照旧变换。
         */
        internal fun transformAction(
            action: KeyboardAction,
            capsState: CapsState,
            fullWidthPunctuation: Boolean,
            /** Shift 状态锁定：开时双击 Shift 锁定大写（单击 Once、再点 Lock、再点解除）；关时双击不锁定。 */
            shiftLock: Boolean = true,
        ): Pair<KeyboardAction?, CapsState?> = when (action) {
            is KeyboardAction.CapsAction -> null to when (capsState) {
                CapsState.None -> CapsState.Once
                CapsState.Once -> if (shiftLock) CapsState.Lock else CapsState.None
                CapsState.Lock -> CapsState.None
                // 按住期间 caps 键不改状态（Momentary 只由抬手结束）。
                CapsState.Momentary -> CapsState.Momentary
            }

            is KeyboardAction.CommitAction -> KeyboardAction.CommitAction(
                PunctuationUtil.convert(action.text, fullWidthPunctuation),
            ) to null

            is KeyboardAction.KeySequenceAction -> {
                if (capsState != CapsState.None &&
                    KeyEvent.SequenceEvent.isLowerAlphabet(action.sequence)
                ) {
                    KeyboardAction.KeySequenceAction(action.sequence.uppercase()) to
                        if (capsState == CapsState.Once) CapsState.None else null
                } else {
                    action to null
                }
            }

            else -> action to null
        }

        /**
         * 按住上档按下目标（纯决策）：仅 None 时进 Momentary；
         * 已是 Once/Lock/Momentary 时按下不改状态（抬手亦不改，
         * 由 active 标志位保证成对无操作）。
         */
        internal fun momentaryDownTarget(state: CapsState): CapsState? =
            if (state == CapsState.None) CapsState.Momentary else null

        /**
         * 按住上档抬手目标（纯决策）：仅当本次按下激活且仍为
         * Momentary 时回 None；其余（未激活、期间被 caps 键改
         * 态）均不改状态。
         */
        internal fun momentaryUpTarget(state: CapsState, active: Boolean): CapsState? =
            if (active && state == CapsState.Momentary) CapsState.None else null

        /**
         * CapsState → 图标槽位态（B3，B1 口径）：Momentary 按住期间
         * 大写生效，显示与 Once 同态。纯函数，可单测。
         */
        internal fun capsIconStateOf(state: CapsState): KeyIconSlotMap.CapsIconState =
            when (state) {
                CapsState.None -> KeyIconSlotMap.CapsIconState.NONE
                CapsState.Once, CapsState.Momentary -> KeyIconSlotMap.CapsIconState.ONCE
                CapsState.Lock -> KeyIconSlotMap.CapsIconState.LOCK
            }

        /**
         * 出厂 26 键布局（.19 原样，施工单 4：默认分支恢复此口径）：
         * 小写字母＋副标、?123／!?#／方案名空格、实心图标。
         *
         */
        fun buildLayout(returnVariant: Variant): List<List<KeyDef>> {
            // 字母键统一入口。
            fun letter(
                character: String,
                punctuation: String,
                altTextTranslationY: Int = 2,
                mainTextTranslationY: Int = -2,
                id: String? = null,
                percentWidth: Float = 0.1f,
            ) = alphabetKey(
                character, punctuation, altTextTranslationY, mainTextTranslationY, id,
                percentWidth = percentWidth,
            )
            return listOf(
                listOf(
                    letter("q", "1", id = KeyIds.Qwerty.KEY_Q),
                    letter("w", "2", id = KeyIds.Qwerty.KEY_W),
                    letter("e", "3", id = KeyIds.Qwerty.KEY_E),
                    letter("r", "4", id = KeyIds.Qwerty.KEY_R),
                    letter("t", "5", id = KeyIds.Qwerty.KEY_T),
                    letter("y", "6", id = KeyIds.Qwerty.KEY_Y),
                    letter("u", "7", id = KeyIds.Qwerty.KEY_U),
                    letter("i", "8", id = KeyIds.Qwerty.KEY_I),
                    letter("o", "9", id = KeyIds.Qwerty.KEY_O),
                    letter("p", "0", id = KeyIds.Qwerty.KEY_P),
                ),
                listOf(
                    // Nine equal letter keys stay centered beneath Q..P.
                    // Real invisible insets preserve the row sum without widening A/L.
                    qwertyRowInset(),
                    letter("a", "~", id = KeyIds.Qwerty.KEY_A),
                    letter("s", "!", id = KeyIds.Qwerty.KEY_S),
                    letter("d", "@", id = KeyIds.Qwerty.KEY_D),
                    letter("f", "#", id = KeyIds.Qwerty.KEY_F),
                    letter("g", "$", id = KeyIds.Qwerty.KEY_G, mainTextTranslationY = -2),
                    letter("h", "%", id = KeyIds.Qwerty.KEY_H),
                    letter("j", "^", id = KeyIds.Qwerty.KEY_J, altTextTranslationY = 4),
                    letter("k", "&", id = KeyIds.Qwerty.KEY_K),
                    letter("l", "*", id = KeyIds.Qwerty.KEY_L, altTextTranslationY = 4),
                    qwertyRowInset(),
                ),
                listOf(
                    capsLockKey(id = KeyIds.Qwerty.KEY_CAPS),
                    letter("z", "(", id = KeyIds.Qwerty.KEY_Z),
                    letter("x", ")", id = KeyIds.Qwerty.KEY_X),
                    letter("c", ":", id = KeyIds.Qwerty.KEY_C),
                    letter("v", ";", id = KeyIds.Qwerty.KEY_V),
                    letter("b", ",", id = KeyIds.Qwerty.KEY_B),
                    letter("n", "?", id = KeyIds.Qwerty.KEY_N),
                    letter("m", "/", id = KeyIds.Qwerty.KEY_M),
                    backspaceKey(id = KeyIds.Qwerty.KEY_DELETE),
                ),
                listOf(
                    layoutSwitchKey("?123", NumberKeyboard.NAME, percentWidth = 0.15f, id = KeyIds.Qwerty.KEY_LAYOUT_NUMBER),
                    peroidKey(percentWidth = 0.13f, id = KeyIds.Qwerty.KEY_PERIOD, pressOpensSymbol = true),
                    spaceKey(percentWidth = 0.44f, id = KeyIds.Qwerty.KEY_SPACE),
                    schemaSwitchKey(0.13f, id = KeyIds.Qwerty.KEY_SCHEMA),
                    returnKey(percentWidth = 0.15f, variant = returnVariant, id = KeyIds.Qwerty.KEY_ENTER),
                ),
            )
        }

    }

    private var capsState = CapsState.None

    /** 按住上档是否由本键按下（按下时已是 Once/Lock 则按下/抬手均无操作）。 */
    private var momentaryShiftActive = false
    private val letterKeyViews = mutableListOf<AltTextKeyView>()
    private var capsKeyView: ImageKeyView? = null

    init {
        this.updatePunctuationMode(punctuationState)
        for (row in keyRows) {
            for (i in 0 until row.childCount) {
                val child = row.getChildAt(i) as? KeyView ?: continue
                when (child) {
                    is AltTextKeyView -> {
                        val text = child.mainText.text.toString()
                        if (text.length == 1 && text[0].isLetter()) {
                            letterKeyViews.add(child)
                        }
                    }

                    is ImageKeyView -> {
                        // m11：按槽位 viewId 认大写键（button_caps 只由
                        // capsLockKey 用），不按 drawable src 认——皮肤
                        // 换图标后 src 会变，槽位不变。
                        if (child.def.viewId == KeyView.button_caps) {
                            capsKeyView = child
                        }
                    }

                }
            }
        }
    }

    override fun onAction(action: KeyboardAction) {
        if (previewMode && action is KeyboardAction.CapsAction) {
            // 编辑器预览（详设 §6.3）：Caps 是本类唯一就地消费（切换
            // 状态）的动作，预览中吞掉防状态污染；其余变换都是纯
            // 文本变换且监听为空，本就无副作用
            DiagLog.d(
                "editor", "preview_action_swallowed", mapOf("action" to "CapsAction"),
            )
            return
        }
        val shiftLock = com.jobeen.hime.input.KeyboardPagePrefs.isShiftLockEnabled(context)
        val (transformed, capsTarget) = transformAction(
            action, capsState, punctuationState == PunctuationMode.FullWidth, shiftLock,
        )
        if (capsTarget != null) switchCapsState(capsTarget)
        if (transformed == null) return
        super.onAction(transformed)
    }

    override fun onAttach() {
        super.onAttach()
        capsState = CapsState.None
        momentaryShiftActive = false
        updateKeyTextForState(capsState)
        applyCapsColors()
    }


    override fun name(): String {
        return NAME
    }

    private fun switchCapsState(target: CapsState? = null) {
        capsState = target ?: when (capsState) {
            CapsState.None -> CapsState.Once
            CapsState.Once -> CapsState.Lock
            CapsState.Lock -> CapsState.None
            CapsState.Momentary -> CapsState.Momentary
        }
        updateKeyTextForState(capsState)
        applyCapsColors()
    }


    private fun updateKeyTextForState(state: CapsState) {
        val uppercase = state != CapsState.None
        for (kv in letterKeyViews) {
            val text = kv.mainText.text.toString()
            kv.updateText(if (uppercase) text.uppercase() else text.lowercase())
        }
        // B3 大小写主题图标：按 3 态取槽位，有图则画主题图标，
        // 无图则清主题图标、回落既有 3 态工厂图标。
        val capsView = capsKeyView ?: return
        if (capsView.def.skinHidePrimaryText) return
        val themeDrawable = capsView.let { view -> keyDefsByView[view]?.let { def ->
            keyIconResolver.drawableInfoForKey(
            def = def,
            capsState = capsIconStateOf(state),
            tintColor = view.themeIconTintColor,
            baseWidthPx = view.themeIconBasePx,
            baseHeightPx = view.themeIconBasePx,
        ) } }
        if (themeDrawable != null) {
            capsView.applyThemeIcon(themeDrawable, capsView.themeIconTintColor)
        } else {
            capsView.clearThemeIcon()
            capsView.img.setImageResource(
                when (state) {
                    CapsState.None -> R.drawable.ic_keyboard_capslock_none
                    // 按住上档与点按一次同图标（均为临时大写）。
                    CapsState.Once, CapsState.Momentary -> R.drawable.ic_keyboard_capslock_once
                    CapsState.Lock -> R.drawable.ic_keyboard_capslock_lock
                },
            )
        }
    }

    /** 大写激活口径：None 之外（含 Momentary）均视为大写。 */
    override val isUppercased: Boolean get() = capsState != CapsState.None

    override fun onMomentaryShiftDown() {
        if (previewMode) return
        val target = momentaryDownTarget(capsState)
        momentaryShiftActive = target != null
        if (target != null) switchCapsState(target)
    }

    override fun onMomentaryShiftUp() {
        if (previewMode) return
        val target = momentaryUpTarget(capsState, momentaryShiftActive)
        momentaryShiftActive = false
        if (target != null) switchCapsState(target)
    }

    /**
     * 大写前景色（审计 E：uppercased/caps-locked 样式）：遍历全部
     * 文字键主文字——Lock 取 capsLocked（缺省退 uppercased），
     * Once/Momentary 取 uppercased，None 恢复默认色；图片键无
     * 主文字自然跳过。无样式时全程默认色（行为与旧一致）。
     */
    /** 大写态前景色（§5 序：锁定＞大写＞基础，基础由调用方回落默认色）。 */
    override fun capsForegroundColor(appearance: KeyDef.Appearance): Int? =
        StyleStatePriority.foregroundColor(
            swipeUpColor = null,
            swipeDownColor = null,
            capsLockedColor = appearance.skinCapsLockedTextColor,
            uppercasedColor = appearance.skinUppercasedTextColor,
            swipeDir = StyleStatePriority.SwipeDir.NONE,
            isCapsLocked = capsState == CapsState.Lock,
            isUppercased = capsState != CapsState.None,
        )

    /** 大写态前景字号（S6，与 capsForegroundColor 同序；缺省 null = 主字号）。 */
    override fun capsForegroundSize(appearance: KeyDef.Appearance): Float? =
        if (capsState == CapsState.Lock) {
            appearance.skinCapsLockedTextSize ?: appearance.skinUppercasedTextSize
        } else if (capsState != CapsState.None) {
            appearance.skinUppercasedTextSize
        } else {
            null
        }

    /** 大写前景色：遍历全部文字键主文字，取当前大写态色（无则默认色）。 */
    private fun applyCapsColors() {
        for (row in keyRows) {
            for (i in 0 until row.childCount) {
                val child = row.getChildAt(i) as? KeyView ?: continue
                val appearance = child.def
                val color = capsForegroundColor(appearance)
                // S6：大写态字号同序（无则跟主字号，仍空不动）。
                val size = capsForegroundSize(appearance) ?: appearance.skinTextSize
                when (child) {
                    is TextKeyView -> {
                        child.mainText.setTextColor(
                            color ?: defaultMainTextColor(appearance)
                        )
                        if (size != null) {
                            child.mainText.setTextSize(
                                android.util.TypedValue.COMPLEX_UNIT_DIP, size,
                            )
                        }
                    }
                    is AltTextKeyView -> {
                        child.mainText.setTextColor(
                            color ?: defaultMainTextColor(appearance)
                        )
                        if (size != null) {
                            child.mainText.setTextSize(
                                android.util.TypedValue.COMPLEX_UNIT_DIP, size,
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        punctuationState = mode
        super.updatePunctuationMode(mode)
    }
}
