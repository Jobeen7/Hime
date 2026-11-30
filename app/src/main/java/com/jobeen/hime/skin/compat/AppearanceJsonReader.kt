// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.parseSkinHexColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 外观/布局 JSON 直读（kotlinx.serialization，字段子集，`ignoreUnknownKeys = true`）：
 * - 布局文档：`{id, name, input, rows[]}`（行/键/动作/长按）；
 * - 外观文档：`{formatVersion, id, name, appearance, skin, candidateBar}`；
 * - 皮肤文档：`{formatVersion, id, name, variants{light,dark}, typography, keycap, spacing}`。
 * 按内容嗅探识别，不以扩展名识别；布局与外观按 id 配对（外观先到则暂存样式，
 * 布局后到时合并；反之亦然）。字节预算：布局 1 MB；外观无图 256 KB、带图 2 MB。
 * 未知字段丢弃不报错；非法值（空 id、空行、宽 ≤0、颜色角色/取值非法、数值越界）
 * 拒绝整文件并记 issue，绝不静默回落。
 */
object AppearanceJsonReader {

    const val MAX_LAYOUT_BYTES = 1024 * 1024
    const val MAX_APPEARANCE_BYTES = 256 * 1024
    const val MAX_APPEARANCE_BYTES_WITH_IMAGE = 2 * 1024 * 1024
    private const val MAX_ROWS = 16
    private const val MAX_KEYS_TOTAL = 256
    private const val MAX_LONG_PRESS = 16

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class LayoutActionDoc(
        val type: String,
        val value: String? = null,
        val asciiValue: String? = null,
    )

    @Serializable
    data class LayoutOptionDoc(
        val label: String,
        val action: LayoutActionDoc,
    )

    @Serializable
    data class LayoutKeyDoc(
        val label: String,
        val secondaryLabel: String? = null,
        val width: Double? = null,
        val action: LayoutActionDoc,
        val longPress: List<LayoutOptionDoc>? = null,
        val titleMode: String? = null,
        val codes: String? = null,
    )

    @Serializable
    data class LayoutRowDoc(val keys: List<LayoutKeyDoc> = emptyList())

    @Serializable
    data class LayoutInputDoc(
        val schemaID: String? = null,
        val builtinLayout: String? = null,
    )

    @Serializable
    data class LayoutDoc(
        val id: String,
        val name: String,
        val input: LayoutInputDoc = LayoutInputDoc(),
        val rows: List<LayoutRowDoc> = emptyList(),
        val longPressDelay: Double? = null,
    )

    @Serializable
    data class SkinBackgroundDoc(
        val type: String = "solid",
        val color: String? = null,
        val from: String? = null,
        val to: String? = null,
        val direction: String? = null,
        val colors: List<String>? = null,
        val image: String? = null,
        val align: String? = null,
    )

    @Serializable
    data class SkinVariantDoc(
        val colors: Map<String, String>? = null,
        val background: SkinBackgroundDoc? = null,
    )

    @Serializable
    data class SkinVariantsDoc(
        val light: SkinVariantDoc? = null,
        val dark: SkinVariantDoc? = null,
    )

    @Serializable
    data class SkinTypographyDoc(
        val family: String = "system",
        val weight: String = "medium",
        val keySize: Double = 22.0,
        val secondarySize: Double = 11.0,
        val candidateSize: Double = 20.0,
    )

    @Serializable
    data class SkinKeycapDoc(
        val cornerRadius: Double = 6.0,
        val borderWidth: Double = 0.0,
        val shadow: String = "subtle",
    )

    @Serializable
    data class SkinSpacingDoc(
        val visualInsetX: Double = 2.0,
        val visualInsetY: Double = 2.0,
    )

    @Serializable
    data class SkinDoc(
        val formatVersion: Int = 1,
        val id: String,
        val name: String,
        val author: String? = null,
        val variants: SkinVariantsDoc = SkinVariantsDoc(),
        val typography: SkinTypographyDoc = SkinTypographyDoc(),
        val keycap: SkinKeycapDoc = SkinKeycapDoc(),
        val spacing: SkinSpacingDoc = SkinSpacingDoc(),
    )

