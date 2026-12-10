package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import com.jobeen.hime.R
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.ImageKeyView
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.TextKeyView
import com.jobeen.hime.input.panel.component.PinYinKeyDefCache
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.runtime.KeyActionMapping
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarStore

/**
 * 通用布局键盘（B3 详设 §3.1/§3.3）：自创布局的运行时载体，
 * 只喂数据——构建、渲染、跨行 span、手势装配全部走 [BaseKeyboard]
 * 与出厂布局同一条路径，手势引擎零改动（铁律 5）。
 *
 * name 契约：返回其运行时名 `custom:<layoutId>`，与状态管理器的
 * 按名缓存一致；同一布局一个缓存实例，布局新代次生效走既有
 * rebuild() 清缓存重建。
 *
 * 左竖栏（2026-11-16 debug 问题 1/2）：自创布局的集合键
 * （t9Symbols／numericSymbols）在 LayoutKeyDefBuilder 已转成
 * SidePannel 外观，本类按出厂口径实例化真正的 SidePanelKeyView
 * 并喂面板项，不新写滚动：
 * - T9 布局：无候选时喂用户 16 符号＋末尾“自定义”入口（共 17 项，
 *   与出厂 T9Keyboard 同款，经 SymbolKeyboard.buildSidePanelItemDefs）；
 *   有候选拼音时喂拼音候选（PinYinKeyDefCache，与出厂同款）；
 * - 数字布局：恒喂数字符号集（皮肤 numericSymbols 为准，未声明时
 *   按源包 13 项），＋末尾“自定义”入口，与 T9 符号栏同交互；
 * - aux_bar 布局（14 键）：恒喂布局 `__meta__.aux_bar` 的符号项
 *   （无显式 keys 时为默认 7 符号），点按直提（CommitAction）；
 * - 无集合键的布局不喂面板。
 * 初始喂数在 onAttach（与出厂 T9Keyboard 同口径），标点模式变化时重喂。
 *
 * updatePunctuationMode / updateEditorInfo / updateSpaceKeyText
 * 均由 BaseKeyboard 实现，本类只重写标点模式（为左栏换算记态，
 * 与 T9Keyboard 同口径）。
 */
