package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.constraintlayout.widget.ConstraintLayout
import com.jobeen.hime.R
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.engine.data.CandidatePinYin
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.engine.KeyLatencyProbe
import com.jobeen.hime.skin.layout.SplitConfiguration
import com.jobeen.hime.skin.layout.SpanColumnPlacement
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.input.EnterDecision
import com.jobeen.hime.input.EnterField
import com.jobeen.hime.input.EnterFieldBoundary
import com.jobeen.hime.input.EnterOutcome
import com.jobeen.hime.input.keyboard.KeyPressOrder
import com.jobeen.hime.input.keyboard.key.AltTextKeyView
import com.jobeen.hime.input.keyboard.key.CustomGestureView
import com.jobeen.hime.input.keyboard.key.ImageKeyView
import com.jobeen.hime.input.keyboard.key.ImageTextKeyView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.keySoundKindForPressAction
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyPreviewPopup
import com.jobeen.hime.input.keyboard.key.KeyboardPopup
import com.jobeen.hime.input.keyboard.key.KeyView
import com.jobeen.hime.input.keyboard.key.KeyGapLightView
import com.jobeen.hime.input.keyboard.key.KeyboardRippleView
import com.jobeen.hime.skin.effects.KeyEffectPrefs
import com.jobeen.hime.skin.effects.KeyGapEvent
import com.jobeen.hime.input.keyboard.window.KeyboardStateManager
import com.jobeen.hime.input.keyboard.key.SidePanelKeyView
import com.jobeen.hime.input.keyboard.window.FoldKeyboardGeometry
import com.jobeen.hime.input.keyboard.window.KeyboardFoldState
import com.jobeen.hime.input.keyboard.window.OneHandMode
import com.jobeen.hime.input.keyboard.key.SpaceCursorDrag
import com.jobeen.hime.input.keyboard.key.SwipeThresholds
import com.jobeen.hime.input.keyboard.key.TextKeyView
import com.jobeen.hime.skin.icon.KeyIconResolver
import com.jobeen.hime.skin.image.SceneryKeycaps
import com.jobeen.hime.skin.layout.ShuangpinHintOverlay
import com.jobeen.hime.skin.model.StyleStatePriority
import com.jobeen.hime.skin.model.containsPeerVariable
import com.jobeen.hime.skin.model.resolvePeerVariables
import com.jobeen.hime.skin.model.resolveSchemaNameVariable
import com.jobeen.hime.skin.runtime.KeyActionMapping
import com.jobeen.hime.skin.runtime.KeyboardSkinRuntime
import com.jobeen.hime.skin.store.SkinSnapshotStore
import com.jobeen.hime.skin.symbol.SymbolGridResolver
import com.jobeen.hime.skin.symbol.SymbolGridSpec
import kotlin.math.abs
import splitties.dimensions.dp

import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.leftOfParent
import splitties.views.dsl.constraintlayout.leftToRightOf
import splitties.views.dsl.constraintlayout.rightOfParent
import splitties.views.dsl.constraintlayout.rightToLeftOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.add
import splitties.views.imageResource
import timber.log.Timber

/**
 * 按键气泡触发决策（纯函数）：开关开且键面有文字才弹。
 * 来源对照：PressBubbleLayer.isPlainPress（按下、非滑动、非
 * 长按、有文字才画气泡，松手清除）；此前 Hime 只有长按
 * Popup.Preview 一路且无生产者构造它，气泡永不触发。
 */
internal fun shouldShowKeyBubble(enabled: Boolean, displayText: String?): Boolean =
    enabled && !displayText.isNullOrBlank()


// 长按弹窗选中条目的高亮蓝（新定值；全仓无现行选中蓝可复用）
private const val LONG_PRESS_HIGHLIGHT_BLUE: Int = 0xFF0A84FF.toInt()

/**
 * 回车两档条件样式：按编辑框动作分档（纯函数，可单测）。
 *
 * 蓝档 = 提交类动作（前往/发送/完成/下一个）；搜索跟来源仓走灰档
 * （m1：搜索不是提交，蓝回车会误导用户以为按了就提交）；其余一切
 * （未指定/无动作/上一个/未知动作）一律普通档——缺省档恒为
 * 普通档，两档互补，漏档不得透明。
 */
enum class EnterKeyTier { Neutral, Accent }

/**
 * 回车档位决策（纯函数，可单测；m2/m3/m4 同一渲染点）：
 * - 禁用优先（m3）：空框时一律普通档（灰底视觉禁用；按键行为
 *   不变——空框探针已退出 EnterDecision，行为不受 empty 影响）。
 * - 组字中保持类型色（m4）：CommitCandidate 时取字段声明动作的
 *   档位（SEND/GO 等蓝档仍显蓝），不强制普通档。
 * - 其余按 displayOutcome：PerformAction 取动作档位，
 *   InsertNewline/NoOp 取普通档。
 */
fun enterKeyTierForOutcome(
    outcome: EnterOutcome,
    field: EnterField,
    empty: Boolean,
): EnterKeyTier {
    if (empty) return EnterKeyTier.Neutral
    return when (outcome) {
        is EnterOutcome.PerformAction ->
            enterKeyTierFor(EnterFieldBoundary.toEditorAction(outcome.action))
        is EnterOutcome.CommitCandidate ->
            enterKeyTierFor(EnterFieldBoundary.toEditorAction(field.action))
        else -> EnterKeyTier.Neutral
    }
}
fun enterKeyTierFor(editorAction: Int): EnterKeyTier = when (editorAction) {
    EditorInfo.IME_ACTION_GO,
    EditorInfo.IME_ACTION_SEND,
    EditorInfo.IME_ACTION_DONE,
    EditorInfo.IME_ACTION_NEXT -> EnterKeyTier.Accent
    else -> EnterKeyTier.Neutral
}

/**
 * 档位 → 回车底色（纯函数，可单测）：取自当前配色方案的回车两档
 * 槽位；包/方案未指定时解析值回落重音键底色，永不透明。
 */
fun enterKeyBackgroundFor(colors: KeyboardColors.ColorScheme, tier: EnterKeyTier): Int =
    when (tier) {
        EnterKeyTier.Accent -> colors.resolvedEnterKeyAccentBackground
        EnterKeyTier.Neutral -> colors.resolvedEnterKeyNeutralBackground
    }

/**
 * 档位 → 回车前景（纯函数，可单测；与 [enterKeyBackgroundFor]
 * 成对决议）：普通档取普通档前景（包角色 enterKeyNeutralTextColor，
 * 缺省回落 resolvedKeyIcon），蓝档取蓝档前景（包角色
 * enterKeyAccentTextColor，缺省回落 resolvedAccentKeyIcon）。
 * 底色随档位变、前景不随档位变是暗红压深底的断环（对比度
 * 1.15），图标 tint 与文字标签必须同走本决议。
 */
fun enterKeyForegroundFor(colors: KeyboardColors.ColorScheme, tier: EnterKeyTier): Int =
    when (tier) {
        EnterKeyTier.Accent -> colors.resolvedEnterKeyAccentText
        EnterKeyTier.Neutral -> colors.resolvedEnterKeyNeutralText
    }

