// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.panel

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import com.jobeen.hime.input.keyboard.impl.CskinActionResolver
import com.jobeen.hime.input.keyboard.impl.CskinKeyAction
import com.jobeen.hime.input.keyboard.impl.CskinVisuals
import com.jobeen.hime.input.keyboard.key.CskinBackdropBlur
import com.jobeen.hime.input.keyboard.key.CskinLayersView
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinLayoutNode
import com.jobeen.hime.skin.compat.cskin.CskinStyleType
import com.jobeen.hime.skin.compat.cskin.applyAlphaMultiplier
import com.jobeen.hime.skin.icon.CskinIconGlyphMapper
import com.jobeen.hime.skin.model.CandidateMenuAction
import com.jobeen.hime.skin.model.CandidateMenuItem
import com.jobeen.hime.skin.model.containsPeerVariable
import com.jobeen.hime.skin.model.resolveSchemaNameVariable
import com.jobeen.hime.skin.runtime.CskinContrastGuard
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator

data class CskinToolbarSymbol(
    val label: String,
    val action: Any? = null,
)

data class CskinToolbarChip(
    val label: String,
    val isIcon: Boolean,
    val colorArgb: Int,
    val action: CskinKeyAction = CskinKeyAction.None,
    val name: String = "",
    val iconKind: String? = null,
)

data class CskinPreeditColors(
    val backgroundArgb: Int,
    val textArgb: Int,
    val borderArgb: Int,
)

/**
 * Clean single-row panel renderer (Layer 4: Toolbar / Candidate / Panel).
 *
 * Switches mutually exclusively between the toolbar row and the candidate row
 * based on active composing/candidates state instead of permanently stacking
 * both rows vertically. Undefined toolbar placeholder IDs are never displayed
 * as raw internal text.
 */