    @Serializable
    data class AppearanceDoc(
        val formatVersion: Int = 1,
        val id: String,
        val name: String,
        val author: String? = null,
        val appearance: String = "system",
        val skin: SkinDoc,
        val candidateBar: kotlinx.serialization.json.JsonObject? = null,
    )

    /** 解码结果：布局与样式至多其一为空（外观文档无布局、布局文档无样式）。 */
    data class Decoded(
        val skinId: String,
        val name: String,
        val layout: LayoutModel?,
        val style: SkinStyle?,
        val issues: List<SkinIssue>,
    )

    /** 内容嗅探：外观文档（含 skin）/ 布局文档（含 rows + input）/ 裸皮肤文档（含 variants）/ 其他。 */
    enum class Sniffed { APPEARANCE, LAYOUT, SKIN, OTHER }

    fun sniff(text: String): Sniffed {
        val t = text.trimStart()
        if (!t.startsWith("{")) return Sniffed.OTHER
        return try {
            val tree = json.parseToJsonElement(t) as? kotlinx.serialization.json.JsonObject
                ?: return Sniffed.OTHER
            when {
                "skin" in tree -> Sniffed.APPEARANCE
                "rows" in tree && "input" in tree -> Sniffed.LAYOUT
                "variants" in tree && "id" in tree -> Sniffed.SKIN
                else -> Sniffed.OTHER
            }
        } catch (_: Exception) {
            Sniffed.OTHER
        }
    }

