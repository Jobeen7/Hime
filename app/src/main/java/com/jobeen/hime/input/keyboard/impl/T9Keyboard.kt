package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.pack.LayoutPackStore
import com.jobeen.hime.skin.runtime.SkinColorMode
import com.jobeen.hime.skin.symbol.SharedPrefsUserSymbolBarStore
import com.jobeen.hime.skin.symbol.UserSymbolBarStore
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyDef.Appearance.Variant
import com.jobeen.hime.input.keyboard.key.backspaceKey
import com.jobeen.hime.input.keyboard.key.newlineKey
import com.jobeen.hime.input.keyboard.key.layoutSwitchKey
import com.jobeen.hime.input.keyboard.key.mixedAlphabetKey
import com.jobeen.hime.input.keyboard.key.peroidKey
import com.jobeen.hime.input.keyboard.key.returnKey
import com.jobeen.hime.skin.runtime.EnterKeyVariant
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.input.keyboard.key.schemaSwitchKey
import com.jobeen.hime.input.keyboard.key.segmentKey
import com.jobeen.hime.input.keyboard.key.sidePannelKey
import com.jobeen.hime.input.keyboard.key.spaceKey

/**
 * 九宫格拼音键盘（出厂 T9 路）。
 *
 * JSON aux_bar 接线（A + A-符2 口径）：构造时取 `pack-9-18-26keys` 的
 * `wanxiang_t9` 模型转 4 个侧栏项（`符` 切符号板）；无候选时侧栏喂
 * 4 符号＋自定义入口，有候选时仍喂拼音，取不到模型时回落用户符号栏。
 * 栏宽仍为 15%（本批不动，见研究报告 §6）。
 */