abstract class BaseKeyboard(
    context: Context,
    protected val colors: KeyboardColors.ColorScheme,
    private val keyLayout: List<List<KeyDef>>,
    /**
     * 单键补丁寻址（主题编辑器）：非空时在 init 里对 keyLayout
     * 打当前快照的补丁（SkinSnapshotStore.patchedKeyDefs，无补丁
     * 时原样返回同一对象，零开销）；空 = 不打补丁（旧行为）。
     * 寻址 id 即键盘运行时名（Qwerty/T9/…），与编辑器草稿的
     * KeyPath.layoutId 同一口径；预览与真机共用同一份打补丁代码。
     */
    private val patchLayoutId: String? = null,
    /** Optional relative heights for imported column layouts; null keeps legacy sizing. */
    private val rowHeightWeights: List<Float>? = null,
) : ConstraintLayout(context), IKeyboard {
    override var keyActionListener: KeyActionListener? = null
    private val previewPopup = KeyPreviewPopup(context)
    private val keyboardPopup = KeyboardPopup(context)
    // 复用坐标数组，避免每次按键分配
    private val keyLoc = IntArray(2)
    private val boardLoc = IntArray(2)
    protected val keyRows: List<ConstraintLayout>
    val rippleView: KeyboardRippleView

    /** 键面光效/键缝动效用户状态：构建时读一次，设置变更经窗口刷新重建键盘生效。 */
    private val effectState = runCatching { KeyEffectPrefs.load(context) }
        .getOrDefault(com.jobeen.hime.skin.effects.KeyEffectState())
    /** 键缝光层：总开关关时不挂载（零挂载），开时置于键帽之下。 */
    private var gapLightView: KeyGapLightView? = null
    private var gapRectsWidth = -1
    private var gapRectsHeight = -1

    private var spanPanelViews: List<KeyView> = emptyList()
    private var spaceKeyView: TextKeyView? = null
    /** 空格键的皮肤文案（建键时记下的布局 label；空串 = 皮肤未定义）。 */
    private var spaceKeySkinText: String? = null
    private var returnKeyView: ImageKeyView? = null
    /** 原始回车键定义：状态图标刷新也必须遵循布局显式 iconSlot。 */
    private var returnKeyDef: KeyDef? = null
    /** 回车键的稳定键 ID（建键时记下；数字键盘回车恒显出厂状态字形，见 updateEditorInfo）。 */

    /**
     * F07 分体配置（默认读偏好）：激活态默认 automatic（仅宽面
     * >600dp 分），手机竖屏不激活；子类可覆写以接布局级分体配置。
     * 读偏好异常回 null（不分），绝不拖垮键盘构建。
     */
    protected open val splitConfiguration: SplitConfiguration?
        get() = runCatching { MergeWiring.splitConfiguration(context) }.getOrNull()

    companion object {
        /**
         * 侧栏标点双表（M1：T9/Compact/T15 三处逐字相同的唯一实现；
         * T15 只合标点表，不合喂项决策）。
         */
        internal val FULL_WIDTH_PUNCTUATIONS: List<String> =
            listOf("，", "。", "？", "！", "：", "~", "...")
        internal val HALF_WIDTH_PUNCTUATIONS: List<String> =
            listOf(",", ".", "!", "?", ":", "~", "...")

        /**
         * 侧栏喂项决策（M1：原 T9Keyboard 与 CompactKeyboard 两处同形
         * resolveSidePanelItems 的唯一实现，纯函数）：
         * 有候选喂拼音；无候选且有 aux_bar 项时喂 aux_bar 项＋末尾
         * “自定义”入口；否则喂用户符号列＋入口（回落，入口已含在
         * symbolItems 内）。未走的分支不构建。
         * Generic 的 AUX_BAR/NUMERIC 分支口径不同（恒喂、不吃候选），
         * 不走本决策，见 GenericLayoutKeyboard。
         */
        internal fun resolveSidePanelItems(
            candidates: List<CandidatePinYin>,
            auxBarItems: List<KeyDef>,
            symbolItems: () -> List<KeyDef>,
            pinyinItems: () -> List<KeyDef>,
        ): List<KeyDef> = when {
            candidates.isNotEmpty() -> pinyinItems()
            auxBarItems.isNotEmpty() -> auxBarItems + SymbolKeyboard.customEntryDef()
            else -> symbolItems()
        }

        /**
         * 空格文案决议（空格标跟皮肤走）：皮肤空格文案非空时用皮肤文案；
         * 皮肤未定义空格文案（空串/缺失）时回落传入的方案名（现行行为）。
         * 纯函数，可单测；视图刷新本身依赖 Android View，走真机验收。
         */
        fun resolveSpaceText(skinText: String?, fallback: String): String {
            if (skinText.isNullOrEmpty()) return fallback
            // legacy bundle 路径空格文案即 $rimeSchemaName 原文：
            // 以回落方案名替换，禁原文上屏；解析后为空回落方案名。
            if (!containsPeerVariable(skinText)) return skinText
            return resolveSchemaNameVariable(skinText, fallback)
                .ifEmpty { fallback }
        }

        /**
         * 空格标决议（m5）：组字中标「选定」（压过皮肤文案与方案名），
         * 否则皮肤文案优先、无文案时回落方案名。纯函数，可单测。
         */
        fun resolveSpaceLabelText(
            composing: Boolean,
            confirmText: String,
            skinText: String?,
            fallback: String,
        ): String =
            if (composing) confirmText else resolveSpaceText(skinText, fallback)

        /**
         * 跨行键在某行的占位格列号（纯函数，可单测）：显式 spanCol
         * 按该行行内键数钳制；无显式值时靠右键（alignSpanEnd）在
         * 每行都放最后（= 该行行内键数），靠左键放行首（0）。
         * 起始行算出的列号只决定 span 视图自身的 bias，不决定
         * 其他行的占位格位置——九宫格回车键在第 3 行 spanCol=3，
         * 第 4 行有 4 个行内键，旧实现沿用 3 把占位格插在切换键
         * 前面，切换键被后画的跨行回车键盖住（.18 回归）；修后
         * 第 4 行列号为 4，占位格落在全部行内键之后。
         */
        fun spacerCol(spanCol: Int?, alignSpanEnd: Boolean, inRowCount: Int): Int =
            spanCol?.coerceIn(0, inRowCount) ?: if (alignSpanEnd) inRowCount else 0

        /** 行链一段：占位格（spacer）或行内键，宽为行宽占比。 */
        data class RowElement(val isSpacer: Boolean, val width: Float)

        /**
         * 行链装配顺序（纯函数，可单测）：行内键按序，spacer 插在
         * 其有效列号个键之后（列号 = 其左侧的行内键数）；同列多
         * span 按给定序（调用方须先按列号升序排）。宽：行内键乘
         * spanScale、spacer 取 span 自身宽（不缩放，与 span 视图恒对齐）。
         */
        fun assembleRowElements(
            inRowWidths: List<Float>,
            coveringCols: List<Int>,
            coveringWidths: List<Float>,
            spanScale: Float,
        ): List<RowElement> {
            require(coveringCols.size == coveringWidths.size)
            val elements = mutableListOf<RowElement>()
            var inserted = 0
            for ((keyIndex, width) in inRowWidths.withIndex()) {
                while (inserted < coveringCols.size && coveringCols[inserted] <= keyIndex) {
                    elements += RowElement(true, coveringWidths[inserted])
                    inserted++
                }
                elements += RowElement(false, width * spanScale)
            }
            while (inserted < coveringCols.size) {
                elements += RowElement(true, coveringWidths[inserted])
                inserted++
            }
            return elements
        }

        /**
         * 行高权重（纯函数，可单测）：显式权重合法（行数对齐、
         * 全正有限）时归一化；否则等分。行数 0 返回空表。
         */
        fun effectiveRowWeights(weights: List<Float>?, rowCount: Int): List<Float> {
            if (rowCount <= 0) return emptyList()
            val valid = weights?.takeIf {
                it.size == rowCount && it.all { w -> w.isFinite() && w > 0f }
            }
            if (valid == null) return List(rowCount) { 1f / rowCount }
            val total = valid.sumOf { it.toDouble() }
            if (!total.isFinite() || total <= 0.0) {
                return List(rowCount) { 1f / rowCount }
            }
            return valid.map { (it.toDouble() / total).toFloat() }
        }
    }

    /**
     * 布局键→视图注册表：组装期建成（行内键＋跨行键全量），不重建布局
     * 即可按 KeyDef 单键失效。键以布局的 KeyDef 本体标识（同一键盘
     * 实例内稳定；KeyDef 为 open class、按实例相等）。
     * M-H4：protected——子类按模型 def 取视图（如自定义布局找大写键）；
     * 视图只持 KeyDef.Appearance（无 behaviors），模型才是动作真相。
     */
    protected val keyViewsByDef: Map<KeyDef, KeyView>
    /** 由视图反查动作定义，供大写等动态槽位刷新复用显式 iconSlot。 */
    protected val keyDefsByView: Map<KeyView, KeyDef>
    /**
     * 本键盘有无专用换行键（回车精简决策输入，以键盘身份判定）：
     * 九宫格覆写为 true（第二行那颗专用换行键），其他键盘恒 false。
     * 只影响回车键决策与显示反推，不改任何键宽与布局。
     */
    open val hasDedicatedNewlineKey: Boolean = false
    /**
     * 回车键图标缓存：仅作显示去重（updateEditorInfo 内写），
     * 精简决策后不再决定行为——onAction 不许再读它做变换。
     */
    private var returnKeyIcon: Int = 0
    /** 回车两档底色上次应用的视图与底色（变化才重建背景，见 updateEditorInfo）。 */
    private var lastEnterKeyView: ImageKeyView? = null
    private var lastEnterBackground: Int? = null
    private var lastEnterForeground: Int? = null
    // m3：上次空框态（禁用字色守卫用，与底色守卫分开）。
    private var lastEnterDisabled: Boolean = false

    /**
     * B3 主题图标解析器：建键时按 Press 动作取槽位画主题图标；
     * 回车／大小写的状态态由 updateEditorInfo／子类刷新。
     * 懒加载：首次取图时才读活动图标主题（无主题／读失败时
     * 全回落，见 KeyIconResolver.forActiveTheme）。
     */
    protected val keyIconResolver: KeyIconResolver by lazy { KeyIconResolver.forActiveTheme(context) }
    /** G1 动态文字运行时跟随：可原地刷新文本的动态键（setter + 来源 + 静态回退）。 */
    private data class DynamicView(
        val setText: (String) -> Unit,
        val source: String,
        val fallback: String,
    )

    private val dynamicViews = mutableListOf<DynamicView>()

    /** 前景层实时变量刷新器（审计 K 余项：与主显动态键同批刷新）。 */
    private val foregroundDynamicViews = mutableListOf<KeyView.ForegroundDynamic>()

    /** 文字回车键刷新器（自定义布局的文本回车键，建键时按行为记下）。 */
    private val enterTextSetters = mutableListOf<(String) -> Unit>()
    // m2：文本回车键视图（与 enterTextSetters 同批登记；updateEditorInfo
    // 里同步刷两档底色与禁用字色，图标回车键另走 returnKeyView）。
    private val enterTextKeyViews = mutableListOf<KeyView>()

    // m5：空格组字态（组字中标「选定」）与上次回落文案（切回非组字
    // 态时恢复皮肤文案／方案名用）。
    private var spaceComposing: Boolean = false
    private var lastSpaceFallback: String = ""

    override fun updateSpaceKeyText(text: String) {
        // 参数 text 是回退值（方案名）：皮肤有空格文案时不用它，
        // 只有皮肤未定义空格文案时才写它（现行行为）；组字中标
        // 「选定」，压过皮肤文案与方案名（m5）。
        lastSpaceFallback = text
        applySpaceKeyText()
    }

    override fun updateSpaceKeyComposing(composing: Boolean) {
        if (spaceComposing == composing) return
        spaceComposing = composing
        applySpaceKeyText()
    }

    private fun applySpaceKeyText() {
        spaceKeyView?.updateText(
            resolveSpaceLabelText(
                composing = spaceComposing,
                confirmText = context.getString(R.string.space_key_confirm),
                skinText = spaceKeySkinText,
                fallback = lastSpaceFallback,
            ),
        )
    }

    /** 最近一次动态值（建键初值解析用，含方案名）。 */
    private var lastDynamicValues: Map<String, String> = emptyMap()

    override fun updateDynamicTexts(values: Map<String, String>) {
        lastDynamicValues = values
        for (dynamic in dynamicViews) {
            dynamic.setText(
                KeyActionMapping.resolveDynamicDisplayText(
                    dynamic.fallback, dynamic.source, values,
                ),
            )
        }
        // 前景层实时变量与主显同一供给、同一线程、同一批刷新。
        for (dynamic in foregroundDynamicViews) {
            dynamic.setText(
                KeyActionMapping.resolveForegroundLiveText(dynamic.template, values),
            )
        }
    }

    /**
     * B3：单键主题图标初态。取第一个 Press 行为的动作查槽位；
     * 有图则画到键面中央（ImageKeyView.applyThemeIcon），无图、
     * 无 Press 行为、加载失败时一律不动（回落现有逻辑）。
     * tint 取键的图标染色，基准边取键的图标尺寸（无则 24dp）。
     */
    private fun applyKeyThemeIcon(view: KeyView, def: KeyDef) {
        if (def.appearance.skinHidePrimaryText) return
        // 布局显式 iconSlot 优先于动作映射（drawableForKey 内决议）。
        val info = keyIconResolver.drawableInfoForKey(
            def = def,
            tintColor = view.themeIconTintColor,
            baseWidthPx = view.themeIconBasePx,
            baseHeightPx = view.themeIconBasePx,
        ) ?: return
        // M-H3：文字键（出厂空格键 keys.space）同样画主题图标；
        // 其余视图类型无主题图标能力时不动。
        when (view) {
            is ImageKeyView -> view.applyThemeIcon(info, view.themeIconTintColor)
            is TextKeyView -> view.applyThemeIcon(info, view.themeIconTintColor)
            is AltTextKeyView -> view.applyThemeIcon(info, view.themeIconTintColor)
            is ImageTextKeyView -> view.applyThemeIcon(info, view.themeIconTintColor)
            else -> return
        }
    }

    private fun textSetter(view: KeyView): ((String) -> Unit)? = when (view) {
        is TextKeyView -> { text -> view.updateText(text) }
        is AltTextKeyView -> { text -> view.updateText(text) }
        is ImageTextKeyView -> { text -> view.updateText(text) }
        else -> null
    }

    protected open fun updateSidePanel(items: List<KeyDef>) {
        spanPanelViews.filterIsInstance<SidePanelKeyView>().firstOrNull()?.updateItems(items)
    }

    protected open fun resetSidePanelPosition() {
        spanPanelViews.filterIsInstance<SidePanelKeyView>().firstOrNull()?.resetPosition()
    }

    fun setSidePanelItemListener(listener: (KeyboardAction) -> Unit) {
        spanPanelViews.filterIsInstance<SidePanelKeyView>().firstOrNull()
            ?.setOnItemActionListener(listener)
    }

    init {
        // 单键补丁（主题编辑器，见构造参数 patchLayoutId）：
        // init 内一律用打过补丁的 layout；无补丁时返回同一对象。
        val patched = patchLayoutId?.let {
            SkinSnapshotStore.patchedKeyDefs(it, keyLayout, colors)
        } ?: keyLayout
        // 风景主题逐键键帽：生效背景是风景底图时给字母/功能键写
        // 键帽资产 id（KeyView 面层异步解码）；单键补丁贴图优先，
        // 非风景主题原样返回同一对象。
        val themeStyled = KeyboardSkinRuntime.applyThemePackStyles(context, patched, colors, patchLayoutId)
        val layout = SceneryKeycaps.applyToRows(themeStyled, colors.backgroundImageAsset)
        /**
         * L1 跨行列模型：spanCol = 其左侧的行内键数（0 = 行首，
         * 已按起始行行内键数钳制）；null 列信息沿用 alignSpanEnd
         * 旧口径（左 → 0，右 → 起始行行内键数）。spanCol 只决定
         * span 视图自身的 bias；各行占位格的列号按该行各自的
         * 行内键数重算（见 [spacerCol]），不沿用起始行列号——
         * 否则行内键数多的行会把占位格插进键列中间。
         */
        data class SpanDef(
            val def: KeyDef,
            val startRow: Int,
            val endRow: Int,
            val spanCol: Int,
        )

        val spanDefs = mutableListOf<SpanDef>()
        for (ri in layout.indices) {
            val inRowCount = layout[ri].count { it.appearance.rowSpan <= 1 }
            for (def in layout[ri]) {
                if (def.appearance.rowSpan > 1) {
                    val col = spacerCol(
                        def.appearance.spanCol, def.appearance.alignSpanEnd, inRowCount,
                    )
                    spanDefs.add(
                        SpanDef(
                            def,
                            ri,
                            (ri + def.appearance.rowSpan - 1).coerceAtMost(layout.size - 1),
                            col,
                        )
                    )
                }
            }
        }
        val spanViews = spanDefs.map { createKeyView(it.def).also { v -> v.id = generateViewId() } }
        spanPanelViews = spanViews

        val registry = mutableMapOf<KeyDef, KeyView>()
        spanDefs.forEachIndexed { i, sd -> registry[sd.def] = spanViews[i] }

        // L1 每行列布局：覆盖 span（按本行有效列号升序，见 spacerCol）、缩放因子
        // spanScale = (1 − Σ覆盖 span 宽) / Σ行内键宽（行内键宽和
        // 为 0 时取 1）。不变量成立时（Σ行内键宽 + Σ覆盖 span 宽
        // = 1.0）spanScale = 1，旧布局逐像素不变；违反时行内键
        // 等比缩放、spacer 恒为 span 自身宽，行总和恒为 1.0、
        // 永不溢出（旧渲染以同口径缩放吸收超限，见 AGENTS.md
        // 行和不变量；行宽重推见 LayoutKeyDefBuilder 空白目标）。
        // rowSpans 每项为（跨行键定义，本行占位格列号）：同一跨行键
        // 在不同行的列号可以不同（靠右键在每行都放最后）。
        val rowSpans = layout.indices.map { rowIndex ->
            val partWidths = layout[rowIndex].filter { it.appearance.rowSpan <= 1 }
                .map { it.appearance.percentWidth }
            val inRowCount = partWidths.size
            val ordered = spanDefs.filter { rowIndex in it.startRow..it.endRow }
                .map { sd ->
                    sd to spacerCol(
                        sd.def.appearance.spanCol,
                        sd.def.appearance.alignSpanEnd,
                        inRowCount,
                    )
                }
                .sortedBy { (span, column) ->
                    span.def.appearance.spanStart?.takeIf { it.isFinite() && it in 0f..1f }
                        ?: (column.toFloat() / inRowCount.coerceAtLeast(1))
                }
            val columns = SpanColumnPlacement.columns(partWidths, ordered.map { (span, column) ->
                SpanColumnPlacement.Span(span.def.appearance.percentWidth, column, span.def.appearance.spanStart)
            })
            ordered.mapIndexed { index, (span, _) -> span to columns[index] }
        }
        // F07 分体缺口（行链内不可见占位格）：每行（拆点列号，缺口占比），
        // 未激活时全 null，行装配与旧口径一致。宽面（默认 >600dp）才
        // 激活；手机竖屏恒 null，逐像素不变。读偏好异常也全 null。
        val splitGaps: List<Pair<Int, Float>?> = runCatching {
            val cfg = splitConfiguration
            val dm = resources.displayMetrics
            val widthDp = (dm.widthPixels / dm.density).toDouble()
            // §3.2-19 折叠屏竖折痕：键盘铺满窗口时两半按折痕居中，缺口走
            // 折痕口径；悬浮/单手/横屏封顶不铺满窗口，折痕口径不适用
            // （[FoldKeyboardGeometry.splitPanels] 的 0.85 铺满规则再把一道关）。
            val foldPanels = if (MergeWiring.isFloatingOn(context) ||
                MergeWiring.oneHandMode(context) != OneHandMode.OFF ||
                MergeWiring.isLandscapeCentered(context)
            ) {
                null
            } else {
                FoldKeyboardGeometry.splitPanels(KeyboardFoldState.fold, 0f, widthDp.toFloat())
            }
            layout.indices.map { rowIndex ->
                val inRowCount = layout[rowIndex].count { it.appearance.rowSpan <= 1 }
                // S13：空格行按每半 ≥44dp 留底（空格优先于中缝），其余行旧口径。
                val hasSpaceKey = layout[rowIndex].any { def ->
                    def.behaviors.any {
                        it is KeyDef.Behavior.Press && it.action is KeyboardAction.SpaceAction
                    }
                }
                cfg?.gapSpacer(rowIndex, inRowCount, widthDp, hasSpaceKey, foldPanels)
            }
        }.getOrDefault(List(layout.size) { null })
        val rowSpanScales = layout.indices.map { rowIndex ->
            val parts = layout[rowIndex].filterNot { it.appearance.rowSpan > 1 }
            val inRowSum = parts.sumOf { it.appearance.percentWidth.toDouble() }.toFloat()
            // F07 分体缺口宽计入占位总和：行内键等比缩放让出缺口，
            // 行总和恒为 1.0；未激活时缺口宽为 0，旧口径不变。
            val spanSum = rowSpans[rowIndex]
                .sumOf { it.first.def.appearance.percentWidth.toDouble() }.toFloat() +
                (splitGaps[rowIndex]?.second ?: 0f)
            if (inRowSum > 0f) ((1f - spanSum) / inRowSum).coerceAtLeast(0f) else 1f
        }

        keyRows = layout.mapIndexed { rowIndex, row ->
            val parts =
                row.filterNot { it.appearance.rowSpan > 1 }
            val keyViews = parts.map { def -> createKeyView(def).also { registry[def] = it } }
            val covering = rowSpans[rowIndex]
            val spanScale = rowSpanScales[rowIndex]
            // F07 分体缺口：把缺口（列号，占比）并进占位格列/宽，
            // 与跨行键 spacer 同机制进同一条行链；未激活时合并
            // 结果与旧口径一致（mergeGap 原样返回）。
            val (mergedCols, mergedWidths) = SplitConfiguration.mergeGap(
                covering.map { it.second },
                covering.map { it.first.def.appearance.percentWidth },
                splitGaps[rowIndex],
            )
            // 透明占位格（L1）：INVISIBLE（占位不交互；GONE 会塌掉
            // 链宽），每覆盖 span 一个，宽 = span 自身 percentWidth
            // （不缩放，与 span 视图恒对齐）；分体缺口同样是
            // INVISIBLE 占位格，不交互、不画键。
            val spacerViews = mergedCols.map {
                View(context).apply {
                    visibility = View.INVISIBLE
                    id = generateViewId()
                }
            }
            // 合并链：行内键按序，spacer 插在其本行有效列号个键之后
            // （列号 = 其左侧的行内键数）；同列多 span 按 spanDefs 序。
            // 顺序与宽度的纯函数见 assembleRowElements（可单测）。
            val rowElements = assembleRowElements(
                parts.map { it.appearance.percentWidth },
                mergedCols,
                mergedWidths,
                spanScale,
            )
            var keyCursor = 0
            var spacerCursor = 0
            val elements = rowElements.map { element ->
                if (element.isSpacer) {
                    spacerViews[spacerCursor++] to element.width
                } else {
                    keyViews[keyCursor++] to element.width
                }
            }

            constraintLayout {
                elements.forEachIndexed { index, (view, width) ->
                    add(view, lParams {
                        // 行内键填满行高（v0.0.1.34 几何残口）：旧口径
                        // 只 centerVertically、键高随内容（文字/图文/
                        // 图标内在高各异），底行 ?123/句号/空格/中英
                        // 高低不齐、侧栏与发送键整列高与邻键错位。
                        // 填满后同行同高同底，键面间距只由 vMargin 定。
                        height = 0
                        topOfParent()
                        bottomOfParent()
                        if (index == 0) {
                            leftOfParent()
                            horizontalChainStyle = LayoutParams.CHAIN_PACKED
                        } else {
                            leftToRightOf(elements[index - 1].first)
                        }
                        if (index == elements.size - 1) {
                            rightOfParent()
                            horizontalChainStyle = LayoutParams.CHAIN_PACKED
                        } else {
                            rightToLeftOf(elements[index + 1].first)
                        }
                        matchConstraintPercentWidth = width
                    })
                }
                // 原 expandKeypressArea 分支已删：该开关恒 false、全仓
                // 无写入方，分支永不执行（死代码清理 L7）
            }
        }
        // 行高恒按权重分（无显式权重时等分）：旧口径行高随内容、
        // 链 spread 摊余量，各面行高与键高不一致（九宫格侧栏/
        // 发送键整列高、底行不齐）。等分后跨行键高恰为所跨行
        // 高之和，上下沿与邻键行界对齐。
        val validRowWeights = effectiveRowWeights(rowHeightWeights, keyRows.size)
        keyRows.forEachIndexed { index, row ->
            add(row, lParams {
                height = 0
                verticalWeight = validRowWeights[index]
                if (index == 0) verticalChainStyle = LayoutParams.CHAIN_SPREAD
                if (index == 0) topOfParent()
                else below(keyRows[index - 1])
                if (index == keyRows.size - 1) bottomOfParent()
                else above(keyRows[index + 1])
                // L1：行恒整行全宽（span 占位由行内 spacer 承担，
                // 不再把行夹在两侧 span 视图之间）。
                leftOfParent()
                rightOfParent()
            })
        }

        for (i in spanDefs.indices) {
            val sd = spanDefs[i]
            // bias 取起始行列布局：占位格左缘 = 前置行内键宽和 ×
            // spanScale + 前置 spacer 宽和；bias = 左缘 / (1 − span 宽)。
            // 旧布局（左右边缘 span）：左 span 左缘 0 → bias 0，右 span
            // 左缘 1−w → bias 1，与旧渲染逐像素一致。
            val startParts =
                layout[sd.startRow].filterNot { it.appearance.rowSpan > 1 }
            val startCovering = rowSpans[sd.startRow]
            val startScale = rowSpanScales[sd.startRow]
            var left = 0f
            for (other in startCovering) {
                if (other.first === sd) break
                left += other.first.def.appearance.percentWidth
            }
            val startColumn = startCovering.firstOrNull { it.first === sd }?.second ?: sd.spanCol
            left += startParts.take(startColumn)
                .sumOf { it.appearance.percentWidth.toDouble() }.toFloat() * startScale
            // Exact source columns remain stable even when neighboring columns
            // have different row cuts. Split mode reflows through the row spacers.
            if (splitGaps[sd.startRow] == null) {
                sd.def.appearance.spanStart?.takeIf { it.isFinite() && it in 0f..1f }?.let { left = it }
            }
            val spanWidth = sd.def.appearance.percentWidth
            val bias =
                if (1f - spanWidth > 0f) (left / (1f - spanWidth)).coerceIn(0f, 1f) else 0f
            add(spanViews[i], lParams {
                topToTop = keyRows[sd.startRow].id
                bottomToBottom = keyRows[sd.endRow].id
                leftOfParent()
                rightOfParent()
                horizontalBias = bias
                matchConstraintPercentWidth = spanWidth
            })
        }

        // 注册表收口：行内键在行装配时已记，跨行键在上文已记。
        keyViewsByDef = registry
        keyDefsByView = registry.entries.associate { (def, view) -> view to def }

        rippleView = KeyboardRippleView(context).apply {
            id = generateViewId()
            isClickable = false
            isEnabled = false
            isFocusable = false
        }
        add(rippleView, lParams {
            topOfParent()
            bottomOfParent()
            leftOfParent()
            rightOfParent()
        })
        if (effectState.gap.enabled) {
            val gapView = KeyGapLightView(context).apply {
                id = generateViewId()
                isClickable = false
                isEnabled = false
                isFocusable = false
                config = effectState.gap
                accentColor = colors.accentKeyBackground
            }
            add(gapView, lParams {
                topOfParent()
                bottomOfParent()
                leftOfParent()
                rightOfParent()
            })
            // 光层在键帽之下：移到子视图最前（先画）。
            val params = gapView.layoutParams
            removeView(gapView)
            addView(gapView, 0, params)
            gapLightView = gapView
        }
    }

    /** 键格矩形供给光层（语音行/脉冲单位）：尺寸变了才重算，不进按键热路径。 */
    private fun ensureGapRects() {
        val gapView = gapLightView ?: return
        if (gapRectsWidth == width && gapRectsHeight == height) return
        gapRectsWidth = width
        gapRectsHeight = height
        getLocationOnScreen(boardLoc)
        val rects = FloatArray(keyViewsByDef.size * 4)
        var i = 0
        for (key in keyViewsByDef.values) {
            key.getLocationOnScreen(keyLoc)
            rects[i * 4] = (keyLoc[0] - boardLoc[0]).toFloat()
            rects[i * 4 + 1] = (keyLoc[1] - boardLoc[1]).toFloat()
            rects[i * 4 + 2] = rects[i * 4] + key.width
            rects[i * 4 + 3] = rects[i * 4 + 1] + key.height
            i++
        }
        gapView.setKeyRects(rects, i)
    }

    override fun onVoiceAmplitude(amplitude: Float) {
        ensureGapRects()
        gapLightView?.voice(amplitude)
    }

    @SuppressLint("ClickableViewAccessibility")
    protected fun createKeyView(def: KeyDef): KeyView {
        return when (def.appearance) {
            is KeyDef.Appearance.AltText -> AltTextKeyView(context, colors, def.appearance)
            is KeyDef.Appearance.ImageText -> ImageTextKeyView(context, colors, def.appearance)
            is KeyDef.Appearance.Text -> TextKeyView(context, colors, def.appearance)
            is KeyDef.Appearance.Image -> ImageKeyView(context, colors, def.appearance)
            is KeyDef.Appearance.SidePannel -> SidePanelKeyView(context, colors, def.appearance)
        }.apply {
            // Pure layout insets have no gesture listeners, accessibility focus
            // or key effects. INVISIBLE keeps their measured width in the chain.
            if (def.appearance.visibility == View.INVISIBLE && def.behaviors.isEmpty() && def.popups.isNullOrEmpty()) {
                isClickable = false
                isFocusable = false
                isEnabled = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                return@apply
            }
            if (def.appearance.viewId == KeyView.button_return && this is ImageKeyView) {
                returnKeyView = this
                returnKeyDef = def
            }
            if (def.appearance.viewId == KeyView.button_space && this is TextKeyView) {
                spaceKeyView = this
                spaceKeySkinText =
                    (def.appearance as? KeyDef.Appearance.Text)?.displayText
                // 首帧不露占位原文：以已知方案名/回落文案先解析，
                // updateSpaceKeyText 到达后以专属决议覆盖。
                if (containsPeerVariable(spaceKeySkinText)) {
                    updateText(
                        resolveSpaceText(
                            spaceKeySkinText,
                            lastDynamicValues[
                                com.jobeen.hime.skin.model.DynamicTextSource
                                    .SCHEME_NAME.jsonName,
                            ] ?: lastSpaceFallback,
                        ),
                    )
                }
            }
            // B3 主题图标（建键初态）：按 Press 动作取槽位画主题图标；
            // 无图标（null）时不动，回落现有文字／icon 逻辑。回车与
            // 大小写的状态态分别由 updateEditorInfo 与子类刷新。
            // M-H3：文字键（出厂空格键）同样进主题图标路。
            if (this is ImageKeyView || this is TextKeyView ||
                this is AltTextKeyView || this is ImageTextKeyView
            ) {
                applyKeyThemeIcon(this, def)
            }
            borderStroke = KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(context)
            // 键面光效分项门（高亮/炫光/动画各自独立）。
            userHighlightEnabled = effectState.highlight
            userGlowEnabled = effectState.glow
            userAnimationEnabled = effectState.animation
            glowAccentColor = colors.accentKeyBackground
            // 手势可调口径（2026-10-29 批量第 4 项）：建键时按偏好注入，
            // 与滑动阈值同口径（建键时取值，下次键盘重建生效）
            longPressDelayMs = KeyboardManager.Keyboard.Gesture.getLongPressTimeoutMs(context).toLong()
            repeatIntervalMs = KeyboardManager.Keyboard.Gesture.getRepeatIntervalMs(context).toLong()
            doubleTapTimeoutMs = KeyboardManager.Keyboard.Gesture.getDoubleTapTimeoutMs(context).toLong()
            minSwipeVelocityPxPerSec =
                KeyboardManager.Keyboard.Gesture.getMinSwipeVelocityPxPerSec(context).toFloat()
            // 松开振动参与：按键面结构属性，实际发振由反馈缓存的开关 gating
            releaseFeedbackEnabled = true
            val slideStepChars = KeyboardManager.Keyboard.Gesture.getSlideStepChars(context)
            // 皮肤逐键音效注入（详设 §7.2-3）：解析结果已由覆写
            // 装配器挂在 def 上；出厂 def 两字段恒为默认，注入后
            // 播放路径与 1.1.14 一致
            skinSoundAssetId = def.skinSoundAssetId
            skinSoundMuted = def.skinSoundMuted
            // M-Y1：主题档位音注入（按第一个 Press 动作定档位；
            // 无 Press 行为时 null，DOWN 走标准音）。
            themeKeySoundAction = def.behaviors.firstNotNullOfOrNull { behavior ->
                (behavior as? KeyDef.Behavior.Press)?.action
            }
            themeKeySoundKind = themeKeySoundAction?.let { keySoundKindForPressAction(it) }
            // G1 前景多层叠加：视图建成后挂一次（文本/图标层压主文字之上）
            attachForegroundLayers()
            // 滑动方向指示：flag 为总闸，方向以合并后滑动行为为准
            // （含滑动切换键盘的 SwitchKeyboardTypeAction）。
            if (def.appearance.skinShowSwipeIndicators) {
                val swipes = def.behaviors.filterIsInstance<KeyDef.Behavior.Swipe>()
                attachSwipeIndicators(
                    hasUp = swipes.any { it.upAction != null },
                    hasDown = swipes.any { it.downAction != null },
                )
            }
            // 前景层实时变量：含变量的文本层刷新器随视图登记，
            // 与主显动态键同一批由 updateDynamicTexts 刷新。
            this@BaseKeyboard.foregroundDynamicViews += foregroundDynamics
            // 文字回车键跟随（回车文案跟 returnKeyType）：自定义布局
            // 的文本回车键（Press ReturnAction 的文本键）记下刷新器，
            // updateEditorInfo 按编辑框动作改文案；内置图标回车键
            // 另走图标（textSetter 对 ImageKeyView 为空，自然排除）。
            // 组字态通知 label 冻结：本键样式正被带 label 的通知锁定
            // 时不登记刷新器——updateEditorInfo 在每次重建后 switchTo
            // 里都会重发，登记了就会以“换行”盖掉锁定的通知文字
            // （如组字态“确认”）；锁清除后下一次重建恢复登记。
            if (def.behaviors.any { b ->
                    b is KeyDef.Behavior.Press && b.action is KeyboardAction.ReturnAction
                }) {
                textSetter(this)?.let {
                    enterTextSetters += it
                    // m2：文本回车键视图同步登记（底色／禁用字色用）。
                    enterTextKeyViews += this
                }
            }
            // G1 动态文字运行时跟随：记下可刷新文本的动态键
            // （来源 + 静态回退），供 updateDynamicTexts 原地刷新。
            val dynamicSource = def.appearance.skinDynamicText
            if (dynamicSource != null) {
                textSetter(this)?.let { setter ->
                    dynamicViews += DynamicView(
                        setter,
                        dynamicSource,
                        def.appearance.skinDynamicFallback ?: (displayText ?: ""),
                    )
                }
            }
            // legacy bundle 等路径键面文案含 $rimeSchemaName 等对端
            // 变量且无动态来源登记时，按模板登记刷新（与前景层同一
            // 供给链），初值以最近动态值解析，永不原文上屏。空格键
            // 除外：走专属决议（resolveSpaceText，含组字「选定」优先）。
            val labelTemplate = (def.appearance as? KeyDef.Appearance.Text)
                ?.displayText
            if (dynamicSource == null && this !== spaceKeyView &&
                containsPeerVariable(labelTemplate)) {
                textSetter(this)?.let { setter ->
                    setter(resolvePeerVariables(labelTemplate!!, lastDynamicValues))
                    this@BaseKeyboard.foregroundDynamicViews +=
                        KeyView.ForegroundDynamic(labelTemplate, setter)
                }
            }
            val altTemplate = (def.appearance as? KeyDef.Appearance.AltText)
                ?.altText
            if (containsPeerVariable(altTemplate) && this is AltTextKeyView) {
                val setter: (String) -> Unit = { text -> altText.text = text }
                setter(resolvePeerVariables(altTemplate!!, lastDynamicValues))
                this@BaseKeyboard.foregroundDynamicViews +=
                    KeyView.ForegroundDynamic(altTemplate, setter)
            }
            onPressedChanged = { key ->
                val pressAction = def.behaviors
                    .filterIsInstance<KeyDef.Behavior.Press>().firstOrNull()?.action
                // 按键气泡：按下即弹（开关门控在 showPreview 内
                // 再查一次），松手清除；长按弹窗接管后由其路径
                // 覆盖。功能键（无文字）不弹。
                if (key.isPressed) {
                    if (shouldShowKeyBubble(
                            com.jobeen.hime.input.KeyboardPagePrefs
                                .isKeyBubbleEnabled(context),
                            key.displayText,
                        )
                    ) {
                        showPreview(key)
                    }
                } else {
                    previewPopup.dismiss()
                }
                if (key.isPressed) {
                    val isSwitchAction = def.behaviors.any { b ->
                        b is KeyDef.Behavior.Press && (b.action is KeyboardAction.LayoutSwitchAction || b.action is KeyboardAction.RotateSchema || b.action is KeyboardAction.ResumeAction)
                    }
                    if (!isSwitchAction) {
                        key.getLocationOnScreen(keyLoc)
                        this@BaseKeyboard.getLocationOnScreen(boardLoc)
                        val cx = keyLoc[0] + key.width / 2f - boardLoc[0]
                        val cy = keyLoc[1] + key.height / 2f - boardLoc[1]
                        rippleView.startRipple(cx, cy, key)
                    }
                    // 键缝动效按下触发：删除往里收、切换扩散、其余打字往外；
                    // 空格/回车的上屏色带在松手时发（见下）。
                    gapLightView?.let { gap ->
                        ensureGapRects()
                        key.getLocationOnScreen(keyLoc)
                        this@BaseKeyboard.getLocationOnScreen(boardLoc)
                        val left = (keyLoc[0] - boardLoc[0]).toFloat()
                        val top = (keyLoc[1] - boardLoc[1]).toFloat()
                        val right = left + key.width
                        val bottom = top + key.height
                        when (pressAction) {
                            is KeyboardAction.BackspaceAction,
                            is KeyboardAction.DeleteForwardAction,
                            is KeyboardAction.DeleteTextAction,
                            is KeyboardAction.ClearAction ->
                                gap.press(KeyGapEvent.DELETE, left, top, right, bottom)
                            is KeyboardAction.CapsAction,
                            is KeyboardAction.LayoutSwitchAction,
                            is KeyboardAction.LangSwitchAction,
                            is KeyboardAction.ToggleAsciiModeAction,
                            is KeyboardAction.RotateSchema,
                            is KeyboardAction.SwitchSchemaByValue,
                            is KeyboardAction.SelectSchema,
                            is KeyboardAction.SwitchKeyboardTypeAction,
                            is KeyboardAction.ResumeAction,
                            is KeyboardAction.MomentaryShiftAction,
                            is KeyboardAction.ToggleTraditionalAction ->
                                gap.band(
                                    KeyGapEvent.SWITCH, KeyGapLightView.BAND_WAVE,
                                    left, top, right, bottom,
                                )
                            is KeyboardAction.SpaceAction,
                            is KeyboardAction.ReturnAction -> Unit
                            else -> gap.press(KeyGapEvent.TYPING, left, top, right, bottom)
                        }
                        val hasLongPress = def.behaviors.any {
                            it is KeyDef.Behavior.LongPress
                        } || !def.popups.isNullOrEmpty()
                        if (hasLongPress) {
                            gap.holdStart(left, top, right, bottom, key.longPressDelayMs)
                        }
                    }
                } else {
                    gapLightView?.let { gap ->
                        gap.holdEnd()
                        key.getLocationOnScreen(keyLoc)
                        this@BaseKeyboard.getLocationOnScreen(boardLoc)
                        val left = (keyLoc[0] - boardLoc[0]).toFloat()
                        val top = (keyLoc[1] - boardLoc[1]).toFloat()
                        val right = left + key.width
                        val bottom = top + key.height
                        when (pressAction) {
                            is KeyboardAction.SpaceAction -> gap.band(
                                KeyGapEvent.COMMIT, KeyGapLightView.BAND_RISE,
                                left, top, right, bottom,
                            )
                            is KeyboardAction.ReturnAction -> gap.band(
                                KeyGapEvent.COMMIT, KeyGapLightView.BAND_SWEEP,
                                left, top, right, bottom,
                            )
                            else -> Unit
                        }
                    }
                }
            }
            if (this is SidePanelKeyView) {
                onRippleRequest = { screenX, screenY ->
                    // 复用类级 boardLoc：与 onPressedChanged 同为触摸线程
                    // 同步使用、取到坐标立即消费，不存在交错改写窗口，
                    // 不再每次侧栏波纹新建 IntArray
                    this@BaseKeyboard.getLocationOnScreen(boardLoc)
                    rippleView.startRipple(screenX - boardLoc[0], screenY - boardLoc[1], this)
                }
            }
            // 单槽位监听的合成（审计 I-M1）：同一键上的 Popup 长按与
            // LongPress 行为、Swipe 与 SwipeMoveCursor 各自共用一个
            // 监听槽位，直接赋值会让后者覆盖前者。本处只收集，到循环
            // 后统一装一个合成监听（见文末安装点）；弹窗优先于长按
            // 动作（弹窗接管长按槽，见 layoutSwitchKey 注释），滑动
            // 与慢滑移光标分属不同手势相位、两者都跑。
            val longClickHandlers = mutableListOf<View.OnLongClickListener>()
            // 手势 handler 只取 Event（不取 View）：合成核是纯函数，
            // 可 JVM 单测；安装点再包一层 OnGestureListener。
            val gestureHandlers = mutableListOf<(CustomGestureView.Event) -> Boolean>()
            // Swipe 分支解出的纵向阈值（双声明时 SwipeMoveCursor 的
            // 800dp 不得盖掉它，见文末阈值调和）。
            var swipeThresholdYFromSwipe: Float? = null
            var hasSwipeBehavior = false
            var hasMoveCursorBehavior = false
            def.popups?.forEach { popup ->
                when (popup) {
                    is KeyDef.Popup.Preview -> {
                        longClickHandlers += View.OnLongClickListener {
                            showPreview(it as KeyView)
                            true
                        }
                        onTouchUpListener = { previewPopup.dismiss() }
                    }

                    is KeyDef.Popup.Keyboard -> {
                        var gridHighlight: Int? = null
                        var gridSpec: SymbolGridSpec? = null
                        var originX = 0f
                        var initialMove = true
                        setOnTouchListener { view, event ->
                            when (event.actionMasked) {
                                android.view.MotionEvent.ACTION_MOVE -> {
                                    if (keyboardPopup.isShowing()) {
                                        if (initialMove) {
                                            originX = event.x
                                            initialMove = false
                                            // 接线轮 R6：单行格＝弹出项本身（无空位），
                                            // 步距＝itemStep、抖动＝半步，复现旧 roundToInt 手感；
                                            // dy=0（单行忽略纵向漂移）。
                                            val start = keyboardPopup.selectedIndex
                                            gridHighlight = start
                                            gridSpec = SymbolGridSpec.create(
                                                cells = popup.keys.map { keyboardPopup.itemLabel(it) },
                                                columns = popup.keys.size,
                                                anchorIndex = start,
                                                defaultIndex = start,
                                                cellSizePx = keyboardPopup.itemStep,
                                                sensitivity = 1f,
                                                jitterPx = keyboardPopup.itemStep / 2f,
                                            )
                                        }
                                        val spec = gridSpec ?: return@setOnTouchListener true
                                        val h = SymbolGridResolver.highlightFor(
                                            spec, event.x - originX, 0f,
                                        )
                                        if (h != gridHighlight) {
                                            gridHighlight = h
                                            if (h != null) keyboardPopup.selectIndex(h)
                                            else keyboardPopup.clearSelection()
                                            InputFeedbacks.hapticFeedback(view)
                                        }
                                        return@setOnTouchListener true
                                    }
                                }

                                android.view.MotionEvent.ACTION_CANCEL -> {
                                    // §3.1-7 触摸取消后符号可再点：CANCEL 不走
                                    // onTouchUpListener，弹窗不关会一直挡着本键；
                                    // 先关弹窗、清高亮，不提交（与出界取消同口径）。
                                    if (keyboardPopup.isShowing()) {
                                        keyboardPopup.dismiss()
                                        gridHighlight = null
                                    }
                                }

                                else -> {}
                            }
                            false
                        }
                        longClickHandlers += View.OnLongClickListener {
                            showKeyboardPopup(it as KeyView, popup.keys, popup.initialSelectedIndex)
                            gridHighlight = keyboardPopup.selectedIndex
                            initialMove = true
                            true
                        }
                        onTouchUpListener = {
                            if (keyboardPopup.isShowing()) {
                                // 接线轮 R6：出界取消（highlight 为 null）时只关闭不提交；
                                // 回界内恢复后抬手照常提交恢复格。
                                val h = gridHighlight
                                if (h != null) {
                                    popup.keys.getOrNull(h)?.let { onAction(it) }
                                }
                                keyboardPopup.dismiss()
                                gridHighlight = null
                            }
                        }
                    }

                    else -> {}
                }
            }
            // 按住上档标记（审计 E：momentary shift）：循环结束
            // 后再链式接线（见循环后），避免与 popups/语音分支
            // 的单槽位监听互相覆盖。
            var hasMomentaryShift = false
            // §3.1-12 多指 hold 追踪：本键有 Press 分支（设了
            // onTouchDownListener、调 pressDown）时才在循环后链抬手释放；
            // 按住上档键不走点击分发，不计入。
            var hasPressBehavior = false
            // 空格移光标状态机（C20）：行为循环里建、循环后链语音
            // 接管标记；同一键只有一个空格行为，最多一个实例。
            var spaceCursorDrag: SpaceCursorDrag? = null
            var repeatEpoch: Long? = null
            var hasRepeatBehavior = false
            def.behaviors.forEach { behavior ->
                when (behavior) {
                    is KeyDef.Behavior.Press -> {
                        if (behavior.action is KeyboardAction.MomentaryShiftAction) {
                            // 按住上档不走点击分发：按下/抬手由文末
                            // 链式钩子驱动大写状态（无点击语义）。
                            hasMomentaryShift = true
                        } else {
                            setOnClickListener({
                                // 分发期状态解析（审计 E：preedit >
                                // uppercased > normal）：组合与大写在点击
                                // 瞬间求值，不在装配期定死。
                                onAction(
                                    resolvePressAction(
                                        behavior,
                                        KeyboardStateManager.isComposingNow,
                                        isUppercased,
                                    )
                                )
                            })
                            // §3.1-12 按键推测：按下（ACTION_DOWN）时先算。
                            // 与点击同一解析（按下瞬间求值）；单槽位监听只
                            // 追加不覆盖（按住上档的链式钩子在循环后仍会
                            // 链上 prevDown）。长按/滑动不另处理：抬手非
                            // 点按时 take 恒 miss，引擎侧自动撤回。
                            // 多指 hold 追踪：本键按下即计一次，抬手释放
                            // 由循环后链式钩子统一接（见 hasPressBehavior）。
                            hasPressBehavior = true
                            val prevDown = onTouchDownListener
                            onTouchDownListener = { v ->
                                prevDown?.invoke(v)
                                onKeyDown(
                                    resolvePressAction(
                                        behavior,
                                        KeyboardStateManager.isComposingNow,
                                        isUppercased,
                                    )
                                )
                            }
                        }
                    }

                    is KeyDef.Behavior.LongPress -> {
                        longPressEnabled = true
                        longClickHandlers += View.OnLongClickListener {
                            val action = behavior.action
                            if (action is KeyboardAction.VoiceInputAction) {
                                // 语音长按穿线：把触发瞬间记下的指针 id 带上，
                                // 父容器从录音开始就认这根手指，不等首次 MOVE
                                onAction(
                                    KeyboardAction.VoiceInputAction(
                                        pointerId = (it as? CustomGestureView)?.longPressPointerId ?: -1
                                    )
                                )
                            } else if (action is KeyboardAction.VoiceToAiAction) {
                                // 语音发 AI 长按穿线：与纯语音同一套指针认领
                                onAction(
                                    KeyboardAction.VoiceToAiAction(
                                        pointerId = (it as? CustomGestureView)?.longPressPointerId ?: -1
                                    )
                                )
                            } else {
                                onAction(action)
                            }
                            true
                        }
                        if (behavior.action is KeyboardAction.VoiceInputAction ||
                            behavior.action is KeyboardAction.VoiceToAiAction
                        ) {
                            // 语音拖拽需要 swipeEnabled=true，否则 MOVE 在 longPressTriggered
                            // 时会提前 return，打乱手势状态（v1.0.972 删除 SwipeMoveCursor
                            // 后引入的问题）。这里只开 flag，不加光标移动逻辑。
                            swipeEnabled = true
                            // 语音长按的取消改走位移判据（20dp）：默认的
                            // 24px 步进/出界摘除会被拇指沉降漂移误触、
                            // 把长按吃成普通空格（审计 G1）；慢滑移光标
                            // 的大位移仍能自然摘除。只设这一个视图，
                            // 其他键的长按口径不变。
                            longPressCancelSlopPx = dp(20f)
                            onTouchMoveListener = { pointerId, rawX, rawY ->
                                onAction(KeyboardAction.VoiceDragPosition(pointerId, rawX, rawY))
                            }
                            onTouchUpListener = {
                                onAction(KeyboardAction.VoiceDragUp)
                            }
                        }
                    }

                    is KeyDef.Behavior.Repeat -> {
                        repeatEnabled = true
                        hasRepeatBehavior = true
                        onRepeatListener = {
                            val captured = repeatEpoch
                            if (captured != null &&
                                captured == com.jobeen.hime.base.speech.SherpaSpeechClient
                                    .currentEditorEpoch()
                            ) {
                                onAction(behavior.action)
                            }
                        }
                    }

                    is KeyDef.Behavior.Swipe -> {
                        swipeEnabled = true
                        // G1 左右滑：仅当左右动作至少其一存在时开 X 阈值，
                        // 否则 X 阈值仍为 800dp（与旧行为一致，纵滑不受横向漂移干扰）。
                        val hasHorizontal = behavior.leftAction != null ||
                            behavior.rightAction != null
                        // 滑动触发距离（2026-10-28 截图 6 项）：逐键 > 皮肤 > 设置 > 36dp；
                        // 800dp 等效禁用槽原样保留，不走可调解析。
                        val threshold = SwipeThresholds.resolve(
                            null,
                            null,
                            KeyboardManager.Keyboard.SwipeThreshold.getDp(context),
                        )
                        swipeThresholdX = dp(if (hasHorizontal) threshold else 800f)
                        swipeThresholdY = dp(threshold)
                        hasSwipeBehavior = true
                        swipeThresholdYFromSwipe = swipeThresholdY
                        gestureHandlers += { event ->
                            when (event.type) {
                                // 滑动方向前景色（审计 E）：滑动中按方向
                                // 暂显该方向色（仅上/下有样式槽），抬手/
                                // 取消恢复默认色；无样式时全程默认色。
                                CustomGestureView.GestureType.Move -> {
                                    applyTransientSwipeColor(
                                        this,
                                        def,
                                        swipeDirectionFor(
                                            hasHorizontal,
                                            event.totalX,
                                            event.totalY,
                                        ),
                                    )
                                    false
                                }

                                CustomGestureView.GestureType.Up -> {
                                    clearTransientSwipeColor(this, def)
                                    if (!event.consumed) {
                                        val action = resolveSwipeAction(
                                            behavior,
                                            swipeDirectionFor(
                                                hasHorizontal,
                                                event.totalX,
                                                event.totalY,
                                            ),
                                            KeyboardStateManager.isComposingNow,
                                        )
                                        if (action != null) {
                                            onAction(action)
                                            true
                                        } else false
                                    } else false
                                }

                                CustomGestureView.GestureType.Cancel -> {
                                    clearTransientSwipeColor(this, def)
                                    false
                                }

                                else -> false
                            }
                        }
                    }

                    is KeyDef.Behavior.DoubleTap -> {
                        doubleTapEnabled = true
                        onDoubleTapListener = { onAction(behavior.action) }
                    }

                    is KeyDef.Behavior.SwipeMoveCursor -> {
                        swipeEnabled = true
                        hasMoveCursorBehavior = true
                        swipeThresholdX = dp(32f)
                        // 纵向滑动不处理，阈值设大等效禁用
                        swipeThresholdY = dp(800f)
                        // 空格滑行移光标（C20）：起步 14dp 横向占优、慢滑
                        // 24dp/字、快滑 12dp/字（带迟滞），只动光标、不动
                        // 候选。计步不走 countX（32dp 固定步进），走原始 x
                        // 的 SpaceCursorDrag；阈值两行只留给同键 Swipe 的
                        // 计步与长按摘除，行为不变。门控在创建前读一次
                        // （设置页“空格滑行移光标”，默认开）。
                        val spaceCursorEnabled = MergeWiring.isSpaceCursorDragEnabled(context)
                        val cursorDrag = SpaceCursorDrag()
                        spaceCursorDrag = cursorDrag
                        gestureHandlers += { event ->
                            when (event.type) {
                                CustomGestureView.GestureType.Down -> {
                                    cursorDrag.onDown(
                                        event.x, event.y,
                                        resources.displayMetrics.density,
                                    )
                                    false
                                }

                                CustomGestureView.GestureType.Move -> {
                                    val result = cursorDrag.onMove(
                                        event.x, event.y,
                                        SystemClock.uptimeMillis(),
                                        // 空格滑行开关：创建前读一次偏好，
                                        // 关时不起步（同键 Swipe 计步与长按
                                        // 行为不变）。外部皮肤「键盘设置 · 划动调整
                                        // 预编辑光标位置」：组字中滑行移动预编辑
                                        // 光标受该开关控制（默认关）。
                                        settingOn = spaceCursorEnabled &&
                                            (!KeyboardStateManager.isComposingNow ||
                                                com.jobeen.hime.input.KeyboardPagePrefs
                                                    .isSwipePreeditCursorEnabled(context)),
                                        // 弹窗等覆盖层出现时不起步。
                                        isIdle = !keyboardPopup.isShowing(),
                                    )
                                    gapLightView?.let { gap ->
                                        getLocationOnScreen(keyLoc)
                                        this@BaseKeyboard.getLocationOnScreen(boardLoc)
                                        gap.bead(
                                            keyLoc[0] - boardLoc[0] + event.x,
                                            (keyLoc[1] - boardLoc[1]).toFloat(),
                                            result.entered,
                                        )
                                        if (result.steps != 0) gap.beadTick()
                                    }
                                    if (result.entered) {
                                        // 起步即取消待发长按：起步位移 14dp
                                        // 小于语音长按的 20dp 摘除位移，起步
                                        // 后静止不动仍会在时限到时触发语音。
                                        cancelPendingLongPress()
                                        InputFeedbacks.hapticFeedback(this, true)
                                    }
                                    if (result.steps != 0) {
                                        val direction = if (result.steps > 0) 1 else -1
                                        // 滑动步长：每步进移动 slideStepChars 个字符（默认 1）
                                        repeat(kotlin.math.abs(result.steps) * slideStepChars) {
                                            onAction(KeyboardAction.CursorMoveAction(direction))
                                        }
                                        if (result.tick) InputFeedbacks.hapticFeedback(this)
                                    }
                                    // 起步即消费：起步后抬手不再触发按键点击（空格）；
                                    // 未起步的小抖动不消费，仍可点按。
                                    result.consumed
                                }

                                else -> {
                                    cursorDrag.reset()
                                    gapLightView?.beadEnd()
                                    false
                                }
                            }
                        }
                    }
                }
            }
            // 长按面板挂载：仅无工厂长按的键才挂接——有 Preview/
            // Keyboard 弹窗或 LongPress 行为的键保持原行为；
            // 网格版优先，网格无效时回落旧版单行。挂接位置在
            // 行为循环之后、按住上档链式接线之前，使上档链式
            // 钩子能追加在面板的抬手回调之后。
            val hasFactoryLongPress = def.popups?.any {
                it is KeyDef.Popup.Preview || it is KeyDef.Popup.Keyboard
            } == true || def.behaviors.any { it is KeyDef.Behavior.LongPress }
            // t9Symbols 集合键分区提交（Bin 皮肤左竖栏 tall 键）：
            // 前景层四符号纵向排布，抬手按 Y 落区提交对应符号；
            // 滑出键界抬手不提交（与长按面板“出界取消”同口径）。
            // 链式追加在既有抬手坐标钩子之后，不盖面板/上档接线；
            // 不消费触摸（按压动效与音效走正常按键路径，tap none 本身无动作）。
            val zoneSymbols = def.appearance.symbolZoneSymbols
            if (!zoneSymbols.isNullOrEmpty()) {
                val prevRelease = onReleasePointListener
                onReleasePointListener = { v, x, y ->
                    prevRelease?.invoke(v, x, y)
                    if (x in 0f..v.width.toFloat() && y in 0f..v.height.toFloat()) {
                        val zone = ((y / v.height.toFloat()) * zoneSymbols.size)
                            .toInt().coerceIn(0, zoneSymbols.size - 1)
                        zoneSymbols.getOrNull(zone)?.let { symbol ->
                            onAction(KeyboardAction.KeySequenceAction(symbol))
                        }
                    }
                }
            }
            // §3.1-12 多指 hold 追踪：ACTION_CANCEL 不走 onTouchUpListener
            // （见 CustomGestureView），取消的按下须经手势 Cancel 事件
            // 释放——与抬手释放同门控（hasPressBehavior）。注册须在合成
            // 监听安装之前：纯 Press 键（无其他手势 handler）若此时不注
            // 册，onGestureListener 装不上、收不到 Cancel，漏计数仍在。
            if (hasPressBehavior) {
                gestureHandlers += keyPressCancelReleaseHandler()
            }
            // 单槽位监听合成安装（审计 I-M1）：循环里只收集、到此才
            // 装一个合成监听，弹窗／长按、滑动／移光标不再互相覆盖。
            if (longClickHandlers.isNotEmpty()) {
                setOnLongClickListener(combineLongClickListeners(longClickHandlers))
            }
            if (gestureHandlers.isNotEmpty()) {
                val composedGestures = composeGestureHandlers(gestureHandlers)
                onGestureListener = CustomGestureView.OnGestureListener { _, event ->
                    composedGestures(event)
                }
            }
            // 双声明阈值调和：SwipeMoveCursor 的 800dp 纵向禁用不得
            // 盖掉 Swipe 的纵向阈值；横向取两者较小值（移光标 32dp
            // 与滑动阈值谁更灵敏听谁的）。
            if (hasSwipeBehavior && hasMoveCursorBehavior) {
                swipeThresholdX = minOf(swipeThresholdX, dp(32f))
                swipeThresholdYFromSwipe?.let { swipeThresholdY = it }
            }
            // 语音长按接管（C20）：onTouchMoveListener 只在长按已触发
            // 后才被回调，链上标记后本按压不再起步移光标（语音拖动
            // 独占手势）。链在循环后：LongPress 分支与 SwipeMoveCursor
            // 分支在 behaviors 集合里的先后次序不定，循环内链会漏。
            val cursorDrag = spaceCursorDrag
            val prevTouchMove = onTouchMoveListener
            if (cursorDrag != null && prevTouchMove != null) {
                onTouchMoveListener = { pointerId, rawX, rawY ->
                    cursorDrag.markVoiceOwned()
                    prevTouchMove(pointerId, rawX, rawY)
                }
            }
            if (hasRepeatBehavior) {
                val prevDownForRepeat = onTouchDownListener
                onTouchDownListener = { v ->
                    repeatEpoch =
                        com.jobeen.hime.base.speech.SherpaSpeechClient.currentEditorEpoch()
                    prevDownForRepeat?.invoke(v)
                }
            }
            if (hasMomentaryShift) {
                // 按住上档链式接线：popups/语音分支已占位时
                // 不得覆盖（单槽位监听），一律追加在原监听之后；
                // 循环后接线与 Set 迭代顺序无关。
                val prevDown = onTouchDownListener
                val prevUp = onTouchUpListener
                onTouchDownListener = { v ->
                    prevDown?.invoke(v)
                    onMomentaryShiftDown()
                }
                onTouchUpListener = { v ->
                    prevUp?.invoke(v)
                    onMomentaryShiftUp()
                }
            }
            if (hasPressBehavior) {
                // §3.1-12 多指 hold 追踪：抬手释放一次。链在循环最后，
                // 盖住各分支对 onTouchUpListener 的覆写（语音长按分支
                // 直接赋值会盖掉 Press 分支的链）。ACTION_CANCEL 不走
                // onTouchUpListener，取消释放由安装点前的 Cancel 手势
                // handler 接（见上）；onFinishInputView 的 reset 仍作兜底。
                val prevUp = onTouchUpListener
                onTouchUpListener = { v ->
                    prevUp?.invoke(v)
                    KeyPressOrder.release()
                }
            }
        }
    }

    private fun showPreview(view: KeyView) {
        // 外部皮肤「键盘设置 · 按键气泡」：关闭时不弹按键气泡预览。
        if (!com.jobeen.hime.input.KeyboardPagePrefs.isKeyBubbleEnabled(context)) return
        val text = view.displayText ?: return
        // 逐键短按气泡（hintStyle）：尺寸与溢出检测由皮肤逐键
        // 指定，未配时弹窗走默认尺寸与顶层 bubbleOverflowCheck。
        val hintBubble = view.def.skinHintBubble
        previewPopup.show(
            anchor = view,
            text = text,
            bubbleWidthPx = hintBubble?.size?.let { context.dp(it.width).toInt() },
            bubbleHeightPx = hintBubble?.size?.let { context.dp(it.height).toInt() },
            checkOverflow = hintBubble?.checkIfOverflowsParentHeight,
            textColor = when (view.def.variant) {
                KeyDef.Appearance.Variant.Normal, KeyDef.Appearance.Variant.AltForeground -> colors.keyText
                KeyDef.Appearance.Variant.Alternative -> colors.specialKeyText
                KeyDef.Appearance.Variant.Accent -> colors.accentKeyText
                KeyDef.Appearance.Variant.None -> colors.keyText
            },
            bgColor = when (view.def.variant) {
                KeyDef.Appearance.Variant.Normal, KeyDef.Appearance.Variant.AltForeground -> colors.keyBackground
                KeyDef.Appearance.Variant.Alternative -> colors.specialKeyBackground
                KeyDef.Appearance.Variant.Accent -> colors.accentKeyBackground
                KeyDef.Appearance.Variant.None -> Color.TRANSPARENT
            },
        )
    }

    private fun showKeyboardPopup(
        view: KeyView,
        keys: List<KeyboardAction>,
        initialSelectedIndex: Int? = null,
    ) {
        keyboardPopup.show(
            anchor = view,
            items = keys,
            textColor = when (view.def.variant) {
                KeyDef.Appearance.Variant.Normal, KeyDef.Appearance.Variant.AltForeground -> colors.keyText
                KeyDef.Appearance.Variant.Alternative -> colors.specialKeyText
                KeyDef.Appearance.Variant.Accent -> colors.accentKeyText
                KeyDef.Appearance.Variant.None -> colors.keyText
            },
            bgColor = colors.keyBackground,
            keyBgColor = when (view.def.variant) {
                KeyDef.Appearance.Variant.Normal, KeyDef.Appearance.Variant.AltForeground -> colors.keyBackground
                KeyDef.Appearance.Variant.Alternative -> colors.specialKeyBackground
                KeyDef.Appearance.Variant.Accent -> colors.accentKeyBackground
                KeyDef.Appearance.Variant.None -> Color.TRANSPARENT
            },
            keyPressedColor = LONG_PRESS_HIGHLIGHT_BLUE,
            initialSelectedIndex = initialSelectedIndex,
        )
    }




    /** §3.1-12 按键推测：按下分发（只排队先算，不在主线程算）。 */
    protected open fun onKeyDown(action: KeyboardAction) {
        // 多指 hold 追踪：先计本次按下，返回值（按下前是否空闲）随动作
        // 一并传给监听方作先算准入；抬手释放由循环后链式钩子接。
        val wasIdle = KeyPressOrder.pressDown()
        keyActionListener?.onKeyDown(action, wasIdle)
    }

    protected open fun onAction(action: KeyboardAction) {
        // 左竖栏“自定义”入口就地处理：直接起左侧符号栏设置页，
        // 不下发引擎、不进服务分发（九宫格／紧凑／自创布局共用）。
        if (action is KeyboardAction.OpenSymbolBarSettingsAction) {
            val intent = Intent(context, com.jobeen.hime.ui.SymbolBarSettingsActivity::class.java)
                .putExtra(
                    com.jobeen.hime.ui.SymbolBarSettingsActivity.EXTRA_KIND,
                    action.kind.name,
                )
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            return
        }
        // 性能埋点（2026-10-29 item-1 B）：按键分发起点，终点在
        // MessageHandler 的 Commit 处理（配对窗口 2s，首个提交为准）。
        com.jobeen.hime.skin.perf.PerfMonitor.noteKeyPress()
        // §3.1-12 延迟探针：单字母点按抬手时布防（M2 起点）；候选帧
        // 应用到网格时由 MessageHandler 收一次样本。门控关时
        // started() 即 no-op；非字母键不布防。
        if (action is KeyboardAction.KeySequenceAction &&
            action.sequence.length == 1 && action.sequence[0] in 'a'..'z'
        ) {
            KeyLatencyProbe.started()
        }
        // 输入统计（2026-10-29 item-1 C）：按键计数（语音拖动
        // 探针除外，见 InputStats.noteKeyPress）；带键盘名，热力
        // 网格跟当期多数布局走（九宫格／26 键）。
        com.jobeen.hime.input.stats.InputStats.noteKeyPress(action, name())
        // 回车精简决策：图标不再决定行为（旧的按 returnKeyIcon
        // 换成 MultiReturnAction 的变换已删），长按 force 旁路已删。
        // 这里只把键盘身份（有无专用换行键）填进动作，真正的
        // 决策在分发后的引擎串行 job 内由 EnterDecision 做；
        // 显式绑定的 MultiReturnAction 不走本分支，原样不动。
        val transformed = if (action is KeyboardAction.ReturnAction) {
            action.copy(hasDedicatedNewlineKey = hasDedicatedNewlineKey)
        } else {
            action
        }
        keyActionListener?.onKeyAction(transformed)
    }

    /** 大写是否激活（含按住上档）：Qwerty 覆写；其余键盘恒 false。 */
    protected open val isUppercased: Boolean get() = false

    /** 按住上档按下：Qwerty 覆写（进 Momentary）；其余键盘无操作。 */
    protected open fun onMomentaryShiftDown() {}

    /** 按住上档抬手：Qwerty 覆写（回 None）；其余键盘无操作。 */
    protected open fun onMomentaryShiftUp() {}

    /**
     * 主文字默认色（TextKeyView/AltTextKeyView 构造期同口径）：
     * 图标色 > 皮肤文字色 > 变体色。滑动/大写暂显色恢复时共用。
     */
    protected fun defaultMainTextColor(appearance: KeyDef.Appearance): Int =
        appearance.skinIconTintColor ?: appearance.skinTextColor ?: when (appearance.variant) {
            KeyDef.Appearance.Variant.Normal,
            KeyDef.Appearance.Variant.AltForeground -> colors.keyText
            KeyDef.Appearance.Variant.Alternative -> colors.specialKeyText
            KeyDef.Appearance.Variant.Accent -> colors.accentKeyText
            KeyDef.Appearance.Variant.None -> colors.keyText
        }

    private fun setMainTextColor(view: View, appearance: KeyDef.Appearance, color: Int?) {
        val target = color ?: defaultMainTextColor(appearance)
        when (view) {
            is TextKeyView -> view.mainText.setTextColor(target)
            is AltTextKeyView -> view.mainText.setTextColor(target)
            else -> Unit
        }
    }

    /**
     * 主文字字号（S6，与 setMainTextColor 平行）：null = 跟主字号
     * （appearance.skinTextSize），仍空时不动（留初始字号）。
     */
    private fun setMainTextSize(view: View, appearance: KeyDef.Appearance, size: Float?) {
        val target = size ?: appearance.skinTextSize ?: return
        when (view) {
            is TextKeyView -> view.mainText.setTextSize(
                android.util.TypedValue.COMPLEX_UNIT_DIP, target,
            )
            is AltTextKeyView -> view.mainText.setTextSize(
                android.util.TypedValue.COMPLEX_UNIT_DIP, target,
            )
            else -> Unit
        }
    }

    /**
     * 大写态前景色（子类覆写：QwertyKeyboard 按当前大写态取
     * 锁定/大写色；缺省 null = 默认色）。滑动暂显清除时恢复到
     * 该色（§5 序：滑动＞锁定＞大写＞基础），而非直接回默认。
     */
    protected open fun capsForegroundColor(appearance: KeyDef.Appearance): Int? = null

    /** 大写态前景字号（S6，与 capsForegroundColor 平行；缺省 null = 主字号）。 */
    protected open fun capsForegroundSize(appearance: KeyDef.Appearance): Float? = null

    private fun applyTransientSwipeColor(view: View, def: KeyDef, direction: SwipeDirection?) {
        // §5 序：滑动色优先；该方向无滑动色时退大写态色（再无则默认色，
        // 由 setMainTextColor 的 null 回落处理）。
        val color = StyleStatePriority.foregroundColor(
            swipeUpColor = def.appearance.skinSwipeUpTextColor,
            swipeDownColor = def.appearance.skinSwipeDownTextColor,
            capsLockedColor = null,
            uppercasedColor = null,
            swipeDir = when (direction) {
                SwipeDirection.UP -> StyleStatePriority.SwipeDir.UP
                SwipeDirection.DOWN -> StyleStatePriority.SwipeDir.DOWN
                else -> StyleStatePriority.SwipeDir.NONE
            },
            isCapsLocked = false,
            isUppercased = false,
        ) ?: capsForegroundColor(def.appearance)
        setMainTextColor(view, def.appearance, color)
        // S6：滑动字号同序（该方向滑动字号＞大写态字号＞主字号）。
        val size = when (direction) {
            SwipeDirection.UP -> def.appearance.skinSwipeUpTextSize
            SwipeDirection.DOWN -> def.appearance.skinSwipeDownTextSize
            else -> null
        } ?: capsForegroundSize(def.appearance)
        setMainTextSize(view, def.appearance, size)
    }

    private fun clearTransientSwipeColor(view: View, def: KeyDef) {
        // §5 恢复口径：滑动色清除后回到大写态色（无则默认色，
        // 由 setMainTextColor 的 null 回落处理）。
        setMainTextColor(view, def.appearance, capsForegroundColor(def.appearance))
        // S6：字号同序恢复（大写态字号＞主字号）。
        setMainTextSize(view, def.appearance, capsForegroundSize(def.appearance))
    }

    override fun onAttach() = Timber.d("Keyboard onAttach")

    override fun onDetach() {
        Timber.d("Keyboard onDetach")
        rippleView.cancelRipple()
        gapLightView?.clearAll()
        resetSidePanelPosition()
        previewPopup.dismiss()
        keyboardPopup.dismiss()
    }

    abstract override fun name(): String

    override fun setRippleEnabled(enabled: Boolean) {
        rippleView.rippleEnabled = enabled
        rippleView.visibility = if (enabled) VISIBLE else INVISIBLE
    }

    override fun updateEditorInfo(info: EditorInfo, empty: Boolean, isComposing: Boolean) {
        // 回车精简决策反推显示：显示与行为同一来源（EnterDecision），
        // 不再由空探针或图标单独定。empty 参数只为接口兼容而保留，
        // 空框不再把回车翻回换行。isComposing 在此仅作显示时点的
        // 预测输入（组字中显示为换行图标，与旧口径一致）；按键时
        // 的组字以引擎 job 执行时点的原始输入为准，两者时点不同
        // 但决策函数同一，逻辑不再各定各的。M-H5：本函数不去重，
        // 去重在 KeyboardStateManager.updateReturnKeyIfNeeded 的
        // 五元组（动作／空／组字／单行多行／不要换行标志）——同动作
        // 的单行↔多行换框会触发刷新，不滞后；按键行为本身在按键时点
        // 现算，不受显示滞后影响。
        // empty 参数只为接口兼容而保留，不再参与决策。
        val field = EnterFieldBoundary.fromEditorInfo(info)
        val displayOutcome = EnterDecision.decide(
            composing = isComposing,
            field = field,
            hasDedicatedNewlineKey = hasDedicatedNewlineKey,
            isLongPress = false,
        )
        // 显示与行为同一来源（I-L2）：非 PerformAction 时 editorAction
        // 不参与映射。组字中（CommitCandidate）与插换行、无动作在显示
        // 上都落回车图标／“换行”文案——不显示“确认”（2026-11-13 用户
        // 定 WO35/37/41 全删，恢复 1.1.18 正式版原样）。
        val (icon, enterLabel) = when (displayOutcome) {
            is EnterOutcome.PerformAction -> {
                val editorAction = EnterFieldBoundary.toEditorAction(displayOutcome.action)
                val iconForAction = when (editorAction) {
                    EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_keyboard_search
                    EditorInfo.IME_ACTION_SEND -> R.drawable.ic_keyboard_send
                    EditorInfo.IME_ACTION_GO -> R.drawable.ic_keyboard_go
                    EditorInfo.IME_ACTION_PREVIOUS -> R.drawable.ic_keyboard_arrow_left
                    EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_keyboard_arrow_right
                    EditorInfo.IME_ACTION_DONE -> R.drawable.ic_keyboard_done
                    else -> R.drawable.ic_keyboard_return
                }
                iconForAction to
                    com.jobeen.hime.input.keyboard.window.ReturnKeyTypeText.labelFor(editorAction)
            }
            // 无动作（九宫格多行无标志）文案为空，不再谎称“换行”
            // （I-L2，.10 审计修复，WO35/37/41 删除不碰它）。
            is EnterOutcome.NoOp -> R.drawable.ic_keyboard_return to ""
            // 上屏候选、插换行在显示上都落回车图标／换行文案。
            else -> R.drawable.ic_keyboard_return to "换行"
        }
        // B3 回车主题图标：按当前回车态（7 态）取槽位，有图则画
        // 主题图标（ImageKeyView 内去重），无图则回落既有
        // imageResource 口径；主题图消失时强制重贴当前态图标
        // （clearThemeIcon 贴回的是建键默认图，未必是当前态）。
        val returnEditorAction = when (displayOutcome) {
            is EnterOutcome.PerformAction ->
                EnterFieldBoundary.toEditorAction(displayOutcome.action)
            else -> EditorInfo.IME_ACTION_UNSPECIFIED
        }
        // 档位先算（m2/m3/m4）：取图 tint、工厂图 tint、文字标签
        // 与底色同档决议。单键显式覆写（skinIconTintColor／
        // skinTextColor）仍最高——作者显式指定，与档位底不配套
        // 时责任在覆写方；无覆写时前景随档位走，不再恒取蓝档色。
        val enterTier = enterKeyTierForOutcome(displayOutcome, field, empty)
        val enterForeground = enterKeyForegroundFor(colors, enterTier)
        val returnIconTint = returnKeyView?.let { view ->
            view.def.skinIconTintColor ?: view.def.skinTextColor
                ?: enterForeground
        } ?: enterForeground
        val returnThemeDrawable = returnKeyView?.takeUnless { it.def.skinHidePrimaryText }?.let { view ->
            returnKeyDef?.let { def -> keyIconResolver.drawableInfoForKey(
                def = def,
                editorAction = returnEditorAction,
                tintColor = returnIconTint,
                baseWidthPx = view.themeIconBasePx,
                baseHeightPx = view.themeIconBasePx,
            ) }
        }
        if (returnThemeDrawable != null) {
            returnKeyView?.let { view ->
                view.applyThemeIcon(returnThemeDrawable, returnIconTint)
            }
        } else {
            if (returnKeyView?.isThemeIconShown == true) {
                returnKeyView?.clearThemeIcon()
                returnKeyIcon = 0
            }
            if (icon != returnKeyIcon) {
                returnKeyIcon = icon
                returnKeyView?.img?.imageResource = returnKeyIcon
            }
        }
        // 工厂图/字形/组字标签前景同档（主题图 tint 已在上方同步）。
        returnKeyView?.applyEnterForeground(returnIconTint)
        enterTextSetters.forEach { it(enterLabel) }
        for (view in enterTextKeyViews) {
            if (view.def.skinHidePrimaryText) continue
            val def = keyDefsByView[view] ?: continue
            val tint = view.def.skinIconTintColor ?: view.def.skinTextColor ?: enterForeground
            val themed = keyIconResolver.drawableInfoForKey(
                def = def,
                editorAction = returnEditorAction,
                tintColor = tint,
                baseWidthPx = view.themeIconBasePx,
                baseHeightPx = view.themeIconBasePx,
            )
            when (view) {
                is TextKeyView -> if (themed != null) view.applyThemeIcon(themed, tint) else view.clearThemeIcon()
                is AltTextKeyView -> if (themed != null) view.applyThemeIcon(themed, tint) else view.clearThemeIcon()
                is ImageTextKeyView -> if (themed != null) view.applyThemeIcon(themed, tint) else view.clearThemeIcon()
            }
        }
        // 回车两档底色：按编辑框动作分档（蓝档 = 提交类动作，其余
        // 普通档，见 [enterKeyTierFor]）；底色取自当前配色方案的
        // 回车两档槽位（包未写时普通档回落重音键底色、蓝档回落
        // 缺省蓝，永不透明）。只在档位底色或回车视图变化时重建
        // 背景，避免每次编辑框信息刷新都重绘回车键；无回车键的
        // 布局（returnKeyView 为 null）不做任何事。
        // m2/m3/m4：档位走 enterKeyTierForOutcome（禁用优先、组字中
        // 保持类型色）；文本回车键同步刷同一底色（m2），空框时文
        // 字同步置禁用字色（m3，见下方的 setLabelDisabled）。
        val enterBackground = enterKeyBackgroundFor(colors, enterTier)
        val backgroundChanged = enterBackground != lastEnterBackground
        if (returnKeyView !== lastEnterKeyView || backgroundChanged ||
            enterForeground != lastEnterForeground
        ) {
            lastEnterKeyView = returnKeyView
            lastEnterBackground = enterBackground
            lastEnterForeground = enterForeground
            returnKeyView?.let {
                it.backgroundOverride = enterBackground
                it.refreshBackground()
            }
            // m2：文本回车键与图标回车键同一底色、同一档位前景
            // （单键显式文字色覆写仍最高）。
            for (view in enterTextKeyViews) {
                view.backgroundOverride = enterBackground
                view.refreshBackground()
                view.setLabelColor(
                    view.def.skinTextColor ?: enterForeground,
                )
            }
        }
        // m3：禁用字色与底色分开守卫——空框翻转时档位底色可能
        // 不变（如本已是普通档），文字仍须置灰／恢复。
        if (empty != lastEnterDisabled) {
            lastEnterDisabled = empty
            for (view in enterTextKeyViews) {
                view.setLabelDisabled(empty)
            }
        }
    }

    override fun updatePunctuationMode(mode: PunctuationMode) {
        keyRows.forEach { row ->
            for (index in 0 until row.childCount) {
                (row.getChildAt(index) as? KeyView)?.updateMode(mode)
            }
        }
        spanPanelViews.forEach { it.updateMode(mode) }
    }

    /**
     * 自创布局的副标是作者写的，提示不覆盖（上游
     * `preservingSecondaryLabel` 口径）；出厂板（26 键／紧凑键）
     * 的副标只是长按标点指示，提示顶替显示。出厂板为 false，
     * [GenericLayoutKeyboard] 复写为 true。
     */
    protected open val shuangpinPreservesSecondaryLabel: Boolean get() = false

    /**
     * 双拼提示（C19）：按提示表刷新本键盘全部字母键副标——有提示
     * 的字母键画提示，无提示的回到自身副标（出厂数字／作者副标）。
     * 只动副标文本视图，不动键定义、不动动作、不动主文字；随后
     * 漏斗里的 updatePunctuationMode 会把副标按当前全／半角再
     * 换算一次（提示本身是纯字母，不受换算影响）。
     * 空表时亦逐键恢复原副标，故切回全拼即隐。
     */
    override fun updateShuangpinHints(hints: Map<Char, String>) {
        for (row in keyRows) {
            for (index in 0 until row.childCount) {
                val child = row.getChildAt(index) as? AltTextKeyView ?: continue
                val appearance = child.def as? KeyDef.Appearance.AltText ?: continue
                val hint = ShuangpinHintOverlay.hintForKey(
                    appearance.displayText,
                    appearance.altText,
                    hints,
                    shuangpinPreservesSecondaryLabel,
                )
                child.updateAltText(hint ?: appearance.altText)
            }
        }
    }
}

