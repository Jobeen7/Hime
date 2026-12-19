package com.jobeen.hime.input.keyboard.impl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.jobeen.hime.R
import com.jobeen.hime.base.util.AppLanguage
import com.jobeen.hime.data.EmojiGroupNames
import com.jobeen.hime.data.EmojiRecentStore
import com.jobeen.hime.data.EmojiSearchIndex
import com.jobeen.hime.data.EmojiSearchSession
import com.jobeen.hime.data.EmojiTable
import com.jobeen.hime.data.FlagEmoji
import com.jobeen.hime.data.FlagEmojiHistory
import com.jobeen.hime.data.Symbol
import com.jobeen.hime.data.buildRecentSections
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.data.manager.KeyboardManager
import com.jobeen.hime.data.PunctuationMode
import com.jobeen.hime.input.keyboard.key.GridKeyboardView
import com.jobeen.hime.input.keyboard.key.KeyActionListener
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.input.keyboard.key.KeyIds
import com.jobeen.hime.input.keyboard.key.KeyView
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.input.keyboard.key.KeyboardRippleView
import com.jobeen.hime.input.keyboard.key.SidePanelKeyView
import com.jobeen.hime.skin.model.KeyboardTypes
import com.jobeen.hime.skin.symbol.BoardAutoReturn
import com.jobeen.hime.skin.symbol.EmojiBoardBuilder
import com.jobeen.hime.skin.symbol.SubClassifiedBoardState
import com.jobeen.hime.skin.symbol.SubClassifiedSymbols
import com.jobeen.hime.skin.symbol.SymbolItem
import com.jobeen.hime.skin.symbol.SymbolItemActionResolver
import com.jobeen.hime.skin.symbol.SymbolParentCategory
import com.jobeen.hime.skin.symbol.SymbolSubCategory
import com.jobeen.hime.input.keyboard.key.TextKeyView
import splitties.dimensions.dp
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

/** 最近表情只记真正的表情/旗帜文本（长度有界）。 */
internal fun isEmojiLikeText(text: String): Boolean {
    if (text.isEmpty() || text.length > 32) return false
    var i = 0
    var hasEmoji = false
    while (i < text.length) {
        val cp = Character.codePointAt(text, i)
        i += Character.charCount(cp)
        when {
            cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x1F1E6..0x1F1FF -> hasEmoji = true
            cp == 0x200D || cp == 0xFE0F || cp in 0x1F3FB..0x1F3FF -> Unit
            else -> return false
        }
    }
    return hasEmoji
}