class CskinPanelRenderer(
    context: Context,
    private var document: CskinLayoutDocument,
    private val onToolbarAction: (String, CskinKeyAction) -> Unit = { _, _ -> },
    private val onCandidate: (Int, String) -> Unit = { _, _ -> },
    private val onCandidateMenu: (Int, String, CandidateMenuItem) -> Unit = { _, _, _ -> },
    private var dark: Boolean = false,
    private var schemeName: String = "",
) : LinearLayout(context) {

    enum class BandMode {
        TOOLBAR,
        CANDIDATES,
    }

    private var state: CskinInputState = CskinInputState()
    private var currentCandidates: List<String> = emptyList()
    private var toolbarSymbols: List<CskinToolbarSymbol> = emptyList()
    private var candidateMenuItems: List<CandidateMenuItem> = defaultCandidateMenuItems()
    private var currentBandMode: BandMode = BandMode.TOOLBAR

    private val barContainer = FrameLayout(context)
    private val toolbarScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = true
    }
    private val toolbarContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val candidateScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
    }
    private val candidateContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    init {
        orientation = VERTICAL
        val barHeightPx = (effectiveBarHeightDp() * resources.displayMetrics.density).toInt()
        toolbarScroll.addView(
            toolbarContainer,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        candidateScroll.addView(
            candidateContainer,
            FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT),
        )
        barContainer.addView(
            toolbarScroll,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        barContainer.addView(
            candidateScroll,
            FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        addView(barContainer, LayoutParams(LayoutParams.MATCH_PARENT, barHeightPx))

        if (document.toolbarEntries.isNotEmpty()) {
            toolbarSymbols = document.toolbarEntries.map {
                CskinToolbarSymbol(label = it.label, action = it.action)
            }
        }
        applyDocumentMenuItems()
        applyBackdrop()
        rebuildToolbar()
        updateBandVisibility()
    }

    fun updateDocument(newDocument: CskinLayoutDocument) {
        document = newDocument
        val barHeightPx = (effectiveBarHeightDp() * resources.displayMetrics.density).toInt()
        barContainer.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, barHeightPx)
        if (document.toolbarEntries.isNotEmpty() && toolbarSymbols.isEmpty()) {
            toolbarSymbols = document.toolbarEntries.map {
                CskinToolbarSymbol(label = it.label, action = it.action)
            }
        }
        applyDocumentMenuItems()
        applyBackdrop()
        rebuildToolbar()
        rebuildCandidates()
        updateBandVisibility()
    }

    fun updateState(newState: CskinInputState) {
        if (state == newState) return
        state = newState
        rebuildToolbar()
        updateBandVisibility()
    }

    fun updateSchemeName(newSchemeName: String) {
        if (schemeName == newSchemeName) return
        schemeName = newSchemeName
        rebuildToolbar()
    }

    fun updateDark(newDark: Boolean) {
        if (dark == newDark) return
        dark = newDark
        applyBackdrop()
        rebuildToolbar()
        rebuildCandidates()
    }

    fun setToolbarSymbols(items: List<CskinToolbarSymbol>) {
        toolbarSymbols = items
        rebuildToolbar()
    }

    fun setCandidateMenuItems(items: List<CandidateMenuItem>) {
        candidateMenuItems = if (items.isNotEmpty()) items else defaultCandidateMenuItems()
    }

    fun setCandidates(candidates: List<String>) {
        currentCandidates = candidates
        rebuildCandidates()
        updateBandVisibility()
    }

    fun currentBandMode(): BandMode = currentBandMode

    fun resolvedPreeditColors(): CskinPreeditColors =
        preeditColorsFor(document, dark)

    private fun effectiveBarHeightDp(): Float =
        document.toolbarHeight.coerceIn(32f, 72f)

    private fun applyDocumentMenuItems() {
        val parsed = document.candidateContextMenu
        if (parsed.isEmpty()) {
            candidateMenuItems = defaultCandidateMenuItems()
            return
        }
        candidateMenuItems = parsed.map { entry ->
            val action = when (entry.action.lowercase()) {
                "copy" -> CandidateMenuAction.COPY
                "forget", "delete" -> CandidateMenuAction.FORGET
                else -> CandidateMenuAction.SELECT
            }
            CandidateMenuItem(name = entry.title, action = action)
        }
    }

    private fun applyBackdrop() {
        val bgStyle = (document.toolbarBackgroundStyleName ?: document.backgroundStyleName)
            ?.let { document.styles[it] }
        val fallbackTint = bgStyle?.normalColor
            ?: if (dark) 0xCC1C1C1E.toInt() else 0xCCF2F2F7.toInt()
        val blur = bgStyle?.blur ?: document.blur
        if (blur != null && blur.enabled) {
            CskinBackdropBlur.apply(
                host = this,
                blurConfig = blur,
                tintFallbackColor = fallbackTint,
            )
        } else if (bgStyle?.normalColor != null) {
            setBackgroundColor(applyAlphaMultiplier(bgStyle.normalColor, document.alpha))
        } else {
            background = null
        }
    }

    private fun updateBandVisibility() {
        val showCandidates = state.preediting || currentCandidates.isNotEmpty()
        currentBandMode = if (showCandidates) BandMode.CANDIDATES else BandMode.TOOLBAR
        toolbarScroll.visibility = if (showCandidates) View.GONE else View.VISIBLE
        candidateScroll.visibility = if (showCandidates) View.VISIBLE else View.GONE
    }

    private fun rebuildToolbar() {
        toolbarContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (6f * density).toInt()
        val chips = toolbarChips(document, state, dark, schemeName)

        if (chips.isNotEmpty()) {
            for (chip in chips) {
                if (chip.iconKind == null && chip.name.isBlank()) continue
                val itemView: View = if (chip.iconKind != null) {
                    CskinToolbarIconView(context, chip.iconKind, chip.colorArgb)
                } else {
                    TextView(context).apply {
                        text = chip.name
                        setTextColor(chip.colorArgb)
                        textSize = 14f
                        gravity = Gravity.CENTER
                        maxLines = 1
                        isSingleLine = true
                        setPadding(padH, 0, padH, 0)
                    }
                }
                itemView.isClickable = true
                itemView.isFocusable = true
                itemView.setOnClickListener {
                    onToolbarAction(chip.name, chip.action)
                }
                toolbarContainer.addView(
                    itemView,
                    LayoutParams(0, LayoutParams.MATCH_PARENT, 1f),
                )
            }
        }

        for (sym in toolbarSymbols) {
            val fgColor = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
            val tv = TextView(context).apply {
                text = sym.label
                setTextColor(fgColor)
                textSize = 15f
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                setPadding(padH, 0, padH, 0)
                setOnClickListener {
                    val resolved = CskinActionResolver.resolveRaw(sym.action)
                    val action = if (resolved is CskinKeyAction.None && sym.label.isNotEmpty()) {
                        CskinKeyAction.Text(sym.label)
                    } else {
                        resolved
                    }
                    onToolbarAction(sym.label, action)
                }
            }
            toolbarContainer.addView(
                tv,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT),
            )
        }
    }

    private fun rebuildCandidates() {
        candidateContainer.removeAllViews()
        val density = resources.displayMetrics.density
        val padH = (12f * density).toInt()
        val normalText = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
        val primaryText = if (dark) 0xFF7FB3FF.toInt() else 0xFF0A66C2.toInt()

        for ((index, candidate) in currentCandidates.withIndex()) {
            val tv = TextView(context).apply {
                text = candidate
                textSize = 17f
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                setTextColor(if (index == 0) primaryText else normalText)
                setPadding(padH, 0, padH, 0)
                setOnClickListener { onCandidate(index, candidate) }
                setOnLongClickListener { anchor ->
                    showCandidateMenu(anchor, index, candidate)
                    true
                }
            }
            candidateContainer.addView(
                tv,
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT),
            )
        }
    }

    private fun showCandidateMenu(anchor: View, index: Int, candidate: String) {
        val items = if (candidateMenuItems.isNotEmpty()) {
            candidateMenuItems
        } else {
            defaultCandidateMenuItems()
        }
        val popup = PopupMenu(context, anchor)
        items.forEachIndexed { idx, item ->
            popup.menu.add(0, idx, idx, item.name)
        }
        popup.setOnMenuItemClickListener { menuItem ->
            val picked = items.getOrNull(menuItem.itemId) ?: return@setOnMenuItemClickListener false
            onCandidateMenu(index, candidate, picked)
            true
        }
        popup.show()
    }

    companion object {
        const val PANEL_BAR_HEIGHT_DP = 45f // 宿主守门面

        /**
         * Resolves preedit pill colors from the active Cskin light/dark state
         * so host pure-black themes never leak into the top-left preedit box.
         */
        fun preeditColorsFor(document: CskinLayoutDocument, dark: Boolean): CskinPreeditColors {
            val style = (document.toolbarBackgroundStyleName ?: document.backgroundStyleName)
                ?.let { document.styles[it] }
            val rawBg = style?.normalColor
            val bg = when {
                rawBg != null && ((rawBg ushr 24) and 0xFF) >= 0x80 -> rawBg
                dark -> 0xE62C2C2E.toInt()
                else -> 0xF2F2F2F7.toInt()
            }
            val text = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
            val border = if (dark) 0x33FFFFFF else 0x1F000000
            return CskinPreeditColors(
                backgroundArgb = bg,
                textArgb = CskinContrastGuard.ensureContrast(text, bg, dark = dark),
                borderArgb = border,
            )
        }

        fun applyPreeditStyle(view: View, textView: TextView?, document: CskinLayoutDocument, dark: Boolean) {
            val colors = preeditColorsFor(document, dark)
            val density = view.resources.displayMetrics.density
            view.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8f * density
                setColor(colors.backgroundArgb)
                setStroke((0.75f * density).toInt().coerceAtLeast(1), colors.borderArgb)
            }
            textView?.setTextColor(colors.textArgb)
        }

        fun toolbarCellNames(document: CskinLayoutDocument): List<String> {
            val out = ArrayList<String>()
            fun collect(nodes: List<CskinLayoutNode>) {
                for (node in nodes) {
                    when (node) {
                        is CskinLayoutNode.HStack -> collect(node.subviews)
                        is CskinLayoutNode.VStack -> collect(node.subviews)
                        is CskinLayoutNode.Cell -> out += node.buttonName
                    }
                }
            }
            collect(document.toolbarLayout)
            return out
        }

        fun hasHorizontalCandidates(document: CskinLayoutDocument): Boolean =
            document.horizontalCandidatesLayout.isNotEmpty()

        fun toolbarChips(
            document: CskinLayoutDocument,
            state: CskinInputState,
            dark: Boolean = false,
            schemeName: String = "",
        ): List<CskinToolbarChip> {
            val names = toolbarCellNames(document).distinct()
            val out = ArrayList<CskinToolbarChip>(names.size)
            for (name in names) {
                val button = document.buttons[name]
                if (button == null) {
                    // Never display raw internal IDs (e.g. `toolbarKeyboardSetting`).
                    knownToolbarFallbackChip(name, dark)?.let { out += it }
                    continue
                }
                if (button.type == "horizontalSymbols" && document.toolbarEntries.isNotEmpty()) {
                    val limit = button.maxColumns ?: 8
                    for (entry in document.toolbarEntries.take(limit)) {
                        // 按 styleName 前景图标映射，禁裸内部 ID 上屏（宿主适配）
                        val entryButton = entry.styleName?.let { document.buttons[it] }
                        val fgStyle = entryButton?.base?.foregroundStyles.orEmpty()
                            .mapNotNull { document.styles[it] }.firstOrNull()
                            ?: entry.styleName?.let { document.styles[it] }
                        val kind = fgStyle?.let { CskinIconGlyphMapper.toolbarIconKind(it) }
                        val glyph = fgStyle?.let { CskinVisuals.glyphFor(it) }.orEmpty()
                        val fg = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
                        out += CskinToolbarChip(
                            label = if (kind != null) glyph else "",
                            isIcon = true,
                            colorArgb = fg,
                            action = CskinActionResolver.resolveRaw(entry.action),
                            name = entry.label,
                            iconKind = kind,
                        )
                    }
                    continue
                }
                toolbarChip(document, name, state, dark, schemeName).let { chip ->
                    if (chip.iconKind != null || chip.name.isNotBlank()) {
                        out += chip
                    }
                }
            }
            return out
        }

        private fun knownToolbarFallbackChip(rawName: String, dark: Boolean): CskinToolbarChip? {
            val lower = rawName.lowercase()
            val fg = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
            return when {
                lower.contains("keyboardsetting") || lower.contains("settings") ->
                    CskinToolbarChip(
                        label = "",
                        isIcon = true,
                        colorArgb = fg,
                        action = CskinKeyAction.Command("settings"),
                        name = rawName,
                        iconKind = "toggle",
                    )
                lower.contains("dismiss") || lower.contains("hide") ->
                    CskinToolbarChip(
                        label = "",
                        isIcon = true,
                        colorArgb = fg,
                        action = CskinKeyAction.Command("#收起键盘"),
                        name = rawName,
                        iconKind = "chevronDown",
                    )
                lower.contains("clipboard") || lower.contains("paste") ->
                    CskinToolbarChip(
                        label = "",
                        isIcon = true,
                        colorArgb = fg,
                        action = CskinKeyAction.Command("#showPasteboardView"),
                        name = rawName,
                        iconKind = "clipboardSearch",
                    )
                lower.contains("phrase") ->
                    CskinToolbarChip(
                        label = "",
                        isIcon = true,
                        colorArgb = fg,
                        action = CskinKeyAction.Command("#showPhraseView"),
                        name = rawName,
                        iconKind = "heart",
                    )
                else -> null
            }
        }

        fun toolbarChip(
            document: CskinLayoutDocument,
            name: String,
            state: CskinInputState,
            dark: Boolean = false,
            schemeName: String = "",
        ): CskinToolbarChip {
            val button = document.buttons[name]
                ?: return knownToolbarFallbackChip(name, dark)
                    ?: CskinToolbarChip(
                        label = "",
                        isIcon = false,
                        colorArgb = if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt(),
                        name = name,
                    )
            val effective = CskinStateEvaluator.effectiveOverride(button, state)
            val action = CskinActionResolver.resolve(button, state)
            val bgColor = effective.backgroundStyle?.let { document.styles[it]?.normalColor }
                ?: if (dark) 0xFF1C1C1E.toInt() else 0xFFF2F2F7.toInt()
            val fgStyle = effective.foregroundStyles.orEmpty()
                .mapNotNull { document.styles[it] }
                .firstOrNull()

            val rawColor = fgStyle?.normalColor ?: if (dark) 0xFFFFFFFF.toInt() else 0xFF111111.toInt()
            val colorArgb = if (dark) {
                0xFFFFFFFF.toInt()
            } else {
                CskinContrastGuard.ensureContrast(rawColor, bgColor, dark = dark)
            }

            if (fgStyle != null && fgStyle.type == CskinStyleType.SYSTEM_IMAGE) {
                val kind = CskinIconGlyphMapper.toolbarIconKind(fgStyle)
                val glyph = CskinVisuals.glyphFor(fgStyle).orEmpty()
                val safeGlyph = if (CskinLayersView.containsPrivateUseCodepoint(glyph) && kind == null) {
                    ""
                } else {
                    glyph
                }
                return CskinToolbarChip(
                    label = safeGlyph,
                    isIcon = true,
                    colorArgb = colorArgb,
                    action = action,
                    name = name,
                    iconKind = kind ?: "toggle",
                )
            }

            val rawText = fgStyle?.text.orEmpty()
            val resolvedLabel = when {
                rawText.contains('$') && !containsPeerVariable(rawText) -> ""
                rawText.contains('$') -> resolveSchemaNameVariable(rawText, schemeName)
                CskinLayersView.containsPrivateUseCodepoint(rawText) -> ""
                else -> rawText
            }
            return CskinToolbarChip(
                label = resolvedLabel,
                isIcon = false,
                colorArgb = colorArgb,
                action = action,
                name = name,
            )
        }

        fun defaultCandidateMenuItems(): List<CandidateMenuItem> = listOf(
            CandidateMenuItem(name = "选定", action = CandidateMenuAction.SELECT),
            CandidateMenuItem(name = "复制", action = CandidateMenuAction.COPY),
            CandidateMenuItem(name = "遗忘", action = CandidateMenuAction.FORGET),
        )
    }
}