/** 滑动方向（纯决策，与 CustomGestureView 事件口径一致）。 */
internal enum class SwipeDirection { UP, DOWN, LEFT, RIGHT }

/**
 * 分发期点击动作解析（审计 E：preedit > uppercased > normal）：
 * 组合中 preedit 动作优先；无 preedit 动作时大写动作次之；
 * 均无时用普通动作。组合且无 preedit 时不跳过大写（两态
 * 独立，preedit 只压过普通，不压过大写缺省）。
 */
internal fun resolvePressAction(
    behavior: KeyDef.Behavior.Press,
    isComposing: Boolean,
    isUppercased: Boolean,
): KeyboardAction = StyleStatePriority.action(
    preeditAction = behavior.preeditAction,
    uppercasedAction = behavior.uppercasedAction,
    baseAction = behavior.action,
    isComposing = isComposing,
    isUppercased = isUppercased,
)

/**
 * 滑动主导轴判定（与旧 Up 分支逐字同口径）：横向步数绝对值
 * 不小于纵向且有左右动作时走横向，否则走纵向；零位移无方向。
 */
internal fun swipeDirectionFor(
    hasHorizontal: Boolean,
    totalX: Int,
    totalY: Int,
): SwipeDirection? = when {
    hasHorizontal && totalX != 0 &&
        kotlin.math.abs(totalX) >= kotlin.math.abs(totalY) ->
        if (totalX < 0) SwipeDirection.LEFT else SwipeDirection.RIGHT
    totalY < 0 -> SwipeDirection.UP
    totalY > 0 -> SwipeDirection.DOWN
    else -> null
}