@SuppressLint("ViewConstructor")
class GenericLayoutKeyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    private val layoutName: String,
    keyLayout: List<List<KeyDef>>,
    /**
     * aux_bar 侧栏项（14 键）：由 `LayoutKeyDefBuilder.toSidePanelDefs`
     * 从同一 [LayoutModel] 产出；空／缺省 = 该布局无栏（旧行为）。
     * 首行首位的 SidePannel 占位键（同构建器产出）提供侧栏视图本体，
     * 本类只负责在 onAttach／标点模式变化时喂项（与数字左栏同口径，
     * 不吃拼音候选）。
     */
    auxBarDefs: List<KeyDef>? = null,
) : BaseKeyboard(context, colors, keyLayout, layoutName), ISidePanelKeyboard {

    override fun name(): String = layoutName

    /** 自创布局的副标是作者写的，双拼提示不覆盖（见 BaseKeyboard）。 */
    override val shuangpinPreservesSecondaryLabel: Boolean get() = true

    /** 自创布局的集合键模式：T9 左栏／数字左栏／aux_bar 左栏／无。 */
    private enum class PanelMode { NONE, T9, NUMERIC, AUX_BAR }

    private val auxBarItems: List<KeyDef> = auxBarDefs.orEmpty()

    private val panelMode: PanelMode =
        if (auxBarItems.isNotEmpty()) PanelMode.AUX_BAR else detectPanelMode(keyLayout)

    private val userSymbolStore: UserSymbolBarStore = SharedPrefsUserSymbolBarStore(context)

    private var punctuationState: PunctuationMode = PunctuationMode.FullWidth

    /** T9 左竖栏用户符号项（M1 共用 holder）。 */
    private val sidePanelUserSymbols = SidePanelUserSymbols(userSymbolStore)
    /** M-H4：自定义布局的大写态（复用 Qwerty 的状态机与图标槽位口径；引擎侧不消费 CapsAction，自定义布局此前按大写键完全无状态）。 */
    private var capsState = QwertyKeyboard.CapsState.None

    /** 按住上档是否由本键按下（按下时已是 Once/Lock 则按下/抬手均无操作）。 */
    private var momentaryShiftActive = false

    private var capsKeyView: KeyView? = null

    /**
     * T9 左竖栏项缓存：按标点模式两份（全角／半角）。每份记下
     * 构建时的换算后符号列；用户改符号栏后符号列变化即失效
     * 重建，只标点模式变化不丢另一份。
     */
    private val t9PanelCache =
        mutableMapOf<PunctuationMode, Pair<List<String>, List<KeyDef>>>()

    init {
        setSidePanelItemListener { action -> onAction(action) }
        // M-H4：按 Press 动作找大写键（自定义布局的大写键图标未必
        // 是出厂 none 图，不按 drawable src 认；文字键亦可作大写键）。
        // 视图只持 KeyDef.Appearance（无 behaviors），故按模型 keyLayout
        // 找 CapsAction 的 def，再经 keyViewsByDef 取视图（单键补丁只改
        // 外观不改动作，模型与建成视图的动作一致）。
        val capsDef = keyLayout.flatten().firstOrNull { def ->
            def.behaviors.any { behavior ->
                (behavior as? KeyDef.Behavior.Press)?.action is KeyboardAction.CapsAction
            }
        }
        capsKeyView = capsDef?.let { keyViewsByDef[it] }
    }

    override fun onAttach() {
        capsState = QwertyKeyboard.CapsState.None
        momentaryShiftActive = false
        updateCapsKeyIcon(capsState)
        onPossibleCandidatePinYin(emptyList())
        super.onAttach()
    }

    /** 大写激活口径：None 之外（含 Momentary）均视为大写（与 Qwerty 同口径）。 */
    override val isUppercased: Boolean get() = capsState != QwertyKeyboard.CapsState.None

    override fun onMomentaryShiftDown() {
        val target = QwertyKeyboard.momentaryDownTarget(capsState)
        momentaryShiftActive = target != null
        if (target != null) switchCapsState(target)
    }

    override fun onMomentaryShiftUp() {
        val target = QwertyKeyboard.momentaryUpTarget(capsState, momentaryShiftActive)
        momentaryShiftActive = false
        if (target != null) switchCapsState(target)
    }

    private fun switchCapsState(target: QwertyKeyboard.CapsState) {
        capsState = target
        updateCapsKeyIcon(capsState)
    }

    /**
     * M-H4：大写键主题图标三态刷新（与 Qwerty.updateKeyTextForState
     * 的图标部分同口径）：按 3 态取槽位，有图则画主题图标，无图则清
     * 主题图标、回落既有 3 态工厂图标（文字键无工厂图，清图标即恢复文本）。
     */
    private fun updateCapsKeyIcon(state: QwertyKeyboard.CapsState) {
        val capsView = capsKeyView ?: return
        val themeDrawable = keyIconResolver.drawableFor(
            action = KeyboardAction.CapsAction,
            capsState = QwertyKeyboard.capsIconStateOf(state),
            tintColor = capsView.themeIconTintColor,
            baseWidthPx = capsView.themeIconBasePx,
            baseHeightPx = capsView.themeIconBasePx,
        )
        if (themeDrawable != null) {
            when (capsView) {
                is ImageKeyView -> capsView.applyThemeIcon(themeDrawable)
                is TextKeyView -> capsView.applyThemeIcon(themeDrawable)
                else -> return
            }
        } else {
            when (capsView) {
                is ImageKeyView -> {
                    capsView.clearThemeIcon()
                    capsView.img.setImageResource(
                        when (state) {
                            QwertyKeyboard.CapsState.None -> R.drawable.ic_keyboard_capslock_none
                            // 按住上档与点按一次同图标（均为临时大写）。
                            QwertyKeyboard.CapsState.Once, QwertyKeyboard.CapsState.Momentary ->
                                R.drawable.ic_keyboard_capslock_once
                            QwertyKeyboard.CapsState.Lock -> R.drawable.ic_keyboard_capslock_lock
                        },
                    )
                }
                is TextKeyView -> capsView.clearThemeIcon()
                else -> Unit
            }
        }
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        when (panelMode) {
            PanelMode.NONE -> return
            // aux_bar 左栏不吃拼音候选：恒喂布局声明的符号项（与数字左栏同口径）。
            PanelMode.AUX_BAR -> super.updateSidePanel(auxBarItems)
            PanelMode.T9 -> if (data.isEmpty()) {
                super.updateSidePanel(t9PanelItems())
            } else {
                super.updateSidePanel(PinYinKeyDefCache.get(data))
            }
            // 数字左栏不吃拼音候选：恒喂数字符号集（与出厂 NumberKeyboard
            // 忽略 data 同口径）。
            PanelMode.NUMERIC -> super.updateSidePanel(numericPanelItems())
        }
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        val changed = mode != punctuationState
        punctuationState = mode
        if (changed) {
            onPossibleCandidatePinYin(emptyList())
        }
        super.updatePunctuationMode(mode)
    }

    /** M-H4：与 Qwerty 同口径——大写键本地消费（切换状态、刷新图标，
     * 不下发引擎）；字母按态转大小写（Once 打一字后自动回 None）；
     * 提交按标点模式换算全半角。其余动作原样下发。
     * （#338 后“自定义”入口已由 BaseKeyboard.onAction 就地处理，
     * 本覆写只挂 caps 变换，不重复处理入口。） */
    override fun onAction(action: KeyboardAction) {
        val (transformed, capsTarget) = QwertyKeyboard.transformAction(
            action, capsState, punctuationState == PunctuationMode.FullWidth,
        )
        if (capsTarget != null) switchCapsState(capsTarget)
        if (transformed == null) return
        super.onAction(transformed)
    }
    /** T9 左竖栏项：用户 16 符号（按标点模式换算）＋末尾“自定义”入口（共 17 项）。 */
    private fun t9PanelItems(): List<KeyDef> = sidePanelUserSymbols.items(punctuationState)

    /** 数字左竖栏项：皮肤 numericSymbols 为准，未声明时按源包 13 项，＋末尾“自定义”入口。 */
    private fun numericPanelItems(): List<KeyDef> =
        SymbolKeyboard.buildSidePanelItemDefs(
            KeyActionMapping.NUMERIC_SYMBOLS_COLLECTION_DEFAULT,
        )

    companion object {
        /** 布局内第一个集合键定模式；两个都有时取先出现的（单布局只会有一个）。 */
        private fun detectPanelMode(keyLayout: List<List<KeyDef>>): PanelMode {
            for (row in keyLayout) {
                for (def in row) {
                    if (def.appearance !is KeyDef.Appearance.SidePannel) continue
                    when (LayoutModel.parseLogicalId(def.id ?: "")?.second) {
                        KeyActionMapping.T9_SYMBOLS_COLLECTION_STABLE_ID -> return PanelMode.T9
                        KeyActionMapping.NUMERIC_SYMBOLS_COLLECTION_STABLE_ID ->
                            return PanelMode.NUMERIC
                    }
                }
            }
            return PanelMode.NONE
        }
    }
}