class CskinToolbarIconView(
    context: Context,
    private val kind: String,
    private val colorArgb: Int,
) : View(context) {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorArgb
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val defaultSize = (36f * density).toInt()
        setMeasuredDimension(
            resolveSize(defaultSize, widthMeasureSpec),
            resolveSize(defaultSize, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = (minOf(width, height) * 0.28f).coerceAtLeast(6f * density)
        strokePaint.strokeWidth = (1.7f * density).coerceAtLeast(1.2f)
        strokePaint.color = colorArgb
        path.reset()

        when (kind) {
            "hexagon" -> {
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60.0 * i) - 30.0)
                    val px = cx + (r * Math.cos(angle)).toFloat()
                    val py = cy + (r * Math.sin(angle)).toFloat()
                    if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                }
                path.close()
                canvas.drawPath(path, strokePaint)
            }
            "hash" -> {
                val d = r * 0.4f
                canvas.drawLine(cx - d, cy - r, cx - d, cy + r, strokePaint)
                canvas.drawLine(cx + d, cy - r, cx + d, cy + r, strokePaint)
                canvas.drawLine(cx - r, cy - d, cx + r, cy - d, strokePaint)
                canvas.drawLine(cx - r, cy + d, cx + r, cy + d, strokePaint)
            }
            "toggle" -> {
                rect.set(cx - r, cy - r * 0.58f, cx + r, cy + r * 0.58f)
                canvas.drawRoundRect(rect, r * 0.58f, r * 0.58f, strokePaint)
                canvas.drawCircle(cx + r * 0.38f, cy, r * 0.28f, strokePaint)
            }
            "terminal" -> {
                path.moveTo(cx - r * 0.7f, cy - r * 0.5f)
                path.lineTo(cx - r * 0.1f, cy)
                path.lineTo(cx - r * 0.7f, cy + r * 0.5f)
                canvas.drawPath(iconPathOr(path), strokePaint)
                canvas.drawLine(cx + r * 0.05f, cy + r * 0.5f, cx + r * 0.75f, cy + r * 0.5f, strokePaint)
            }
            "heart" -> {
                path.moveTo(cx, cy + r * 0.75f)
                path.cubicTo(cx - r * 1.15f, cy + r * 0.1f, cx - r * 0.9f, cy - r * 0.85f, cx, cy - r * 0.25f)
                path.cubicTo(cx + r * 0.9f, cy - r * 0.85f, cx + r * 1.15f, cy + r * 0.1f, cx, cy + r * 0.75f)
                canvas.drawPath(path, strokePaint)
            }
            "clipboardSearch" -> {
                rect.set(cx - r * 0.7f, cy - r * 0.75f, cx + r * 0.45f, cy + r * 0.75f)
                canvas.drawRoundRect(rect, r * 0.2f, r * 0.2f, strokePaint)
                canvas.drawCircle(cx + r * 0.45f, cy + r * 0.4f, r * 0.34f, strokePaint)
                canvas.drawLine(cx + r * 0.7f, cy + r * 0.66f, cx + r * 0.95f, cy + r * 0.92f, strokePaint)
            }
            else -> {
                path.moveTo(cx - r * 0.7f, cy - r * 0.3f)
                path.lineTo(cx, cy + r * 0.4f)
                path.lineTo(cx + r * 0.7f, cy - r * 0.3f)
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    private fun iconPathOr(p: Path): Path = p
}