@SuppressLint("ViewConstructor")
class EmojiKeyboard(
    context: Context,
    private val colors: KeyboardColors.ColorScheme,
) : FrameLayout(context), ISubCollectionPageable {

    companion object {
        const val NAME = "Emoji"
        private const val COLUMNS = 5
        private const val ROWS = 5

        private fun keyDef(item: SymbolItem): KeyDef {
            return KeyDef(
                appearance = KeyDef.Appearance.Text(
                    displayText = item.displayText, textSize = 18f,
                    percentWidth = 1f / COLUMNS,
                    variant = KeyDef.Appearance.Variant.Alternative,
                ),
                behaviors = setOf(
                    KeyDef.Behavior.Press(SymbolItemActionResolver.resolve(item))
                ),
            )
        }
    }

    override var keyActionListener: KeyActionListener? = null

    private val sidePanelKey = SidePanelKeyView(
        context, colors,
        KeyDef.Appearance.SidePannel(
            rowSpan = 4, visableRow = 4, margin = false,
            variant = KeyDef.Appearance.Variant.Alternative,
            border = KeyDef.Appearance.Border.On,
        ),
        keepSelection = true,
    )

    private val gridView = GridKeyboardView(context, colors, COLUMNS, ROWS).apply {
        // WO31 连续竖滑：竖向拦截只在内容可滚且竖向占优时才生效
        // （短分类 maxScroll=0 时不拦截，点按不受影响，不变死手势）。
        verticalScrollOnlyWhenScrollable = true
        onKeyAction = { action ->
            keyActionListener?.onKeyAction(action)
            // 板内提交：提交后自动返回；
            // 分类切换的提交由侧栏内部拦截，不经过此处。
            if (action is KeyboardAction.CommitAction) {
                // §3.1-10：点选旗帜记一次使用记录，供下次开板排序提权。
                if (isEmojiLikeText(action.text)) {
                    flagHistory.remember(action.text)
                    EmojiRecentStore.record(context, action.text)
                }
                // 搜索结果点选后退出捕获（查询保留，回板仍显示结果），
                // 否则回主键盘后的打字会继续进查询而非上屏。
                if (EmojiSearchSession.query.isNotEmpty()) {
                    EmojiSearchSession.deactivateCapture()
                }
                maybeAutoReturn()
            }
        }
        onKeyPressed = { key -> triggerRipple(key) }
    }

    /**
     * §3.1-2 搜索行（常驻顶栏 48dp）：点行激活搜索并回主键盘打字
     * （复用当前文字键盘，拼音可用）；× 清空查询回分组浏览。
     * 输入不在板内打字——板是键盘实现，无文字键可打（见施工报告）。
     */
    private val searchQueryView: TextView = TextView(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setTextSize(15f)
        setTextColor(colors.specialKeyText)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private val searchClearBtn: TextView = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(18f)
        setTextColor(colors.specialKeyText)
        text = "×"
    }

    private val searchRowView: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(colors.specialKeyBackground)
    }

    /** 搜索态几何是否已布局（翻转时才 requestLayout，免每次刷新重排）。 */
    private var lastSearching = false

    private val rippleView = KeyboardRippleView(context).apply {
        id = generateViewId()
        isClickable = false
        isEnabled = false
        isFocusable = false
    }

    private val returnKeyDef = KeyDef(
        appearance = KeyDef.Appearance.Text(
            displayText = "返回", textSize = 15f,
            textStyle = Typeface.BOLD,
            percentWidth = 1f,
            variant = KeyDef.Appearance.Variant.Alternative,
        ),
        behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.ResumeAction)),
        // 功能锚点（定稿五.6）：只登记不覆写
        id = KeyIds.Emoji.EMOJI_RETURN,
    )

    private val sideReturnBtn =
        TextKeyView(context, colors, returnKeyDef.appearance as KeyDef.Appearance.Text)

    /**
     * 二级面板数据源：皮肤二级表，否则既有一级表
     * 转二级（每父仅一“全部”子类，此时子条隐藏、行为与旧板一致）。
     * 板在每次附着（reset）时重建。
     */
    private val flagHistory: FlagEmojiHistory = FlagEmojiHistory.forApp(context)

    private var twoStageSymbols: SubClassifiedSymbols =
        EmojiBoardBuilder.build(null, context.getString(R.string.symbol_category_all))
    private var boardState = SubClassifiedBoardState(twoStageSymbols)

    /**
     * WO31 连续竖滑：网格一次喂当前子类的全部项（currentItems），
     * 不再按 25 个一页切 visibleItems。GridKeyboardView 按
     * 5 列 × 5 行视口排布，超出部分由竖向滚动呈现；切分类／子
     * 类／reset 时 setItems 把滚动归零（回首屏，与旧 page=0 同效）。
     * boardState 的 page 字段自此在 emoji 板上恒为 0，不再驱动网格。
     */
    private fun refreshGrid() {
        val query = EmojiSearchSession.query
        val searching = query.isNotEmpty()
        if (searching) {
            // 搜索态：结果网格（复用 GridKeyboardView，不另造网格组件），
            // 查询为空恢复分组浏览；切分类清空查询（见 applyCategory）。
            val hits = EmojiSearchIndex.search(
                EmojiTable, EmojiGroupNames, query, EmojiSearchIndex.load(context),
            )
            gridView.setItems(hits.map { keyDef(SymbolItem.Plain(it)) })
        } else {
            gridView.setItems(boardState.currentItems.map { keyDef(it) })
        }
        updateSearchRow()
        // 搜索态几何（侧栏隐藏、网格占满宽）翻转时才重排。
        if (searching != lastSearching) {
            lastSearching = searching
            requestLayout()
        }
    }

    /** 搜索行刷新：查询文本，否则 hint；× 只在查询非空时显示。 */
    private fun updateSearchRow() {
        val query = EmojiSearchSession.query
        searchQueryView.text = if (query.isEmpty()) {
            "🔍 ${context.getString(R.string.emoji_search_hint)}"
        } else {
            query
        }
        searchClearBtn.visibility = if (query.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    /** 点搜索行：激活捕获并回主键盘打字；结果回板后呈现。 */
    private fun activateSearch() {
        EmojiSearchSession.activate()
        updateSearchRow()
        keyActionListener?.onKeyAction(KeyboardAction.ResumeAction)
    }

    /** 二级子条（48dp 横条，网格之上；单子类时隐藏）。 */
    private val subStripView: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundColor(colors.specialKeyBackground)
        visibility = View.GONE
    }

    private var sidePanelItemDefs: List<KeyDef> = emptyList()

    init {
        sideReturnBtn.borderStroke = KeyboardManager.Keyboard.KeyBorderStroke.isStrokeDrawn(context)
        sideReturnBtn.hMargin = 0
        sideReturnBtn.vMargin = 0
        sideReturnBtn.setOnClickListener {
            keyActionListener?.onKeyAction(KeyboardAction.ResumeAction)
        }
        sideReturnBtn.onPressedChanged = { key ->
            if (key.isPressed) triggerRipple(key)
        }

        isClickable = true

        searchQueryView.layoutParams =
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        searchClearBtn.layoutParams =
            LinearLayout.LayoutParams(context.dp(48), LinearLayout.LayoutParams.MATCH_PARENT)
        searchRowView.addView(searchQueryView)
        searchRowView.addView(searchClearBtn)
        searchRowView.setOnClickListener { activateSearch() }
        searchClearBtn.setOnClickListener {
            EmojiSearchSession.clear()
            refreshGrid()
            rebuildSubStrip()
        }

        sidePanelKey.setOnItemActionListener { action ->
            if (action is KeyboardAction.CommitAction && boardState.parentLabels.any { it == action.text }) {
                applyCategory(action.text)
            } else {
                keyActionListener?.onKeyAction(action)
            }
        }
        rebuildBoard()

        addView(sidePanelKey, lParams(0, matchParent))
        addView(sideReturnBtn, lParams(0, matchParent))
        addView(gridView, lParams(0, matchParent))
        addView(subStripView, lParams(matchParent, 0))
        addView(searchRowView, lParams(matchParent, 0))
        addView(rippleView, LayoutParams(matchParent, matchParent))
    }

    /** 板重建（附着／重置时重建）。最近非空时首父类为最近（🕘）。 */
    private fun rebuildBoard() {
        val base = EmojiBoardBuilder.build(
            null,
            context.getString(R.string.symbol_category_all),
            sortedEmojiCategories(),
        )
        val recent = EmojiRecentStore.load(context)
        twoStageSymbols = if (recent.isEmpty()) {
            base
        } else {
            // 最近段 + 笑脸段（最近不满一屏时笑脸补满，见 buildRecentSections）。
            val smiley = base.parents.firstOrNull()
                ?.subCategories?.firstOrNull()?.items.orEmpty().map { it.displayText }
            val items = buildRecentSections(recent, smiley)
            val recentParent = SymbolParentCategory(
                "🕘",
                listOf(
                    SymbolSubCategory(
                        context.getString(R.string.symbol_category_all),
                        items.map { SymbolItem.Plain(it) },
                    ),
                ),
            )
            SubClassifiedSymbols(listOf(recentParent) + base.parents)
        }
        boardState = SubClassifiedBoardState(twoStageSymbols)
        boardState.selectParent(0)
        rebuildSidePanel()
        refreshGrid()
        sidePanelKey.selectIndex(0)
        rebuildSubStrip()
    }

    /**
     * §3.1-10：内置表情表按“语言优先＋最近使用”重排旗帜分类，
     * 其余分类原样。皮肤二级表覆盖时不走这里（皮肤自带顺序）。
     */
    private fun sortedEmojiCategories(): List<Pair<Symbol.Category, Array<String>>> {
        val languageTag = AppLanguage.currentLocaleTag(context)
        val recentRegion = flagHistory.recentRegion
        return Symbol.Emoji.map { (category, items) ->
            if (category.label == FlagEmoji.CATEGORY_LABEL) {
                category to FlagEmoji.sortFlags(
                    items.toList(), languageTag, recentRegion,
                ).toTypedArray()
            } else {
                category to items
            }
        }
    }

    /** 侧栏分类格重建：父类标签即分类表顺序，只登记不覆写。 */
    private fun rebuildSidePanel() {
        // §3.1-2：最近父类（🕘）前置时不占分类锚点序号——锚点按标签
        // 在 EmojiTable 中的原序号取，🕘 无锚点；否则 9 个分类的锚点
        // 全体移位、末类失锚。
        val baseLabels = EmojiTable.map { it.first.label }
        sidePanelItemDefs = boardState.parentLabels.map { label ->
            KeyDef(
                appearance = KeyDef.Appearance.Text(
                    displayText = label, textSize = 15f, percentWidth = 0.5f,
                    margin = false, variant = KeyDef.Appearance.Variant.Alternative,
                ),
                behaviors = setOf(KeyDef.Behavior.Press(KeyboardAction.CommitAction(label))),
                // 功能锚点（定稿五.6）：序号 = 分类表顺序，只登记不覆写
                id = KeyIds.Emoji.CATS.getOrNull(baseLabels.indexOf(label)),
            )
        }
        sidePanelKey.updateItems(sidePanelItemDefs)
    }

    private fun applyCategory(label: String) {
        val index = boardState.parentLabels.indexOf(label)
        if (index < 0) return
        // 切分类清空查询，恢复分组浏览。
        EmojiSearchSession.clear()
        boardState.selectParent(index)
        refreshGrid()
        sidePanelKey.selectIndex(index)
        rebuildSubStrip()
    }

    /**
     * WO31 连续竖滑，无分页可翻：窗口层 #subCollectionPageUp/Down
     * 在 emoji 板上恒为空操作（不换页、不换分类、不下发引擎）。
     * 接口保留（ISubCollectionPageable 契约，符号板仍用）。
     */
    override fun pageSubCollection(forward: Boolean): Boolean = false

    /**
     * 二级子条重建：当前父类子类少于 2 个时隐藏（既有一级表
     * 转二级的常态，板行为与旧板一致）；否则横排子类格，格内
     * 居中标签＋右上角标（badgeText，无角标时不画）；点格切
     * 子类（只换网格，不动父类选中）；选中格以按压色标示。
     */
    private fun rebuildSubStrip() {
        // 搜索态无子条：结果网格直出，不画分类子条。
        if (EmojiSearchSession.query.isNotEmpty()) {
            subStripView.visibility = View.GONE
            subStripView.removeAllViews()
            return
        }
        val subs = boardState.currentParent?.subCategories.orEmpty()
        if (subs.size < 2) {
            subStripView.visibility = View.GONE
            subStripView.removeAllViews()
            return
        }
        subStripView.visibility = View.VISIBLE
        subStripView.removeAllViews()
        subs.forEachIndexed { index, sub ->
            val cell = FrameLayout(context).apply {
                setBackgroundColor(
                    if (index == boardState.subIndex) colors.specialKeyPressed
                    else Color.TRANSPARENT,
                )
                setOnClickListener {
                    if (boardState.selectSub(index)) {
                        refreshGrid()
                        rebuildSubStrip()
                    }
                }
            }
            val label = TextView(context).apply {
                gravity = Gravity.CENTER
                setTextSize(15f)
                setTextColor(colors.specialKeyText)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                text = sub.label
            }
            cell.addView(
                label,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            sub.badgeText?.let { badge ->
                // S12：角标字号／颜色按皮肤（未写沿用旧 9／specialKeyText；
                // 选中格用高亮色，未写高亮时沿用常规色）。
                val badgeSelected = index == boardState.subIndex
                val badgeView = TextView(context).apply {
                    gravity = Gravity.CENTER
                    setTextSize(9f)
                    setTextColor(
                        if (badgeSelected) {
                            colors.specialKeyText
                        } else {
                            colors.specialKeyText
                        },
                    )
                    text = badge
                }
                cell.addView(
                    badgeView,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.END,
                    ),
                )
            }
            subStripView.addView(
                cell,
                LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1f,
                ),
            )
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val tw = MeasureSpec.getSize(widthMeasureSpec)
        val th = MeasureSpec.getSize(heightMeasureSpec)
        // §3.1-2：搜索行常驻顶栏 48dp；搜索态侧栏隐藏、网格占满宽。
        val searchH = context.dp(48)
        val searching = EmojiSearchSession.query.isNotEmpty()
        val sw = (tw * 0.15f).toInt()
        val sideW = if (searching) 0 else sw
        val gw = tw - sideW
        // 子条占搜索行之下 48dp（隐藏时 0），其余内容整体下移并压缩。
        val subH = if (subStripView.visibility == View.VISIBLE) context.dp(48) else 0
        val contentH = th - searchH - subH
        // WO48：侧栏 4/5、返回区 1/5，与符号页同口径（sidePanelGeometry）。
        val (sidePanelH, returnRegionH) = SymbolKeyboard.sidePanelGeometry(contentH)
        // 侧栏底区整段归返回钮（板锁已删）。
        searchRowView.measure(mES(tw, MeasureSpec.EXACTLY), mES(searchH, MeasureSpec.EXACTLY))
        sidePanelKey.measure(mES(sideW, MeasureSpec.EXACTLY), mES(sidePanelH, MeasureSpec.EXACTLY))
        sideReturnBtn.measure(
            mES(sideW, MeasureSpec.EXACTLY), mES(returnRegionH, MeasureSpec.EXACTLY)
        )
        gridView.measure(mES(gw, MeasureSpec.EXACTLY), mES(contentH, MeasureSpec.EXACTLY))
        subStripView.measure(mES(tw, MeasureSpec.EXACTLY), mES(subH, MeasureSpec.EXACTLY))
        // 波纹层是全屏覆盖层：此前从未被 measure/layout，宽高恒为 0，
        // startRipple 在尺寸守卫处直接返回、波纹从不显示（L1）
        rippleView.measure(mES(tw, MeasureSpec.EXACTLY), mES(th, MeasureSpec.EXACTLY))
        setMeasuredDimension(tw, th)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val searchH = context.dp(48)
        val searching = EmojiSearchSession.query.isNotEmpty()
        val sw = ((r - l) * 0.15f).toInt()
        val sideW = if (searching) 0 else sw
        val subH = if (subStripView.visibility == View.VISIBLE) context.dp(48) else 0
        val contentH = (b - t) - searchH - subH
        val sidePanelH = SymbolKeyboard.sidePanelGeometry(contentH).first
        searchRowView.layout(0, 0, r - l, searchH)
        subStripView.layout(0, searchH, r - l, searchH + subH)
        sidePanelKey.layout(0, searchH + subH, sideW, searchH + subH + sidePanelH)
        sideReturnBtn.layout(0, searchH + subH + sidePanelH, sideW, searchH + subH + contentH)
        gridView.layout(sideW, searchH + subH, r - l, searchH + subH + contentH)
        rippleView.layout(0, 0, r - l, b - t)
    }

    private fun mES(size: Int, mode: Int) = MeasureSpec.makeMeasureSpec(size, mode)

    override fun name(): String = NAME
    override fun updateSpaceKeyText(text: String) {}
    override fun updateDynamicTexts(values: Map<String, String>) {}
    override fun updatePunctuationMode(mode: PunctuationMode) {}
    override fun updateEditorInfo(info: EditorInfo, empty: Boolean, isComposing: Boolean) {}

    override fun setRippleEnabled(enabled: Boolean) {
        rippleView.rippleEnabled = enabled
        rippleView.visibility = if (enabled) VISIBLE else INVISIBLE
    }

    private fun triggerRipple(key: KeyView) {
        val keyLoc = IntArray(2)
        val boardLoc = IntArray(2)
        key.getLocationOnScreen(keyLoc)
        getLocationOnScreen(boardLoc)
        val cx = keyLoc[0] + key.width / 2f - boardLoc[0]
        val cy = keyLoc[1] + key.height / 2f - boardLoc[1]
        rippleView.startRipple(cx, cy, key)
    }

    /** 板内提交后自动返回：板锁已删，提交恒返回（未锁定时缺省）。 */
    private fun maybeAutoReturn() {
        if (BoardAutoReturn.shouldReturnAfterCommit(KeyboardTypes.EMOJIS)) {
            keyActionListener?.onKeyAction(KeyboardAction.BoardCommitReturnAction)
        }
    }

    override fun onAttach() {
        reset()
    }

    override fun onDetach() {
        rippleView.cancelRipple()
    }

    fun reset() {
        rebuildBoard()
        sidePanelKey.resetPosition()
    }
}