    fun decode(text: String, skinIdHint: String? = null): Decoded? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        return when (sniff(text)) {
            Sniffed.LAYOUT -> {
                if (bytes.size > MAX_LAYOUT_BYTES) return null
                val doc = runCatching { json.decodeFromString<LayoutDoc>(text) }.getOrNull()
                    ?: return null
                decodeLayout(doc, skinIdHint)
            }
            Sniffed.APPEARANCE -> {
                val withImage = text.contains("\"image\"")
                val limit = if (withImage) MAX_APPEARANCE_BYTES_WITH_IMAGE else MAX_APPEARANCE_BYTES
                if (bytes.size > limit) return null
                val doc = runCatching { json.decodeFromString<AppearanceDoc>(text) }.getOrNull()
                    ?: return null
                decodeAppearance(doc, skinIdHint)
            }
            Sniffed.SKIN -> {
                val withImage = text.contains("\"image\"")
                val limit = if (withImage) MAX_APPEARANCE_BYTES_WITH_IMAGE else MAX_APPEARANCE_BYTES
                if (bytes.size > limit) return null
                val doc = runCatching { json.decodeFromString<SkinDoc>(text) }.getOrNull()
                    ?: return null
                val style = decodeSkin(doc) ?: return null
                Decoded(
                    skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: doc.id,
                    name = doc.name,
                    layout = null,
                    style = style,
                    issues = emptyList(),
                )
            }
            Sniffed.OTHER -> null
        }
    }

    private fun decodeLayout(doc: LayoutDoc, skinIdHint: String?): Decoded? {
        val issues = mutableListOf<SkinIssue>()
        val id = doc.id.trim()
        if (id.isEmpty() || doc.name.isBlank()) return null
        if (doc.rows.isEmpty() || doc.rows.size > MAX_ROWS) return null
        var totalKeys = 0
        var asciiIgnored = false
        var codesSkipped = false
        val rows = mutableListOf<List<LayoutKeyModel>>()
        for ((rowIdx, row) in doc.rows.withIndex()) {
            if (row.keys.isEmpty()) return null
            val keys = mutableListOf<LayoutKeyModel>()
            for ((colIdx, key) in row.keys.withIndex()) {
                totalKeys++
                if (totalKeys > MAX_KEYS_TOTAL) return null
                if (key.label.isEmpty()) return null
                val width = key.width ?: 1.0
                if (!width.isFinite() || width <= 0.0) return null
                if (key.action.asciiValue != null) asciiIgnored = true
                if (key.codes != null) codesSkipped = true
                val tap = mapAction(key.action, issues) ?: return null
                val longPress = key.longPress
                    ?.take(MAX_LONG_PRESS)
                    ?.mapNotNull { opt ->
                        if (opt.label.isEmpty()) return null
                        mapAction(opt.action, issues)
                    }
                keys += LayoutKeyModel(
                    stableId = "r${rowIdx}c${colIdx}",
                    label = key.label,
                    widthWeight = width,
                    rowSpan = 1,
                    alignSpanEnd = false,
                    tap = tap,
                    swipeUp = null,
                    swipeDown = null,
                    longPress = longPress?.ifEmpty { null },
                    secondaryLabel = key.secondaryLabel,
                )
            }
            rows += keys
        }
        if (asciiIgnored) issues += skinReadIssue("ascii_value_ignored", "双语 literal 的 asciiValue 一期不消费", doc.id)
        if (codesSkipped) issues += skinReadIssue("merged_codes_skipped", "合并键 codes 一期不消费（仅用 action 的码）", doc.id)
        return Decoded(
            skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: id,
            name = doc.name,
            layout = LayoutModel(layoutId = skinIdHint?.takeIf { it.isNotBlank() } ?: id, name = doc.name, rows = rows),
            style = null,
            issues = issues,
        )
    }

    private fun decodeAppearance(doc: AppearanceDoc, skinIdHint: String?): Decoded? {
        val issues = mutableListOf<SkinIssue>()
        if (doc.id.isBlank() || doc.name.isBlank()) return null
        if (doc.candidateBar == null) {
            issues += skinReadIssue("candidate_bar_missing", "候选栏定义缺失，一期按默认候选栏", doc.id)
        }
        val style = decodeSkin(doc.skin, issues) ?: return null
        return Decoded(
            skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: doc.id,
            name = doc.name,
            layout = null,
            style = style,
            issues = issues,
        )
    }

    /** 皮肤文档 → SkinStyle：非法值拒绝整文件（与来源的“非法值仍拒绝”同口径）。 */
    fun decodeSkin(doc: SkinDoc, issues: MutableList<SkinIssue> = mutableListOf()): SkinStyle? {
        if (doc.formatVersion !in 1..2) return null
        if (doc.id.isEmpty() || !doc.id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        if (doc.name.isBlank()) return null
        if (doc.typography.family !in setOf("system", "rounded", "serif", "monospaced")) return null
        if (doc.typography.weight !in setOf("regular", "medium", "semibold")) return null
        if (!doc.typography.keySize.isFinite() || doc.typography.keySize !in 16.0..28.0) return null
        if (!doc.typography.secondarySize.isFinite() || doc.typography.secondarySize !in 10.0..16.0) return null
        if (!doc.typography.candidateSize.isFinite() || doc.typography.candidateSize !in 16.0..30.0) return null
        if (!doc.keycap.cornerRadius.isFinite() || doc.keycap.cornerRadius !in 0.0..16.0) return null
        if (!doc.keycap.borderWidth.isFinite() || doc.keycap.borderWidth !in 0.0..2.0) return null
        if (doc.keycap.shadow !in setOf("none", "subtle")) return null
        if (!doc.spacing.visualInsetX.isFinite() || doc.spacing.visualInsetX !in 0.0..6.0) return null
        if (!doc.spacing.visualInsetY.isFinite() || doc.spacing.visualInsetY !in 0.0..6.0) return null
        fun variantColors(variant: SkinVariantDoc?): Map<String, String>? {
            val colors = variant?.colors ?: return null
            val out = linkedMapOf<String, String>()
            for ((k, v) in colors) {
                if (k !in SkinStyle.COLOR_ROLES) return null
                val hex = parseSkinHexColor(v) ?: return null
                out[k] = "#%06X".format(hex and 0xFFFFFF)
            }
            return out
        }
        val light = variantColors(doc.variants.light)
        val dark = variantColors(doc.variants.dark)
        if (doc.variants.light?.colors != null && light == null) return null
        if (doc.variants.dark?.colors != null && dark == null) return null
        fun background(variant: SkinVariantDoc?): Pair<String?, String?> {
            val bg = variant?.background ?: return null to null
            return when (bg.type) {
                "solid" -> bg.color to null
                "gradient" -> (bg.from ?: bg.colors?.firstOrNull()) to null
                "image" -> null to bg.image
                else -> null to null
            }
        }
        val (lightBgColor, lightBgImage) = background(doc.variants.light)
        val (darkBgColor, darkBgImage) = background(doc.variants.dark)
        if (doc.variants.light?.background?.type == "image" ||
            doc.variants.dark?.background?.type == "image"
        ) {
            issues += skinReadIssue("image_background_unresolved", "图片背景一期只记引用，不解内嵌图数据", doc.id)
        }
        return SkinStyle(
            colors = light ?: emptyMap(),
            darkColors = dark ?: emptyMap(),
            backgroundImage = lightBgImage,
            darkBackgroundImage = darkBgImage,
            backgroundColor = lightBgColor ?: darkBgColor,
            typography = SkinStyle.Typography(
                keySize = doc.typography.keySize,
                secondarySize = doc.typography.secondarySize,
                candidateSize = doc.typography.candidateSize,
                family = doc.typography.family,
            ),
            keycap = SkinStyle.Keycap(
                cornerRadius = doc.keycap.cornerRadius,
                borderWidth = doc.keycap.borderWidth,
                shadow = doc.keycap.shadow,
            ),
            spacing = SkinStyle.Spacing(
                visualInsetX = doc.spacing.visualInsetX,
                visualInsetY = doc.spacing.visualInsetY,
            ),
        )
    }

    /**
     * 布局动作种 → 强类型动作。无 Hime 等价物的种（跨布局页切换、日文假名、
     * 模式循环）记 issue 后落空操作，不编造目标。
     */
    fun mapAction(action: LayoutActionDoc, issues: MutableList<SkinIssue>): SkinAction? {
        return when (action.type) {
            "code", "literal" -> {
                val v = action.value
                if (v.isNullOrEmpty()) {
                    issues += skinReadIssue("action_missing_value", "动作 ${action.type} 缺少 value")
                    null
                } else {
                    SkinAction.Text(v)
                }
            }
            "space" -> SkinAction.Command(WhitelistAction.SPACE)
            "backspace" -> SkinAction.Command(WhitelistAction.DELETE)
            "enter" -> SkinAction.Command(WhitelistAction.ENTER)
            "globe" -> SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)
            "shift" -> SkinAction.Command(WhitelistAction.MOMENTARY_SHIFT)
            "clearInput" -> SkinAction.Command(WhitelistAction.CLEAR)
            "cursorLeft" -> SkinAction.SendKeyEvent(21)
            "pageSwitch" -> when (action.value) {
                "letters" -> SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "Qwerty")
                "numeric" -> SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "Number")
                "symbols" -> SkinAction.Command(WhitelistAction.SWITCH_LAYOUT, "Symbol")
                else -> {
                    issues += skinReadIssue("unknown_page_target", "未知翻页目标：${action.value}")
                    null
                }
            }
            "languageSwitch" -> SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)
            "modeSwitch", "layoutPageSwitch", "symbolLock", "kana", "kanaModifier" -> {
                issues += skinReadIssue("action_unsupported", "动作 ${action.type} 一期不支持，已落空操作")
                SkinAction.Command(WhitelistAction.NONE)
            }
            else -> {
                issues += skinReadIssue("unknown_action", "未知动作种：${action.type}")
                null
            }
        }
    }
}