/**
 * 分发期滑动动作解析：组合中该方向 preedit 动作优先，
 * 否则该方向普通动作；无方向或该方向无动作时为 null。
 */
internal fun resolveSwipeAction(
    behavior: KeyDef.Behavior.Swipe,
    direction: SwipeDirection?,
    isComposing: Boolean,
): KeyboardAction? {
    if (direction == null) return null
    if (isComposing) {
        val preedit = when (direction) {
            SwipeDirection.UP -> behavior.preeditUpAction
            SwipeDirection.DOWN -> behavior.preeditDownAction
            SwipeDirection.LEFT -> behavior.preeditLeftAction
            SwipeDirection.RIGHT -> behavior.preeditRightAction
        }
        if (preedit != null) return preedit
    }
    return when (direction) {
        SwipeDirection.UP -> behavior.upAction
        SwipeDirection.DOWN -> behavior.downAction
        SwipeDirection.LEFT -> behavior.leftAction
        SwipeDirection.RIGHT -> behavior.rightAction
    }
}

/**
 * 长按监听合成（纯函数，可单测；I-M1）：多个长按 handler 按注册
 * 顺序依次调用，首个返回 true 的胜出、其余不再调用——弹窗优先
 * 于长按动作（弹窗接管长按槽，见 layoutSwitchKey 注释），长按
 * 动作只在无弹窗认领时触发；都返回 false 时合成监听返回 false。
 */
