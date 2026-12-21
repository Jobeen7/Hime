// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.model.CandidateAreaStyleSpec
import com.jobeen.hime.skin.model.ExternalPanelStyle
import com.jobeen.hime.skin.model.SkinIssue
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonNull

/** Static candidate presentation from the pinned 外观 v1/v2 wire schema. */
internal object AppearanceCandidateBarReader {
    // The default singleton is strict: unknown keys and invalid values stay errors.
    private val json = Json.Default

    @Serializable private data class Composition(val visible: String = "composingOnly")
    @Serializable private data class Collapsed(
        val height: Float = 44f,
        val cellPaddingX: Float = 12f,
        val cellSpacing: Float = 4f,
        val fillsAvailableWidth: Boolean? = null,
    )
    @Serializable private data class Expanded(
        val mode: String = "adaptive",
        val columns: Int = 2,
        val rowSpacing: Float = 4f,
        val columnSpacing: Float = 4f,
        val fullRowTextLength: Int = 8,
    )
    @Serializable private data class Controls(val pagePosition: String = "both", val showsExpand: Boolean = true)
    @Serializable private data class Document(
        val formatVersion: Int = 1,
        val id: String,
        val name: String,
        val author: String? = null,
        val compositionRow: Composition = Composition(),
        val collapsed: Collapsed = Collapsed(),
        val expanded: Expanded = Expanded(),
        val controls: Controls = Controls(),
    )

    fun decode(node: JsonObject, expectedId: String, issues: MutableList<SkinIssue>): ExternalPanelStyle? {
        if (node.toString().toByteArray(Charsets.UTF_8).size > 128 * 1024) return null
        // Older Hime fixtures omitted version; an explicitly supplied value must be a JSON integer.
        node["formatVersion"]?.let { version ->
            if (version !is JsonPrimitive || version.isString) return null
            val number = version.content.toIntOrNull() ?: return null
            if (number !in 1..2) return null
        }
        fun validTypes(section: String, numberKeys: Set<String>, boolKeys: Set<String> = emptySet()): Boolean {
            val value = node[section] ?: return true
            val obj = value as? JsonObject ?: return false
            return obj.all { (key, item) ->
                when (key) {
                    in numberKeys -> item is JsonPrimitive && !item.isString && item.content.toDoubleOrNull()?.isFinite() == true
                    in boolKeys -> item is JsonPrimitive && !item.isString &&
                        (item.content in setOf("true", "false") || key == "fillsAvailableWidth" && item == JsonNull)
                    else -> true
                }
            }
        }
        if (!validTypes("collapsed", setOf("height", "cellPaddingX", "cellSpacing"), setOf("fillsAvailableWidth")) ||
            !validTypes("expanded", setOf("columns", "rowSpacing", "columnSpacing", "fullRowTextLength")) ||
            !validTypes("controls", emptySet(), setOf("showsExpand"))) return null
        val doc = runCatching { json.decodeFromJsonElement(Document.serializer(), node) }.getOrNull() ?: return null
        if (doc.formatVersion !in 1..2 || doc.id != expectedId || doc.name.isBlank()) return null
        if (!doc.id.matches(Regex("[A-Za-z0-9_-]+"))) return null
        val c = doc.collapsed
        val e = doc.expanded
        if (!c.height.isFinite() || c.height !in 36f..56f || !c.cellPaddingX.isFinite() || c.cellPaddingX !in 4f..24f ||
            !c.cellSpacing.isFinite() || c.cellSpacing !in 0f..16f) return null
        if (e.mode !in setOf("adaptive", "list", "grid") || e.columns !in 1..4 || e.fullRowTextLength !in 1..40 ||
            !e.rowSpacing.isFinite() || e.rowSpacing !in 0f..16f ||
            !e.columnSpacing.isFinite() || e.columnSpacing !in 0f..16f) return null
        if (doc.compositionRow.visible !in setOf("composingOnly", "composingWithIdleRaw", "hidden")) return null
        if (doc.controls.pagePosition !in setOf("both", "leading", "trailing")) return null
        if (doc.compositionRow.visible == "composingWithIdleRaw") issues += SkinIssue(
            path = "candidateBar.compositionRow.visible", kind = SkinIssue.Kind.RETAINED_INACTIVE,
            detail = "候选栏的空闲原始编码行暂无输入源；仅在组字时显示预编辑，不复用旧组字内容。",
            code = "candidate_idle_raw_unavailable",
        )
        if (doc.controls.pagePosition != "both") {
            issues += SkinIssue(
                path = "candidateBar.controls.pagePosition", kind = SkinIssue.Kind.RETAINED_INACTIVE,
                detail = "候选翻页按钮位置尚未转换；保留 Hime 的翻页方式与设置。",
                code = "candidate_page_position_unmapped",
            )
        }
        return ExternalPanelStyle(
            horizontal = CandidateAreaStyleSpec(pillPadDp = c.cellPaddingX, pillGapDp = c.cellSpacing),
            collapsedHeightDp = c.height,
            compositionVisible = doc.compositionRow.visible != "hidden",
            horizontalFillsAvailableWidth = c.fillsAvailableWidth ?: true,
            showsExpand = doc.controls.showsExpand,
            expandedMode = e.mode,
            expandedColumns = e.columns,
            expandedRowSpacingDp = e.rowSpacing,
            expandedColumnSpacingDp = e.columnSpacing,
            expandedFullRowTextLength = e.fullRowTextLength,
        )
    }
}