@SuppressLint("ViewConstructor")
class T9Keyboard(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    layout: List<List<KeyDef>> = effectiveLayout(
        context,
        EnterKeyVariant.resolve(context),
    ),
    /** JSON aux_bar 侧栏项（取不到传 null → 回落用户符号栏）。 */
    auxBarDefs: List<KeyDef>? = resolveAuxBarDefs(context),
) : BaseKeyboard(
    context,
    colors,
    layout,
    NAME,
), ISidePanelKeyboard {
    /** 九宫格有专用换行键（第二行那颗）：回车键决策与显示据此去换行。 */
    override val hasDedicatedNewlineKey: Boolean = true

    /**
     * §3.2-19 九键分体：拼合行按拼合拆点分（恒分），不走宽面激活规则；
     * 不分体时沿用偏好配置。只读偏好与布局工厂，不碰视图。
     */
    override val splitConfiguration: SplitConfiguration?
        get() = runCatching {
            if (!T9SplitLayout.shouldSplit(context)) super.splitConfiguration
            else T9SplitLayout.splitConfiguration(
                T9SplitLayout.rowBreaks(MergeWiring.isT9SplitNumbersRight(context)),
            )
        }.getOrNull()
    // M1：标点双表走 BaseKeyboard 共用实现（T9/Compact/T15 同表）。
    var punctuations = BaseKeyboard.FULL_WIDTH_PUNCTUATIONS
    private var state: PunctuationMode = PunctuationMode.FullWidth

    /** §3.2-19 中缝对调按钮（分体启用时才建）：点一下数字/字母两半换边并记住。 */
    private var swapButton: TextView? = null

    /**
     * 最近一次下发的候选拼音（P1-7 重放）：updatePunctuationMode
     * 切标点时重放它，而不是喂空列表——有候选时侧栏保持拼音，
     * 无候选时重放空列表、符号栏按新标点模式重算。
     */
    private var lastCandidatePinYin: List<CandidatePinYin> = emptyList()

    /**
     * 左竖栏符号源（2026-11-12 九宫格左竖栏重做）：与符号面板共用
     * 同一份用户符号偏好；设置页改动后下次无候选即跟变。
     */
    private val userSymbolStore: UserSymbolBarStore = SharedPrefsUserSymbolBarStore(context)

    /** 左竖栏用户符号项（M1 共用 holder，以 Compact 的缓存版为准）。 */
    private val sidePanelUserSymbols = SidePanelUserSymbols(userSymbolStore)

    /** JSON aux_bar 项（T9 路）；取不到即空表，旧行为不变。 */
    private val auxBarItems: List<KeyDef> = auxBarDefs.orEmpty()

    init {
        this.updatePunctuationMode(state)
        this.setSidePanelItemListener { action -> this.onAction(action) }
        // §3.2-19 中缝对调按钮：圆形 40dp，落在中缝正中（位置见 onLayout，
        // 与渲染侧同一道缺口口径算）；点一下换边并记住、重建九键。
        if (T9SplitLayout.shouldSplit(context)) {
            swapButton = TextView(context).apply {
                text = "⇄"
                contentDescription = "左右对调"
                gravity = Gravity.CENTER
                textSize = 20f
                setTextColor(colors.specialKeyText)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colors.specialKeyBackground)
                }
                setOnClickListener {
                    onAction(KeyboardAction.ToggleT9SplitNumbersSideAction)
                }
            }.also { addView(it) }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val button = swapButton ?: return
        val density = resources.displayMetrics.density
        if (density <= 0f) return
        val placement = T9SplitLayout.placement(
            (right - left) / density,
            MergeWiring.isT9SplitNumbersRight(context),
        )
        val size = (T9SplitLayout.SWAP_BUTTON_DP * density).toInt()
        val cx = (placement.middle * density).toInt()
        val cy = (bottom - top) / 2
        button.layout(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
    }

    override fun onPossibleCandidatePinYin(data: List<CandidatePinYin>) {
        lastCandidatePinYin = data
        // 无候选且有 JSON aux_bar 项时喂 4 符号＋自定义入口（5 项）；
        // 有候选时仍喂拼音候选；取不到 aux_bar 时回落用户符号栏。
        // 与候选网格侧栏共用同一份构建缓存，避免同批数据每键重复全量构建
        // M1：喂项决策、自定义入口、用户符号项均为共用实现；“自定义”
        // 入口的就地处理收进 BaseKeyboard.onAction。
        super.updateSidePanel(
            BaseKeyboard.resolveSidePanelItems(
                candidates = data,
                auxBarItems = auxBarItems,
                customEntry = SymbolKeyboard.customEntryDef(),
                userSymbolItems = { sidePanelUserSymbols.items(state) },
                pinyinItems = { com.jobeen.hime.input.panel.component.PinYinKeyDefCache.get(data) },
            ),
        )
    }

    companion object {
        const val NAME = "T9"

        /**
         * JSON aux_bar 取模型（现读现解，构造时调一次，不进热路径；
         * 包未列／资产缺失／无此键盘返回 null → 回落用户符号栏）。
         * `wanxiang_t9i` 在 JSON 里无自己的模式，按固定名 `wanxiang_t9`
         * 取模型可同时覆盖两个方案。
         */
        fun resolveAuxBarDefs(context: Context): List<KeyDef>? =
            auxBarDefsFor(
                LayoutPackStore.modelForKeyboard(context, "pack-9-18-26keys", "wanxiang_t9"),
            )

        /**
         * 模型 → 侧栏项（纯映射，单测 T9AuxBarWiringTest 覆盖）：
         * 无模型／无栏／空栏 → null（回落用户符号栏）；有栏 →
         * [LayoutKeyDefBuilder.toSidePanelDefs] 的项再过滤掉无操作键
         * （`符`：LayoutSwitchKey subLabel == "Symbol" → KeyboardType("symbolic") →
         * SwitchKeyboardTypeAction，点按切符号板；无操作键仍过滤，作安全网）。
         */
        internal fun auxBarDefsFor(model: LayoutModel?): List<KeyDef>? =
            model?.let { LayoutKeyDefBuilder.toSidePanelDefs(it) }
                ?.filter { def ->
                    def.behaviors.filterIsInstance<KeyDef.Behavior.Press>()
                        .none { it.action is KeyboardAction.NoOpAction }
                }
                ?.takeIf { it.isNotEmpty() }

        /**
         * 生效布局（详设 §4.2 接缝）：出厂布局经当前皮肤快照的覆写
         * 装配；无快照/无命中时恒等返回出厂布局。编辑器预览传入
         * 显式 layout 时不走此路（不碰全局快照槽，详设 §10.2-7）。
         * 回车变体按 EnterKeyVariant 现算（皮肤生效跟皮肤、无皮肤
         * 跟内置主题），覆写在其结果上做。
         * §3.2-19 九键分体：宽面开分体时九键拆成数字、字母两半
         * 拼进同一条行链（缺口仍是行链占位格）；窄面照旧整块九键。
         */
        fun effectiveLayout(context: Context, returnVariant: Variant): List<List<KeyDef>> {
            if (T9SplitLayout.shouldSplit(context)) {
                return splitLayoutOrFallback(
                    returnVariant,
                    MergeWiring.isT9SplitNumbersRight(context),
                )
            }
            // 句号键长按进符号板（正式版原行为）：不挂弹窗，不读偏好。
            return buildLayout(returnVariant)
        }

        /**
         * SF-09：分体拼合失败时回落非分体布局、不抛异常。`combine` 的
         * require 是两半行数一致的不变量守卫，任一后续改动打破它时，
         * 键盘打开即崩比少分体更糟，故此处兜底。combine 可注入以便
         * 单测行数失配的回落（默认走 [T9SplitLayout.combine]）。
         */
        internal fun splitLayoutOrFallback(
            returnVariant: Variant,
            numbersRight: Boolean,
            combine: (Variant, Boolean) -> T9SplitLayout.Combined = T9SplitLayout::combine,
        ): List<List<KeyDef>> =
            runCatching { combine(returnVariant, numbersRight) }.getOrNull()?.rows
                ?: buildLayout(returnVariant)

        // 布局按构造时现算（不再是类加载时单例）：回车变体由调用方
        // 经 EnterKeyVariant 传入，静态单例会在主题间串色
        // 句号键不挂弹窗：长按直进符号板（正式版原行为）。
        // [splitHalf]（§3.2-19 九键分体字母半）：拆开后「123」切数字
        // 没用（数字就在旁边那半），去掉、空格补上它的宽。
        fun buildLayout(
            returnVariant: Variant,
            splitHalf: Boolean = false,
        ): List<List<KeyDef>> = listOf(
            listOf(
                sidePannelKey(rowSpan = 3, visableRow = 4),
                segmentKey(percentWidth = 0.22333f, id = KeyIds.T9.T9_SEGMENT),
                mixedAlphabetKey("2", "ABC", 0.22333f, id = KeyIds.T9.T9_KEY_2),
                mixedAlphabetKey("3", "DEF", 0.22333f, id = KeyIds.T9.T9_KEY_3),
                backspaceKey(0.18f, id = KeyIds.T9.T9_DELETE),
            ),
            listOf(
                mixedAlphabetKey("4", "GHI", 0.22333f, id = KeyIds.T9.T9_KEY_4),
                mixedAlphabetKey("5", "JKL", 0.22333f, id = KeyIds.T9.T9_KEY_5),
                mixedAlphabetKey("6", "MNO", 0.22333f, id = KeyIds.T9.T9_KEY_6),
                newlineKey(0.18f, id = KeyIds.T9.T9_NEWLINE),
            ),
            listOf(
                mixedAlphabetKey("7", "PQRS", 0.22333f, id = KeyIds.T9.T9_KEY_7),
                mixedAlphabetKey("8", "TUV", 0.22333f, id = KeyIds.T9.T9_KEY_8),
                mixedAlphabetKey("9", "WXYZ", 0.22333f, id = KeyIds.T9.T9_KEY_9),
                returnKey(percentWidth = 0.18f, rowSpan = 2, variant = returnVariant, id = KeyIds.T9.T9_ENTER),
            ),
            listOfNotNull(
                if (splitHalf) null
                else layoutSwitchKey("?123", NumberKeyboard.NAME, percentWidth = 0.15f, id = KeyIds.T9.T9_LAYOUT_NUMBER),
                peroidKey(percentWidth = 0.13f, id = KeyIds.T9.T9_PERIOD),
                spaceKey(percentWidth = if (splitHalf) 0.56f else 0.41f, id = KeyIds.T9.T9_SPACE),
                schemaSwitchKey(0.13f, id = KeyIds.T9.T9_SCHEMA),
            ),
        )
    }

    override fun name(): String {
        return NAME
    }

    override fun onAttach() {
        this.onPossibleCandidatePinYin(emptyList())
        super.onAttach()
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        val changed = mode != state
        state = mode
        punctuations = when (mode) {
            PunctuationMode.FullWidth -> BaseKeyboard.FULL_WIDTH_PUNCTUATIONS
            PunctuationMode.HalfWidth -> BaseKeyboard.HALF_WIDTH_PUNCTUATIONS
        }
        if (changed) {
            // P1-7：重放最近一次候选拼音，不喂空列表——有候选时
            // 侧栏不被刷成符号栏，无候选时重放空列表才刷符号栏。
            this.onPossibleCandidatePinYin(lastCandidatePinYin)
        }
        super.updatePunctuationMode(mode)
    }
}

/**
 * 左竖栏“自定义”入口文案（I-L5 纯函数）：恒两行“⊕\n自定义”；
 * 横屏单行 workaround 已删（仍截断），改由绘制期随格高缩字号
 * （SidePanelRender.fitTextSizePx），保证两行在格内显示全。
 * 字号／字色／行为一律不动，键宽与行和不动。
 */
internal fun customEntryLabel(): String = "⊕\n自定义"