internal fun combineLongClickListeners(
    listeners: List<View.OnLongClickListener>,
): View.OnLongClickListener = View.OnLongClickListener { view ->
    for (listener in listeners) {
        if (listener.onLongClick(view)) return@OnLongClickListener true
    }
    false
}

/**
 * 手势 handler 合成（纯函数，可单测；I-M1）：滑动与慢滑移光标分属
 * 不同手势相位（Move 计步移光标、Up 触发滑动动作），两者都须
 * 看到同一事件，故全部调用、返回值取或——任一消费即本次手势
 * 已被消费。调用顺序即注册顺序（behaviors 集合的声明顺序）。
 */
internal fun composeGestureHandlers(
    handlers: List<(CustomGestureView.Event) -> Boolean>,
): (CustomGestureView.Event) -> Boolean = { event ->
    var consumed = false
    for (handler in handlers) {
        if (handler(event)) consumed = true
    }
    consumed
}

/**
 * §3.1-12 多指 hold 追踪：Press 键的取消释放 handler（纯函数，可单测）。
 *
 * ACTION_CANCEL 不走 onTouchUpListener（见 CustomGestureView：取消不是
 * 抬起，语音会误上屏、弹窗会误选词），故抬手释放链够不到它；取消的按
 * 下在此处经手势 Cancel 事件释放一次。只认 Cancel 类型，其余事件原样
 * 放过、不消费（返回 false）。一次按下只对应一次 Cancel 或一次 Up，
 * 二者不会同到；release() 本身钳制 ≥0，重复释放安全。
 */
internal fun keyPressCancelReleaseHandler(): (CustomGestureView.Event) -> Boolean = { event ->
    if (event.type == CustomGestureView.GestureType.Cancel) {
        KeyPressOrder.release()
    }
    false
}
