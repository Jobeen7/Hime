package com.jobeen.hime.input.panel.component

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.jobeen.hime.R
import com.jobeen.hime.base.feedback.InputFeedbacks
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.panel.PanelAction
import com.jobeen.hime.input.panel.toolbar.ToolbarToggleState
import com.jobeen.hime.input.panel.menu.KeyboardMenuConfigOps
import com.jobeen.hime.input.panel.menu.KeyboardMenuEntries
import com.jobeen.hime.input.panel.menu.SharedPrefsKeyboardMenuStore
import com.jobeen.hime.input.panel.toolbar.isToolbarActionVisible
import com.jobeen.hime.skin.icon.IconAlias
import com.jobeen.hime.skin.icon.IconThemeManager
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.input.panel.toolbar.voiceInputEnabled
import splitties.dimensions.dp
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.wrapContent

@SuppressLint("ViewConstructor")
class MenuGridView(
    context: Context,
    colors: KeyboardColors.ColorScheme,
    var onAction: ((PanelAction) -> Unit)? = null,
) : ComponentView(context, colors) {

    private data class MenuItem(
        val id: String,
        val label: String,
        val icon: Int,
        val action: PanelAction,
    )

    // 菜单页入口（重点候选 8-10）：顺序与动作取 KeyboardMenuEntries
    // 注册表；标签与图标由本视图按 id 映射（新增入口只改注册表＋
    // 本映射，不动分页逻辑；页内行数自适应，6 项页为 4＋2 两行）。
    // H2-13：语音总开关关时语音格隐藏——构造时按当前开关过滤，
    // 开关在设置页切换后，下次打开菜单时 refreshVoiceVisibility 重建。
    private var items: Array<Array<MenuItem>> = buildMenuItems()
    private var voiceVisibleBuilt: Boolean = voiceInputEnabled(context)

    // 图标主题覆盖（与工具栏条同口径）：菜单打开时重读活动主题，
    // 换主题后下次打开即生效，不等键盘重建。内联值解析与工具栏
    // 共用 provider（同缩放）；符号名查 Material Symbols 注册表。
    private var iconOverrides: Map<String, String> = IconThemeManager.menuOverrides(context)
    private val iconValueProvider:
        (String, Int?, String) -> com.jobeen.hime.skin.icon.IconDrawableInfo? =
        IconThemeManager.toolbarIconValueProvider(context)

    private fun buildMenuItems(): Array<Array<MenuItem>> {
        val voiceOn = voiceInputEnabled(context)
        // 菜单顺序取用户配置（12-⑨）：先按存档切页、再按语音可见性
        // 过滤——默认顺序即旧 PAGES 展平，语音开时分页与旧板一致。
        val ids = SharedPrefsKeyboardMenuStore(context).load()
        // 副本键（emoji#1）按基 id 解析回注册表项：动作、标签、图标与
        // 图标主题覆盖键都沿用基 id（MenuItem.id 存基 id）。
        val entries = ids.mapNotNull { id ->
            KeyboardMenuEntries.entryOf(id)
        }
        return entries.chunked(KeyboardMenuConfigOps.PAGE_SIZE).map { page ->
            page.filter { entry ->
                isToolbarActionVisible(entry.action, voiceOn)
            }.map { entry ->
                MenuItem(
                    entry.id,
                    context.getString(KeyboardMenuEntries.labelRes(entry.id)),
                    KeyboardMenuEntries.iconRes(entry.id),
                    entry.action,
                )
            }.toTypedArray()
        }.filter { it.isNotEmpty() }.toTypedArray()
    }

    /**
     * 菜单打开前调用（MenuStateRender.showExpand）：语音可见性翻转
     * 或图标主题覆盖变化时重建分页（指示点与当前页一并重置）；
     * 都未变时不做事。
     */
    fun refreshVoiceVisibility() {
        val visibleNow = voiceInputEnabled(context)
        val overridesNow = IconThemeManager.menuOverrides(context)
        if (visibleNow == voiceVisibleBuilt && overridesNow == iconOverrides) return
        voiceVisibleBuilt = visibleNow
        iconOverrides = overridesNow
        items = buildMenuItems()
        currentPage = 0
        pages.removeAllViews()
        items.forEach { pageItems -> pages.addView(createPage(pageItems)) }
        indicators.removeAllViews()
        repeat(items.size) { index -> indicators.addView(createIndicator(index)) }
        updateIndicators()
        requestLayout()
    }

    private val columns = 4
    private val radius = dp(16).toFloat()
    private val iconSize = dp(28)
    private val indicatorSize = dp(6)
    private val indicatorGap = dp(6)

    var gap: Int = dp(10)
        private set

    var pad: Int = dp(16)
        private set

    var itemSize: Int = 0
        private set

    private val pager = object : HorizontalScrollView(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val handled = super.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                postDelayed({ snapToPage() }, 120L)
            }
            return handled
        }
    }.apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    private val pages = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
    }

    private val indicators = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        orientation = LinearLayout.HORIZONTAL
    }

    private var currentPage = 0

    init {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        pager.addView(pages, ViewGroup.LayoutParams(matchParent, wrapContent))
        root.addView(
            pager,
            LinearLayout.LayoutParams(matchParent, 0).apply { weight = 1f },
        )
        root.addView(
            indicators,
            LinearLayout.LayoutParams(matchParent, dp(18)),
        )
        addView(root, LayoutParams(matchParent, matchParent))

        items.forEach { pageItems -> pages.addView(createPage(pageItems)) }
        repeat(items.size) { index ->
            indicators.addView(createIndicator(index))
        }
        updateIndicators()
        pager.setOnScrollChangeListener { _, scrollX, _, _, _ ->
            val width = pager.width
            if (width > 0) {
                val page = ((scrollX + width / 2) / width).coerceIn(0, items.lastIndex)
                if (page != currentPage) {
                    currentPage = page
                    updateIndicators()
                }
            }
        }
    }

    private fun snapToPage() {
        val width = pager.width
        if (width <= 0 || items.isEmpty()) return
        val targetPage = ((pager.scrollX + width / 2) / width).coerceIn(0, items.lastIndex)
        pager.smoothScrollTo(targetPage * width, 0)
    }

    private fun createPage(pageItems: Array<MenuItem>): LinearLayout {
        val page = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        val rows = (pageItems.size + columns - 1) / columns
        repeat(rows) { rowIndex ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(matchParent, wrapContent)
                setPadding(
                    pad,
                    if (rowIndex == 0) pad else gap,
                    pad,
                    if (rowIndex == rows - 1) pad else 0,
                )
            }
            repeat(columns) { colIndex ->
                val itemIndex = rowIndex * columns + colIndex
                if (itemIndex < pageItems.size) {
                    row.addView(
                        createItemView(pageItems[itemIndex]),
                        LinearLayout.LayoutParams(0, 0).apply {
                            if (colIndex < columns - 1) marginEnd = gap
                        },
                    )
                }
            }
            page.addView(row)
        }
        return page
    }

    private fun createIndicator(index: Int): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(indicatorSize, indicatorSize).apply {
            if (index > 0) marginStart = indicatorGap
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
        }
    }

    private fun updateIndicators() {
        for (index in 0 until indicators.childCount) {
            val indicator = indicators.getChildAt(index)
            val color = if (index == currentPage) {
                colors.panel.toolbarIcon
            } else {
                colors.panel.toolbarIcon and 0x66FFFFFF
            }
            (indicator.background as GradientDrawable).setColor(color)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val oldVisibility = visibility
        visibility = VISIBLE

        val totalWidth = MeasureSpec.getSize(widthMeasureSpec)
        val totalHeight = MeasureSpec.getSize(heightMeasureSpec)
        val indicatorHeight = dp(18)
        val pageHeight = (totalHeight - indicatorHeight).coerceAtLeast(0)
        val rows = items.maxOfOrNull { (it.size + columns - 1) / columns } ?: 0
        if (rows > 0) {
            val widthBased = (totalWidth - pad * 2 - gap * (columns - 1)) / columns
            val heightBased = (pageHeight - pad * 2 - gap * (rows - 1)) / rows
            itemSize = minOf(widthBased, heightBased).coerceAtLeast(0)
        }

        // 尺寸没变时不要重设 LayoutParams：原实现每次 measure 都给全部子 View
        // 赋值 layoutParams，会触发额外的 requestLayout 连锁
        pager.layoutParams.let { lp ->
            if (lp.height != pageHeight) {
                lp.height = pageHeight
                pager.layoutParams = lp
            }
        }
        indicators.layoutParams.let { lp ->
            if (lp.height != indicatorHeight) {
                lp.height = indicatorHeight
                indicators.layoutParams = lp
            }
        }
        for (pageIndex in 0 until pages.childCount) {
            val page = pages.getChildAt(pageIndex) as ViewGroup
            page.layoutParams.let { lp ->
                if (lp.width != totalWidth || lp.height != pageHeight) {
                    lp.width = totalWidth
                    lp.height = pageHeight
                    page.layoutParams = lp
                }
            }
            for (rowIndex in 0 until page.childCount) {
                val row = page.getChildAt(rowIndex) as ViewGroup
                val topPad = if (rowIndex == 0) pad else gap
                val bottomPad = if (rowIndex == page.childCount - 1) pad else 0
                if (row.paddingLeft != pad || row.paddingTop != topPad ||
                    row.paddingRight != pad || row.paddingBottom != bottomPad
                ) {
                    row.setPadding(pad, topPad, pad, bottomPad)
                }
                for (itemIndex in 0 until row.childCount) {
                    val item = row.getChildAt(itemIndex)
                    item.layoutParams.let { lp ->
                        if (lp.width != itemSize || lp.height != itemSize) {
                            lp.width = itemSize
                            lp.height = itemSize
                            item.layoutParams = lp
                        }
                    }
                }
            }
        }

        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        visibility = oldVisibility
    }

    private fun createItemView(item: MenuItem): View {
        val bg = GradientDrawable().apply {
            setColor(this@MenuGridView.colors.keyBackground)
            cornerRadius = radius
        }
        val parentId = View.generateViewId()
        return constraintLayout {
            id = parentId
            tag = item
            background = bg
            isClickable = true
            isFocusable = true
            setOnClickListener {
                InputFeedbacks.hapticFeedback(this)
                onAction?.invoke(item.action)
            }

            val icon = imageView {
                scaleType = ImageView.ScaleType.FIT_CENTER
                applyItemIcon(this, item)
            }
            add(icon, lParams(iconSize, iconSize) {
                centerHorizontally()
                topToTop = parentId
                bottomToBottom = parentId
                verticalBias = 0.30f
            })

            val label = textView {
                text = item.label
                textSize = 12f
                setTextColor(itemTextColor(item))
                typeface = Typeface.DEFAULT
                gravity = Gravity.CENTER
            }
            add(label, lParams(wrapContent, wrapContent) {
                centerHorizontally()
                topToTop = parentId
                bottomToBottom = parentId
                verticalBias = 0.85f
            })
        }
    }

    override fun refreshTheme(newColors: KeyboardColors.ColorScheme) {
        super.refreshTheme(newColors)
        // 菜单开着时切图标主题：先重读覆盖再重贴，否则菜单格
        // 保持旧图直到关开一次（重读口径与打开时一致）。
        iconOverrides = IconThemeManager.menuOverrides(context)
        setBackgroundColor(panelBackgroundColor(newColors, newColors.background))
        for (pageIndex in 0 until pages.childCount) {
            val page = pages.getChildAt(pageIndex) as ViewGroup
            for (rowIndex in 0 until page.childCount) {
                val row = page.getChildAt(rowIndex) as ViewGroup
                for (itemIndex in 0 until row.childCount) {
                    val item = row.getChildAt(itemIndex) as ViewGroup
                    (item.background as? GradientDrawable)?.setColor(newColors.keyBackground)
                    val menuItem = item.tag as? MenuItem
                    for (childIndex in 0 until item.childCount) {
                        when (val child = item.getChildAt(childIndex)) {
                            is ImageView -> {
                                if (menuItem != null) applyItemIcon(child, menuItem)
                            }

                            is TextView -> child.setTextColor(itemTextColor(menuItem?.action))
                        }
                    }
                }
            }
        }
        updateIndicators()
    }

    fun refreshPredictionState() {
        // 简繁状态换图：开关翻转后覆盖表随状态变，先重读再重贴图标。
        iconOverrides = IconThemeManager.menuOverrides(context)
        for (pageIndex in 0 until pages.childCount) {
            val page = pages.getChildAt(pageIndex) as ViewGroup
            for (rowIndex in 0 until page.childCount) {
                val row = page.getChildAt(rowIndex) as ViewGroup
                for (itemIndex in 0 until row.childCount) {
                    val item = row.getChildAt(itemIndex) as ViewGroup
                    val menuItem = item.tag as? MenuItem ?: continue
                    if (!isToggleAction(menuItem.action)) continue
                    for (childIndex in 0 until item.childCount) {
                        when (val child = item.getChildAt(childIndex)) {
                            is ImageView -> applyItemIcon(child, menuItem)

                            is TextView -> child.setTextColor(itemTextColor(menuItem.action))
                        }
                    }
                }
            }
        }
    }

    /**
     * 菜单格图标：图标主题覆盖优先（与工具栏条同口径——内联
     * SVG／PNG 经 provider 解码，tint=1 单色图染菜单图标色、
     * 全彩图不染，符号名查注册表），覆盖解不出或无覆盖时回落
     * 开关态／静态图标，绝不留空白格。
     */
    private fun applyItemIcon(view: ImageView, item: MenuItem) {
        val override = iconOverrides[item.id]
        val themed = override?.let { themedInfo(it, item) }
        if (themed != null) {
            // 四修 Info 化：tint 判定随图，单色图落 imageTintList
            // （光栅化位图必然生效），全彩图清 tint。
            view.imageTintList = if (themed.tintWithTheme) {
                ColorStateList.valueOf(itemIconColor(item))
            } else {
                null
            }
            view.setImageDrawable(themed.drawable)
            return
        }
        val res = if (isToggleAction(item.action)) {
            toggleIcon(item.action)
        } else {
            item.icon.takeIf { it != 0 } ?: android.R.drawable.ic_menu_help
        }
        view.setImageResource(res)
        view.imageTintList = ColorStateList.valueOf(itemIconColor(item))
    }

    private fun themedInfo(
        value: String,
        item: MenuItem,
    ): com.jobeen.hime.skin.icon.IconDrawableInfo? {
        val trimmed = value.trim()
        val renderable = trimmed.startsWith("data:image/png;") ||
            trimmed.startsWith("<svg") || trimmed.startsWith("<vector") ||
            trimmed.startsWith("svg:") ||
            (trimmed.startsWith("<?xml") && ("<svg" in trimmed || "<vector" in trimmed)) ||
            com.jobeen.hime.skin.icon.KeyIconValueParser.isFileIconValue(trimmed) ||
            (IconAlias.resolve(trimmed, MaterialSymbols.NAMES.keys)
                !in MaterialSymbols.NAMES.keys &&
                com.jobeen.hime.skin.icon.KeyIconValueParser
                    .textIconValue(trimmed) != null)
        if (renderable) {
            return runCatching {
                iconValueProvider(trimmed, itemIconColor(item), "toolbar.${item.id}")
            }.getOrNull()
        }
        val name = IconAlias.resolve(value, MaterialSymbols.NAMES.keys) ?: value
        return MaterialSymbols.drawable(
            context, name,
            (24f * context.resources.displayMetrics.density).toInt().coerceAtLeast(1),
        )?.let { com.jobeen.hime.skin.icon.IconDrawableInfo(it, true) }
    }

    private fun isToggleAction(action: PanelAction?): Boolean =
        action == PanelAction.TogglePrediction ||
            action == PanelAction.ToggleShowComment ||
            action == PanelAction.ToggleTraditionalChinese ||
            action == PanelAction.ToggleEmojiInput ||
            action == PanelAction.ToggleAsciiMode

    /**
     * 开关动作当前是否生效（M3：以 ToolbarToggleState.isActive 为准绳，
     * 菜单网格不再自写一份同义判定；isToggleAction 一半归 C 批 D4——
     * 旧 isToggle 判定待 C 批删除，本批不碰，避免两批同改）。
     */
    private fun isEnabled(action: PanelAction): Boolean =
        ToolbarToggleState.isActive(context, action)


    private fun toggleIcon(action: PanelAction): Int = when (action) {
        PanelAction.TogglePrediction ->  R.drawable.ic_keyboard_lightbulb_on_outline
        PanelAction.ToggleShowComment -> R.drawable.ic_keyboard_bubble
        PanelAction.ToggleTraditionalChinese -> R.drawable.ic_keyboard_traditional_ch
        PanelAction.ToggleEmojiInput -> R.drawable.ic_keyboard_sticker_emoji
        PanelAction.ToggleAsciiMode -> R.drawable.ic_keyboard_english_mode
        else -> android.R.drawable.ic_menu_help
    }


    private fun itemIconColor(item: MenuItem): Int = itemIconColor(item.action)

    private fun itemIconColor(action: PanelAction?): Int =
        if (action != null && isToggleAction(action) && isEnabled(action)) colors.panel.toolbarActived else colors.panel.toolbarIcon

    private fun itemTextColor(item: MenuItem): Int = itemTextColor(item.action)

    private fun itemTextColor(action: PanelAction?): Int =
        if (action != null && isToggleAction(action) && isEnabled(action)) colors.panel.toolbarActived else colors.panel.toolbarText
}
