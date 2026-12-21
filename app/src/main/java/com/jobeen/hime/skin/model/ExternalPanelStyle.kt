// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.model

import kotlinx.serialization.Serializable

/** Imported per-page panel geometry; absence keeps the normal Hime panel. */
@Serializable
data class ExternalPanelStyle(
    val preedit: PreeditStyleSpec? = null,
    val horizontal: CandidateAreaStyleSpec? = null,
    val vertical: CandidateAreaStyleSpec? = null,
    val horizontalText: ExternalCandidateTextStyle? = null,
    val verticalText: ExternalCandidateTextStyle? = null,
    val expandLeft: Boolean = false,
    val verticalBottomRow: VerticalBottomRowSpec? = null,
    /** null keeps the default toolbar; empty explicitly declares no middle buttons. */
    val toolbarIds: List<String>? = null,
    val toolbarSlots: List<ToolbarSlot>? = null,
    val toolbarMenuAction: MenuAction = MenuAction.MENU,
    val verticalMaxRows: Int? = null,
    val verticalMaxColumns: Int? = null,
    /** Imported strip height is bounded independently of keyboard key geometry. */
    val collapsedHeightDp: Float? = null,
    /** false suppresses the floating preedit view, without changing engine/editor composition. */
    val compositionVisible: Boolean? = null,
    val horizontalFillsAvailableWidth: Boolean? = null,
    val showsExpand: Boolean? = null,
    /** null keeps Hime's existing expanded layout. */
    val expandedMode: String? = null,
    val expandedColumns: Int? = null,
    val expandedRowSpacingDp: Float? = null,
    val expandedColumnSpacingDp: Float? = null,
    val expandedFullRowTextLength: Int? = null,
    /** Theme-level outer margin from keyboardStyle insets; null keeps user padding. */
    val outerInsets: AreaInsets? = null,
    /** Floating face target scale/alpha/lock declared by the skin page. */
    val floatingScaleX: Float? = null,
    val floatingScaleY: Float? = null,
    val floatingAlpha: Float? = null,
    val floatingLocked: Boolean? = null,
) {
    /** Also validate serialized bundles; converter bounds alone are insufficient. */
    fun validate(): List<String> = buildList {
        fun number(name: String, value: Float?, low: Float = 0f, high: Float = 96f) {
            if (value != null && (!value.isFinite() || value !in low..high)) add("$name: out of range")
        }
        fun insets(name: String, value: AreaInsets) {
            number("$name.left", value.left); number("$name.top", value.top)
            number("$name.right", value.right); number("$name.bottom", value.bottom)
        }
        preedit?.let {
            number("preedit.heightDp", it.heightDp, 4f, 128f)
            number("preedit.cornerRadiusDp", it.cornerRadiusDp)
            number("preedit.paddingDp", it.paddingDp)
            number("preedit.fontSizeDp", it.fontSizeDp, 4f)
            number("preedit.secondaryFontSizeDp", it.secondaryFontSizeDp, 4f)
            insets("preedit.insets", it.insets)
        }
        for ((name, area) in listOf("horizontal" to horizontal, "vertical" to vertical)) area?.let {
            insets("$name.insets", it.insets)
            number("$name.pillPadDp", it.pillPadDp); number("$name.pillGapDp", it.pillGapDp)
            number("$name.cellPadDp", it.cellPadDp); number("$name.minWordSpaceDp", it.minWordSpaceDp)
            number("$name.minRowHeightDp", it.minRowHeightDp, 1f)
        }
        for ((name, text) in listOf("horizontalText" to horizontalText, "verticalText" to verticalText)) text?.let {
            number("$name.textSize", it.textSize, 4f); number("$name.indexSize", it.indexSize, 4f)
            number("$name.commentSize", it.commentSize, 4f)
        }
        if (toolbarIds != null && (toolbarIds.size > 9 || toolbarIds.any { !Regex("[a-z_]{1,64}").matches(it) })) {
            add("toolbarIds: invalid buttons")
        }
        if (toolbarSlots != null && (toolbarSlots.isEmpty() || toolbarSlots.size > 3 || toolbarSlots.distinct().size != toolbarSlots.size)) {
            add("toolbarSlots: invalid slots")
        }
        if (toolbarIds?.isNotEmpty() == true && toolbarSlots != null && ToolbarSlot.CENTER !in toolbarSlots) {
            add("toolbarSlots: missing center")
        }
        if (verticalBottomRow?.returnLabel?.length?.let { it > 64 } == true) add("verticalBottomRow.returnLabel: too long")
        verticalBottomRow?.order?.let { if (it.size > 4 || it.distinct().size != it.size) add("verticalBottomRow.order: invalid buttons") }
        if (verticalMaxRows != null && verticalMaxRows !in 1..16) add("verticalMaxRows: out of range")
        if (verticalMaxColumns != null && verticalMaxColumns !in 1..16) add("verticalMaxColumns: out of range")
        number("collapsedHeightDp", collapsedHeightDp, 36f, 56f)
        if (expandedMode != null && expandedMode !in setOf("adaptive", "list", "grid")) add("expandedMode: unknown mode")
        if (expandedColumns != null && expandedColumns !in 1..4) add("expandedColumns: out of range")
        number("expandedRowSpacingDp", expandedRowSpacingDp, 0f, 16f)
        number("expandedColumnSpacingDp", expandedColumnSpacingDp, 0f, 16f)
        if (expandedFullRowTextLength != null && expandedFullRowTextLength !in 1..40) add("expandedFullRowTextLength: out of range")
        outerInsets?.let { insets("outerInsets", it) }
        number("floatingScaleX", floatingScaleX, 0.1f, 1f)
        number("floatingScaleY", floatingScaleY, 0.1f, 1f)
        number("floatingAlpha", floatingAlpha, 0.1f, 1f)
    }
}

@Serializable
data class ExternalCandidateTextStyle(
    val textColor: Int? = null,
    val indexColor: Int? = null,
    val commentColor: Int? = null,
    val preferredTextColor: Int? = null,
    val preferredIndexColor: Int? = null,
    val preferredCommentColor: Int? = null,
    val preferredBackgroundColor: Int? = null,
    val highlightBackgroundColor: Int? = null,
    val textSize: Float? = null,
    val indexSize: Float? = null,
    val commentSize: Float? = null,
)
