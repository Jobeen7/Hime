// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.ImageContentMode
import com.jobeen.hime.skin.model.CskinSkinLayer
import com.jobeen.hime.skin.model.SkinFontFace
import com.jobeen.hime.skin.model.SkinFaceCondition
import com.jobeen.hime.skin.model.SkinStyle.KeyFaceVariant
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinPage
import kotlinx.serialization.json.*
import kotlin.math.ceil
import kotlin.math.floor

private typealias Nodes = Map<String, LayoutImport.YamlNode>

/** Converts source appearance at import time, retaining atlas frames instead of icon data URIs. */
internal class ExternalKeyboardSkinBuilder(
    private val read: (String) -> ByteArray?,
    private val issue: (String) -> Unit,
    private val fontFaces: List<SkinFontFace> = emptyList(),
) {
    val assets = linkedMapOf<String, ByteArray>()
    private val spriteTables = linkedMapOf<String, JsonElement>()

    private fun LayoutImport.YamlNode?.map(): Nodes =
        (this as? LayoutImport.MapNode)?.entries?.toMap().orEmpty()
    private fun LayoutImport.YamlNode?.list(): List<LayoutImport.YamlNode> =
        (this as? LayoutImport.ListNode)?.items.orEmpty()
    private fun LayoutImport.YamlNode?.text(): String? = (this as? LayoutImport.Scalar)?.text
    private fun LayoutImport.YamlNode?.number(): Double? =
        text()?.removeSuffix("pt")?.toDoubleOrNull()?.takeIf { it.isFinite() }
    private fun color(node: LayoutImport.YamlNode?): String? =
        ExternalSkinPackConverter.parseColor(node.text())?.let { "#%08X".format(it) }

    fun page(model: LayoutModel, light: Nodes, dark: Nodes?): KeyboardSkinPage {
        val refs = model.rows.flatten().associate { it.stableId to it.stableId }
        fun sourceKeys(doc: Nodes): Map<String, Nodes> = doc.entries.associate { (name, value) ->
            name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "key" } to value.map()
        }
        val lightKeys = sourceKeys(light)
        val darkKeys = dark?.let(::sourceKeys)
        val lightStyle = style(light, "light", refs.keys, lightKeys)
        val darkStyle = dark?.let { style(it, "dark", refs.keys, darkKeys.orEmpty()) }
        val styled = model.copy(rows = model.rows.map { row -> row.map { key ->
            key.copy(
                styleRef = key.stableId,
                // Decorative artwork is below the content. Keep the action icon;
                // the source format does not mark these layers as replacements.
                iconSlot = key.iconSlot,
            )
        } })
        val used = (lightStyle.keyStyles.values + darkStyle?.keyStyles.orEmpty().values)
            .flatMap { face -> listOfNotNull(face.normalImage, face.pressedImage) +
                face.layers.flatMap { listOfNotNull(it.normalImage, it.highlightImage) } +
                face.conditionalVariants.flatMap { variant ->
                    listOfNotNull(variant.normalImage, variant.pressedImage) +
                        variant.layers.flatMap { listOfNotNull(it.normalImage, it.highlightImage) }
                } }
            .map { it.file }.toSet()
        return KeyboardSkinPage(
            Json.parseToJsonElement(LayoutModelJson.encode(styled)) as JsonObject,
            lightStyle, darkStyle, JsonObject(spriteTables.filterKeys { it in used }),
        )
    }

    private fun style(doc: Nodes, mode: String, keys: Set<String>, sourceKeys: Map<String, Nodes>): SkinStyle {
        val docFamily = fontFamily(doc, null)
        val faces = keys.associateWith { id ->
            val button = sourceKeys[id].orEmpty()
            val backgroundStyles = styleNodes(doc, button["backgroundStyle"])
            val bg = backgroundStyles.firstOrNull().orEmpty()
            val foregrounds = styleNodes(doc, button["foregroundStyle"])
            val layeredBackgrounds = if (backgroundStyles.size > 1 ||
                bg["buttonStyleType"].text() == "geometry"
            ) {
                backgroundStyles.mapIndexedNotNull { index, source ->
                    layer(source, mode, "background")?.let { converted ->
                        if (source["zPosition"].number() == null) converted.copy(z = index.toDouble())
                        else converted
                    }
                }
            } else emptyList()
            val main = foregrounds.filter { it["buttonStyleType"].text() == "text" }
                .maxByOrNull { it["fontSize"].number() ?: 0.0 }
            val secondary = foregrounds.filter { it !== main && it["buttonStyleType"].text() == "text" }
                .minByOrNull { it["fontSize"].number() ?: 99.0 }
            val values = linkedMapOf<String, String>()
            fun put(role: String, node: LayoutImport.YamlNode?) { color(node)?.let { values[role] = it } }
            val transparentLayeredFace = layeredBackgrounds.isNotEmpty()
            if (transparentLayeredFace) {
                values["face"] = "#00000000"
                values["pressed"] = "#00000000"
                values["border"] = "#00000000"
                values["pressedBorder"] = "#00000000"
                values["lowerEdge"] = "#00000000"
                values["pressedLowerEdge"] = "#00000000"
            } else {
                put("face", bg["normalColor"])
                put("pressed", bg["highlightColor"])
            }
            put("text", main?.get("normalColor"))
            put("pressedText", main?.get("highlightColor"))
            put("altText", secondary?.get("normalColor"))
            if (!transparentLayeredFace) {
                put("border", bg["normalBorderColor"])
                put("pressedBorder", bg["highlightBorderColor"])
                put("lowerEdge", bg["normalLowerEdgeColor"])
                put("pressedLowerEdge", bg["highlightLowerEdgeColor"])
            }
            fun number(name: String, value: Double?) { value?.let { values[name] = it.toString() } }
            number("textSize", main?.get("fontSize").number())
            number("altTextSize", secondary?.get("fontSize").number())
            fontFamily(main.orEmpty(), docFamily)?.let { values["fontFamily"] = it }
            fontFamily(secondary.orEmpty(), docFamily)?.let { values["altFontFamily"] = it }
            main?.get("fontWeight").text()?.let { parseFontWeight(it)?.let { w -> values["fontWeight"] = w.toString() } }
            secondary?.get("fontWeight").text()?.let { parseFontWeight(it)?.let { w -> values["altFontWeight"] = w.toString() } }
            number("radius", bg["cornerRadius"].number())
            number("borderWidth", bg["borderSize"].number())
            val bounds = button["bounds"].map()
            fun fraction(node: LayoutImport.YamlNode?): Double? {
                val raw = node.text()?.trim() ?: return null
                val parts = raw.split('/')
                val value = if (parts.size == 2) {
                    val numerator = parts[0].toDoubleOrNull()
                    val denominator = parts[1].toDoubleOrNull()
                    if (numerator == null || denominator == null || denominator == 0.0) null
                    else numerator / denominator
                } else raw.toDoubleOrNull()
                return value?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0)
            }
            fraction(bounds["width"])?.let { values["visibleWidthFraction"] = it.toString() }
            fraction(bounds["height"])?.let { values["visibleHeightFraction"] = it.toString() }
            bounds["alignment"].text()?.lowercase()?.takeIf {
                it in setOf("left", "center", "right", "top", "bottom")
            }?.let { values["visibleAlignment"] = it }
            bounds["verticalAlignment"].text()?.lowercase()?.takeIf {
                it in setOf("top", "center", "bottom")
            }?.let { values["visibleVerticalAlignment"] = it }
            number("biasX", main?.get("center").map()["x"].number())
            number("biasY", main?.get("center").map()["y"].number())
            // Press/release scale is stored with the face so it survives a process restart.
            val animation = names(button["animation"]).map { doc[it].map() }.firstOrNull {
                it["animationType"].text() == "scale" ||
                    it["animationType"].text() == "transform" && it["endScale"].number() != null &&
                    it["target"].text().isNullOrBlank()
            }
            if (animation != null) {
                number("animationScale", animation["scale"].number() ?: animation["endScale"].number())
                number("pressDuration", animation["pressDuration"].number() ?: animation["duration"].number())
                number("releaseDuration", animation["releaseDuration"].number())
                number("animationEndX", animation["endPosition"].map()["x"].number())
                number("animationEndY", animation["endPosition"].map()["y"].number())
                number("animationEndAlpha", animation["endOpacity"].number())
                animation["target"].text()?.takeIf { it.isNotBlank() }?.let { values["animationTarget"] = it }
            }
            for (animName in names(button["animation"])) {
                val anim = doc[animName].map()
                when (anim["animationType"].text()) {
                    "cartoon" -> {
                        val frames = anim["images"].list().mapNotNull { image(it, mode)?.file }
                        if (frames.isNotEmpty()) {
                            values["cartoonImages"] = frames.take(32).joinToString(",")
                            number("cartoonFps", anim["fps"].number())
                            number("cartoonTargetScale", anim["targetScale"].number())
                        }
                    }
                    "physics" -> {
                        val frames = anim["images"].list().mapNotNull { image(it, mode)?.file }
                        if (frames.isNotEmpty()) {
                            values["physicsImages"] = frames.take(32).joinToString(",")
                            number("physicsDuration", anim["duration"].number())
                            number("physicsStartX", anim["startPosition"].map()["x"].number())
                            number("physicsStartY", anim["startPosition"].map()["y"].number())
                            number("physicsEndX", anim["endPosition"].map()["x"].number())
                            number("physicsEndY", anim["endPosition"].map()["y"].number())
                            values["physicsOpacity"] = (anim["useOpacity"].text() == "true").toString()
                            values["physicsRotation"] = (anim["useRotation"].text() == "true").toString()
                        }
                    }
                }
            }
            val layers = layeredBackgrounds + foregrounds.mapIndexedNotNull { index, source ->
                // The primary and secondary text are rendered by Hime labels; retain extra
                // text as layers so source glyph decorations and their fonts are not lost.
                if (source["buttonStyleType"].text() !in setOf("fileImage", "geometry", "text") ||
                    source === main || source === secondary) return@mapIndexedNotNull null
                layer(source, mode, "foreground")?.let { converted ->
                    if (source["zPosition"].number() == null) converted.copy(z = index.toDouble())
                    else converted
                }
            }
            if (main == null && foregrounds.any { it["buttonStyleType"].text() == "fileImage" }) {
                values["hidePrimaryText"] = "true"
            }
            val singleImageFace = backgroundStyles.size == 1 && bg["buttonStyleType"].text() == "fileImage"
            val normalFaceImage = if (singleImageFace) image(bg["normalImage"], mode) else null
            val pressedFaceImage = if (singleImageFace) image(bg["highlightImage"], mode) else null
            SkinStyle.KeyFaceStyle(
                values = values,
                // A single background image keeps Hime's existing point-nine
                // renderer. Stacked image/geometry surfaces stay ordered layers.
                normalImage = normalFaceImage,
                pressedImage = pressedFaceImage,
                normalImageContentMode = normalFaceImage?.let {
                    ImageContentMode.byJsonName(bg["contentMode"].text()) ?: ImageContentMode.SCALE_TO_FILL
                },
                pressedImageContentMode = pressedFaceImage?.let {
                    ImageContentMode.byJsonName(bg["contentMode"].text()) ?: ImageContentMode.SCALE_TO_FILL
                },
                layers = layers,
                conditionalVariants = conditionalVariants(doc, mode, button, backgroundStyles, foregrounds),
            )
        }
        val keyboardStyle = doc["keyboardStyle"].map()
        val decorations = names(keyboardStyle["decorations"]).mapNotNull { name ->
            doc[name].map().takeIf { it.isNotEmpty() }?.let { layer(it, mode, "foreground") }
        }
        return SkinStyle(
            keyStyles = faces,
            typography = SkinStyle.Typography(family = docFamily),
            externalPanel = ExternalSkinPanels.parse(doc, issue),
            decorations = decorations,
        )
    }

    private fun fontFamily(style: Nodes, docFamily: String?): String? =
        (style["fontFamily"].text() ?: style["fontName"].text() ?:
            docFamily)?.trim()?.takeIf { it.isNotBlank() }
            ?: fontFaces.firstOrNull()?.name

    private fun parseFontWeight(raw: String): Int? = raw.toIntOrNull()?.takeIf { it in 100..900 }
        ?: when (raw.trim().lowercase()) {
            "thin", "ultralight" -> 200
            "light" -> 300
            "regular", "normal" -> 400
            "medium" -> 500
            "semibold", "demibold" -> 600
            "bold" -> 700
            "extrabold", "ultrabold" -> 800
            "black", "heavy" -> 900
            else -> null
        }

    private data class ConditionalBranch(val condition: SkinFaceCondition, val names: List<String>)

    private fun conditionalBranches(node: LayoutImport.YamlNode?): List<ConditionalBranch> {
        val items = when (node) {
            is LayoutImport.ListNode -> node.items
            is LayoutImport.MapNode -> listOf(node)
            else -> emptyList()
        }
        return items.mapNotNull { item ->
            val map = item.map()
            val key = map["conditionKey"].text()?.trim() ?: return@mapNotNull null
            val value = map["conditionValue"]
            val styleNode = map["styleName"] ?: return@mapNotNull null
            val names = names(styleNode)
            when {
                key == "\$returnKeyType" -> {
                    val values = when (value) {
                        is LayoutImport.ListNode -> value.items.mapNotNull { it.text()?.toIntOrNull() }
                        else -> listOfNotNull(value.text()?.toIntOrNull())
                    }.mapNotNull(::returnKeyName).toSet()
                    ConditionalBranch(SkinFaceCondition(returnKeyTypes = values), names)
                }
                key.startsWith("rime\$") -> {
                    val option = key.removePrefix("rime\$").trim().takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val enabled = value.text()?.lowercase()?.let { it == "true" || it == "1" } ?: true
                    ConditionalBranch(SkinFaceCondition(option, enabled), names)
                }
                else -> null
            }
        }.filter { it.condition.returnKeyTypes.isNotEmpty() || it.condition.option != null }
    }

    private fun returnKeyName(value: Int): String? = when (value) {
        0 -> "ENTER"
        1 -> "GO"
        2, 6, 8 -> "SEARCH"
        3 -> "JOIN"
        4 -> "NEXT"
        5 -> "ROUTE"
        7 -> "SEND"
        9 -> "DONE"
        10 -> "CALL"
        11 -> "CONTINUE"
        else -> null
    }

    /** Retain source condition branches as complete image/color/layer faces. */
    private fun conditionalVariants(
        doc: Nodes, mode: String, button: Nodes, baseBackgrounds: List<Nodes>,
        baseForegrounds: List<Nodes>,
    ): List<KeyFaceVariant> {
        val bgNode = button["backgroundStyle"]
        val fgNode = button["foregroundStyle"]
        val stateBranches = button["states"].list().mapNotNull { item ->
            val map = item.map()
            val whenMap = map["when"].map()
            val key = whenMap["skinState"].text()?.trim()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val values = when (val v = whenMap["value"]) {
                is LayoutImport.ListNode -> v.items.mapNotNull { it.text() }.toSet()
                else -> setOfNotNull(v.text())
            }
            val bgNames = names(map["backgroundStyle"])
            val fgNames = names(map["foregroundStyle"])
            if (bgNames.isEmpty() && fgNames.isEmpty()) null
            else Triple(SkinFaceCondition(skinStateKey = key, skinStateValues = values), bgNames, fgNames)
        }
        val bgBranches = conditionalBranches(bgNode) +
            stateBranches.filter { it.second.isNotEmpty() }.map { ConditionalBranch(it.first, it.second) }
        val fgBranches = conditionalBranches(fgNode) +
            stateBranches.filter { it.third.isNotEmpty() }.map { ConditionalBranch(it.first, it.third) }
        val branches = bgBranches + fgBranches
        if (branches.isEmpty()) return emptyList()
        val optionNames = branches.mapNotNull { it.condition.option }.distinct()
        if (optionNames.size > 1) {
            issue("同一按键含多个条件选项，保留默认面：${optionNames.joinToString()}")
            return emptyList()
        }
        val option = optionNames.singleOrNull()
        val hasReturnType = branches.any { it.condition.returnKeyTypes.isNotEmpty() }
        val returnTypes = if (hasReturnType) (0..11).mapNotNull(::returnKeyName) + "PREVIOUS"
            else listOf<String?>(null)
        val optionValues = if (option != null) listOf(false, true) else listOf<Boolean?>(null)
        val skinConditions = branches.mapNotNull { it.condition.skinStateKey?.let { k -> k to it.condition.skinStateValues } }
            .distinct()
        val skinStateMaps: List<Map<String, String>> = if (skinConditions.isEmpty()) listOf(emptyMap())
            else skinConditions.flatMap { (key, values) ->
                (values.ifEmpty { setOf("true") }).map { mapOf(key to it) }
            }.distinct()
        val states = optionValues.flatMap { enabled -> returnTypes.flatMap { returnType ->
            skinStateMaps.map { skinStates ->
                val state = com.jobeen.hime.skin.runtime.InputStateSnapshot(
                    asciiMode = option == "ascii_mode" && enabled == true,
                    options = if (option != null && enabled == true) setOf(option) else emptySet(),
                    returnKeyType = returnType,
                    skinStates = skinStates,
                )
                Triple(enabled, returnType, state)
            }
        } }
        return states.mapNotNull { (enabled, returnType, state) ->
            val bgBranch = bgBranches.lastOrNull { it.condition.matches(state) }
            val fgBranch = fgBranches.lastOrNull { it.condition.matches(state) }
            if (bgBranch == null && fgBranch == null) return@mapNotNull null
            val backgrounds = bgBranch?.names?.mapNotNull { doc[it].map() } ?: baseBackgrounds
            val foregrounds = fgBranch?.names?.mapNotNull { doc[it].map() } ?: baseForegrounds
            val bg = backgrounds.firstOrNull().orEmpty()
            val text = foregrounds.filter { it["buttonStyleType"].text() == "text" }
                .maxByOrNull { it["fontSize"].number() ?: 0.0 }
            val values = linkedMapOf<String, String>()
            fun put(role: String, value: String?) {
                ExternalSkinPackConverter.parseColor(value)?.let { values[role] = "#%08X".format(it) }
            }
            val transparentLayeredFace = backgrounds.isEmpty() || backgrounds.size > 1 ||
                bg["buttonStyleType"].text() == "geometry"
            if (transparentLayeredFace) {
                values["face"] = "#00000000"
                values["pressed"] = "#00000000"
                values["border"] = "#00000000"
                values["pressedBorder"] = "#00000000"
                values["lowerEdge"] = "#00000000"
                values["pressedLowerEdge"] = "#00000000"
                values["borderWidth"] = "0"
            } else {
                put("face", bg["normalColor"].text())
                put("pressed", bg["highlightColor"].text())
                put("border", bg["normalBorderColor"].text())
                put("pressedBorder", bg["highlightBorderColor"].text())
                put("lowerEdge", bg["normalLowerEdgeColor"].text())
                put("pressedLowerEdge", bg["highlightLowerEdgeColor"].text())
                bg["borderSize"].number()?.let { values["borderWidth"] = it.toString() }
            }
            bg["cornerRadius"].number()?.let { values["radius"] = it.toString() }
            put("text", text?.get("normalColor").text()); put("pressedText", text?.get("highlightColor").text())
            text?.get("fontSize").number()?.let { values["textSize"] = it.toString() }
            fontFamily(text.orEmpty(), fontFaces.firstOrNull()?.name)?.let { values["fontFamily"] = it }
            text?.get("fontWeight").text()?.let { parseFontWeight(it)?.let { w -> values["fontWeight"] = w.toString() } }
            if (fgBranch != null) {
                // State changes may replace or clear the caption, not just its color.
                val caption = text?.get("text").text().orEmpty()
                if (!caption.startsWith('$')) values["label"] = caption
                values["secondaryLabel"] = ""
            }
            val normal = bg.takeIf { it["buttonStyleType"].text() == "fileImage" }?.let { image(it["normalImage"], mode) }
            val pressed = bg.takeIf { it["buttonStyleType"].text() == "fileImage" }?.let { image(it["highlightImage"], mode) }
            val bgLayers = if (backgrounds.size > 1 || bg["buttonStyleType"].text() == "geometry") {
                backgrounds.mapIndexedNotNull { index, source ->
                    layer(source, mode, "background")?.let { converted ->
                        if (source["zPosition"].number() == null) converted.copy(z = index.toDouble()) else converted
                    }
                }
            } else emptyList()
            val layers = bgLayers + foregrounds.filter {
                it["buttonStyleType"].text() in setOf("fileImage", "geometry", "text") && it !== text
            }
                    .mapNotNull { layer(it, mode, "foreground") }
            if ((fgBranch != null && foregrounds.isEmpty()) ||
                (text == null && foregrounds.any { it["buttonStyleType"].text() == "fileImage" })) {
                values["hidePrimaryText"] = "true"
            } else {
                values["hidePrimaryText"] = "false"
            }
            KeyFaceVariant(
                condition = SkinFaceCondition(
                    option = option,
                    optionValue = enabled,
                    returnKeyTypes = returnType?.let(::setOf).orEmpty(),
                    skinStateKey = state.skinStates.keys.singleOrNull(),
                    skinStateValues = state.skinStates.values.toSet(),
                ), values = values,
                normalImage = normal, pressedImage = pressed, layers = layers,
                normalImageContentMode = normal?.let { ImageContentMode.byJsonName(bg["contentMode"].text()) },
                pressedImageContentMode = pressed?.let { ImageContentMode.byJsonName(bg["contentMode"].text()) },
                overridesBackground = bgBranch != null,
                overridesForeground = fgBranch != null,
            )
        }
    }

    private fun names(node: LayoutImport.YamlNode?): List<String> = when (node) {
        is LayoutImport.Scalar -> listOfNotNull(node.text.takeIf { it.isNotBlank() })
        is LayoutImport.ListNode -> node.items.flatMap(::names)
        is LayoutImport.MapNode -> {
            val entries = node.entries.toMap()
            if ("conditionKey" in entries) {
                val key = entries["conditionKey"].text().orEmpty()
                val value = entries["conditionValue"]
                val raw = when (value) {
                    is LayoutImport.ListNode -> value.items.mapNotNull { it.text()?.toIntOrNull() }
                    else -> listOfNotNull(value.text()?.toIntOrNull())
                }
                val default = when {
                    key == "\$returnKeyType" -> 0 in raw
                    else -> value.text()?.trim()?.lowercase() in setOf("false", "0")
                }
                if (default) names(entries["styleName"])
                else {
                    issue("条件皮肤变体保留并在运行时判定：$key=${value.text().orEmpty()}")
                    emptyList()
                }
            } else {
            // Runtime input state is not available at import. Preserve the
            // declared default branch and keep all explicitly stacked refs in it.
            val default = entries["default"]
            if (default != null) names(default)
            else listOf("styles", "layers", "style", "value")
                .firstNotNullOfOrNull { entries[it]?.let(::names) }.orEmpty()
            }
        }
        else -> emptyList()
    }

    private fun styleNodes(doc: Nodes, node: LayoutImport.YamlNode?): List<Nodes> {
        val selector = node.map()
        if ("default" in selector && selector.size > 1) {
            issue("条件样式保留 default 分支；运行时状态分支未导入")
        }
        return names(node).distinct().mapNotNull { name ->
            val style = doc[name].map()
            if (style.isEmpty()) issue("样式引用缺失：$name")
            style.takeIf { it.isNotEmpty() }
        }
    }

    private fun layer(style: Nodes, mode: String, phase: String): CskinSkinLayer? {
        val type = style["buttonStyleType"].text()
        val normal = if (type == "fileImage") image(style["normalImage"], mode) else null
        val highlight = if (type == "fileImage") image(style["highlightImage"], mode) else null
        if (type == "fileImage" && normal == null) return null
        val center = style["center"].map()
        val offset = style["offset"].map()
        val insets = style["insets"].map()
        val shadowOffset = style["shadowOffset"].map()
        val start = style["colorStartPoint"].map()
        val end = style["colorEndPoint"].map()
        return CskinSkinLayer(
            type = when (type) { "fileImage" -> "image"; "text" -> "text"; else -> "geometry" },
            phase = phase,
            text = if (type == "text") style["text"].text() else null,
            fontSize = style["fontSize"].number(),
            fontFamily = fontFamily(style, null),
            fontWeight = style["fontWeight"].text()?.let(::parseFontWeight),
            normalColor = color(style["normalColor"]), highlightColor = color(style["highlightColor"]),
            normalImage = normal, highlightImage = highlight,
            contentMode = ImageContentMode.byJsonName(style["contentMode"].text()),
            cornerRadius = style["cornerRadius"].number()?.coerceIn(0.0, 100.0) ?: 0.0,
            borderWidth = style["borderSize"].number()?.coerceIn(0.0, 8.0) ?: 0.0,
            borderColor = color(style["normalBorderColor"]),
            highlightBorderColor = color(style["highlightBorderColor"]),
            lowerEdgeColor = color(style["normalLowerEdgeColor"]),
            highlightLowerEdgeColor = color(style["highlightLowerEdgeColor"]),
            shadowColor = color(style["shadowColor"]),
            shadowRadius = style["shadowRadius"].number()?.coerceIn(0.0, 25.0) ?: 0.0,
            shadowOffsetX = shadowOffset["x"].number()?.coerceIn(-32.0, 32.0) ?: 0.0,
            shadowOffsetY = shadowOffset["y"].number()?.coerceIn(-32.0, 32.0) ?: 0.0,
            insetLeft = insets["left"].number() ?: 0.0, insetRight = insets["right"].number() ?: 0.0,
            insetTop = insets["top"].number() ?: 0.0, insetBottom = insets["bottom"].number() ?: 0.0,
            biasX = center["x"].number() ?: 0.5, biasY = center["y"].number() ?: 0.5,
            offsetX = offset["x"].number() ?: 0.0, offsetY = offset["y"].number() ?: 0.0,
            width = style["size"].map()["width"].number(), height = style["size"].map()["height"].number(),
            z = style["zPosition"].number() ?: 0.0,
            pressedZ = style["pressedZPosition"].number(),
            gradientColors = style["normalColor"].list().mapNotNull(::color),
            highlightGradientColors = style["highlightColor"].list().mapNotNull(::color),
            gradientStops = style["colorLocation"].list().mapNotNull { it.number() },
            gradientKind = style["gradientType"].text() ?: style["colorType"].text() ?: "linear",
            gradientStartX = start["x"].number() ?: 0.0, gradientStartY = start["y"].number() ?: 0.0,
            gradientEndX = end["x"].number() ?: 1.0, gradientEndY = end["y"].number() ?: 1.0,
        )
    }

    private fun image(node: LayoutImport.YamlNode?, mode: String): SkinImageRef? {
        val source = node.map()["file"].text() ?: node.text() ?: return null
        if (source.contains("..") || source.startsWith('/') || source.contains('\\') || source.contains(':')) return null
        val file = source.removeSuffix(".png")
        val path = listOf("$mode/resources/$file.png", "resources/$file.png").firstOrNull { read(it) != null }
            ?: run { issue("图片资源缺失：$mode/$file"); return null }
        val bytes = read(path) ?: return null
        val id = "resources/$mode/${DigestUtil.sha256Hex(path.toByteArray()).take(20)}.png"
        if (!KeyboardSkinDocument.isValidImage(id, bytes)) {
            issue("图片资源格式或尺寸不支持：$mode/$file")
            return null
        }
        if (id !in assets && (assets.size >= KeyboardSkinDocument.MAX_ASSETS ||
                assets.values.sumOf { it.size.toLong() } + bytes.size > KeyboardSkinDocument.MAX_TOTAL_ASSET_BYTES)) {
            issue("皮肤图片总量超限：$mode/$file")
            return null
        }
        assets[id] = bytes
        if (id !in spriteTables) {
            val yaml = read(path.removeSuffix(".png") + ".yaml")?.toString(Charsets.UTF_8)
            val table = yaml?.let { ExternalSkinYaml.parseTree(it) }.map()
            val frames = table.mapNotNull { (name, value) -> frame(value.map())?.let { name to it } }.toMap()
            if (frames.isNotEmpty()) spriteTables[id] = JsonObject(frames)
        }
        val frame = node.map()["image"].text() ?: "default"
        if (frame != "default" && (spriteTables[id] as? JsonObject)?.get(frame) == null) {
            issue("图片子图未定义：$mode/$file/$frame")
            return null
        }
        return SkinImageRef(id, frame)
    }

    /** Decimal source bounds become an enclosing pixel rectangle, without dropping the frame. */
    private fun frame(value: Nodes): JsonObject? {
        val rect = value["rect"].map()
        val x = rect["x"].number() ?: return null
        val y = rect["y"].number() ?: return null
        val width = rect["width"].number() ?: return null
        val height = rect["height"].number() ?: return null
        if (x < 0 || y < 0 || width <= 0 || height <= 0 || x + width > 16384 || y + height > 16384) return null
        return buildJsonObject {
            putJsonObject("rect") {
                put("x", floor(x).toInt()); put("y", floor(y).toInt())
                put("width", (ceil(x + width) - floor(x)).toInt())
                put("height", (ceil(y + height) - floor(y)).toInt())
            }
            putJsonObject("insets") {
                val edges = value["insets"].map()
                for (edge in listOf("left", "right", "top", "bottom")) {
                    put(edge, (edges[edge].number() ?: 0.0).coerceIn(0.0, 8192.0).toInt())
                }
            }
        }
    }
}
