// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat.cskin

import java.io.StringReader
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.inspector.TagInspector

/**
 * Clean Cskin YAML parser (Layer 1: Import & Parse).
 *
 * Uses SnakeYAML `SafeConstructor` with strict volume, nesting-depth, alias,
 * and tag restrictions. Parses both Schema v1 (`notification`) and v2
 * (`states` / `when`), plus `blur`, `shadow`, `alpha`, `lowerEdgeHeight`,
 * `continuousCorners`, and `candidateContextMenu`.
 *
 * Never delegates or falls back to any legacy pack converter.
 */
object CskinConfigParser {

    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_DEPTH = 64
    private const val MAX_ALIASES = 200
    const val MAX_LAYOUT_NODES = 8192

    private val RESERVED_CONFIG_KEYS = setOf(
        "schemaVersion",
        "name",
        "author",
        "fontFace",
        "keySound",
        "blur",
        "shadow",
        "alpha",
        "candidateContextMenu",
    )

    private fun newYaml(): Yaml {
        val options = LoaderOptions().apply {
            maxAliasesForCollections = MAX_ALIASES
            isAllowDuplicateKeys = true
            allowRecursiveKeys = false
            nestingDepthLimit = MAX_DEPTH
            codePointLimit = MAX_BYTES
            tagInspector = TagInspector { false }
        }
        return Yaml(SafeConstructor(options))
    }

    private fun loadRootChecked(text: String?): CskinParseResult<Map<String, Any?>> {
        if (text.isNullOrBlank()) return CskinParseResult.Failure(CskinParseError.EmptyInput)
        val byteCount = text.toByteArray(Charsets.UTF_8).size
        if (byteCount > MAX_BYTES) {
            return CskinParseResult.Failure(CskinParseError.SizeLimitExceeded(byteCount, MAX_BYTES))
        }
        return try {
            val loaded = newYaml().load<Any>(StringReader(text))
            @Suppress("UNCHECKED_CAST")
            val map = loaded as? Map<String, Any?>
                ?: return CskinParseResult.Failure(
                    CskinParseError.InvalidRoot("Top-level YAML node must be a mapping"),
                )
            CskinParseResult.Success(map)
        } catch (t: Throwable) {
            CskinParseResult.Failure(
                CskinParseError.YamlSyntaxError(t.message ?: t.javaClass.simpleName),
            )
        }
    }

    private fun loadRoot(text: String?): Map<String, Any?>? =
        (loadRootChecked(text) as? CskinParseResult.Success)?.value

    // ---- config.yaml ------------------------------------------------

    fun parseConfigChecked(yamlText: String?): CskinParseResult<CskinSkinConfig> {
        val rootResult = loadRootChecked(yamlText)
        if (rootResult is CskinParseResult.Failure) return rootResult
        val root = (rootResult as CskinParseResult.Success).value
        val warnings = mutableListOf<String>()

        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt()
            ?: root["schemaVersion"]?.toString()?.trim()?.toIntOrNull()
            ?: 1
        val name = root["name"]?.toString().orEmpty()
        val author = root["author"]?.toString().orEmpty()
        val keyboards = linkedMapOf<String, CskinDeviceRoutes>()
        for ((key, value) in root) {
            if (key in RESERVED_CONFIG_KEYS) continue
            val devMap = value as? Map<*, *> ?: continue
            @Suppress("UNCHECKED_CAST")
            val phone = (devMap["phone"] ?: devMap["iPhone"]) as? Map<String, Any?>
            @Suppress("UNCHECKED_CAST")
            val pad = (devMap["pad"] ?: devMap["iPad"]) as? Map<String, Any?>
            keyboards[key] = CskinDeviceRoutes(
                phone = phone?.toOrientationRoutes(),
                pad = pad?.toOrientationRoutes(),
            )
        }
        val config = CskinSkinConfig(
            schemaVersion = schemaVersion,
            name = name,
            author = author,
            fontFace = parseFontFaces(root["fontFace"]),
            keySound = parseKeySound(root["keySound"]),
            blur = parseBlurConfig(root["blur"]),
            shadow = parseShadowConfig(root["shadow"]),
            alpha = parseAlpha(root["alpha"], defaultValue = 1f),
            candidateContextMenu = parseCandidateContextMenu(root["candidateContextMenu"], warnings),
            keyboards = keyboards,
        )
        return CskinParseResult.Success(config, warnings)
    }

    fun parseConfig(yamlText: String?): CskinSkinConfig =
        (parseConfigChecked(yamlText) as? CskinParseResult.Success)?.value ?: CskinSkinConfig()

    private fun Map<String, Any?>.toOrientationRoutes() = CskinOrientationRoutes(
        portrait = this["portrait"]?.toString(),
        landscape = this["landscape"]?.toString(),
        floating = this["floating"]?.toString(),
    )

    private fun parseFontFaces(raw: Any?): List<CskinFontFace> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val url = m["url"]?.toString()?.takeIf { it.isNotBlank() }
            val name = m["name"]?.toString()?.takeIf { it.isNotBlank() }
            if (url == null && name == null) return@mapNotNull null
            CskinFontFace(url = url, name = name, ranges = parseRanges(m["ranges"]))
        }
    }

    private fun parseRanges(raw: Any?): List<IntRange> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { item ->
            when (item) {
                is Map<*, *> -> {
                    val start = (item["start"] ?: item["from"])?.toString()?.let(::parseCodePoint)
                    val end = (item["end"] ?: item["to"])?.toString()?.let(::parseCodePoint)
                    if (start != null && end != null && start <= end) start..end else null
                }
                else -> {
                    val text = item?.toString()?.trim() ?: return@mapNotNull null
                    val parts = text.split("-", "..").map { it.trim() }
                    if (parts.size != 2) return@mapNotNull null
                    val start = parseCodePoint(parts[0]) ?: return@mapNotNull null
                    val end = parseCodePoint(parts[1]) ?: return@mapNotNull null
                    if (start <= end) start..end else null
                }
            }
        }
    }

    private fun parseCodePoint(raw: String): Int? {
        val s = raw.trim().removePrefix("U+").removePrefix("u+").removePrefix("0x").removePrefix("0X")
        return s.toIntOrNull(16)
    }

    private fun parseKeySound(raw: Any?): CskinKeySoundConfig? {
        val m = raw as? Map<*, *> ?: return null
        val actions = ArrayList<Pair<Map<String, Any?>, String>>()
        val rawActions = m["actions"] as? List<*> ?: emptyList<Any?>()
        for (item in rawActions) {
            @Suppress("UNCHECKED_CAST")
            val map = item as? Map<String, Any?> ?: continue
            val sound = (map["sound"] ?: map["file"] ?: map["url"] ?: map["name"])
                ?.toString() ?: continue
            actions += map to sound
        }
        return CskinKeySoundConfig(
            input = m["input"]?.toString(),
            delete = m["delete"]?.toString(),
            system = m["system"]?.toString(),
            actions = actions,
        )
    }

    // ---- layout document ---------------------------------------------

    @Suppress("UNCHECKED_CAST")
    fun parseLayoutDocumentChecked(
        yamlText: String?,
        schemaVersion: Int,
    ): CskinParseResult<CskinLayoutDocument> {
        val rootResult = loadRootChecked(yamlText)
        if (rootResult is CskinParseResult.Failure) return rootResult
        val root = (rootResult as CskinParseResult.Success).value
        val warnings = mutableListOf<String>()

        val styles = linkedMapOf<String, CskinStyleDef>()
        val notifications = linkedMapOf<String, Map<String, Any?>>()
        val stackSizes = linkedMapOf<String, CskinSize>()

        for ((k, v) in root) {
            val map = v as? Map<String, Any?> ?: continue
            when {
                map.containsKey("buttonStyleType") -> styles[k] = parseStyle(k, map)
                map.containsKey("notificationType") -> notifications[k] = map
                isStackSize(map) -> stackSizes[k] = parseSize(map["size"])
            }
        }

        val buttons = linkedMapOf<String, CskinButtonDef>()
        for ((k, v) in root) {
            val map = v as? Map<String, Any?> ?: continue
            if (!isButton(map)) continue
            buttons[k] = parseButton(k, map, notifications, schemaVersion)
        }

        val scaleMap = root["floatTargetScale"] as? Map<String, Any?>
        val scaleNum = (root["floatTargetScale"] as? Number)?.toFloat()
        val kbStyleMap = root["keyboardStyle"] as? Map<String, Any?>
        val toolbarStyleMap = root["toolbarStyle"] as? Map<String, Any?>
        val panelStyleMap = root["panelStyle"] as? Map<String, Any?>

        val doc = CskinLayoutDocument(
            preeditHeight = parseLength(root["preeditHeight"]) ?: 24f,
            toolbarHeight = parseLength(root["toolbarHeight"]) ?: 44f,
            keyboardHeight = parseLength(root["keyboardHeight"]) ?: 216f,
            floatTargetScaleX = scaleNum ?: (scaleMap?.get("x") as? Number)?.toFloat() ?: 1f,
            floatTargetScaleY = scaleNum ?: (scaleMap?.get("y") as? Number)?.toFloat() ?: 1f,
            floatKeyboardAlpha = parseAlpha(root["floatKeyboardAlpha"], defaultValue = 0.95f),
            floatKeyboardLocked = root["floatKeyboardLockedState"] as? Boolean ?: false,
            alpha = parseAlpha(root["alpha"], defaultValue = 1f),
            blur = parseBlurConfig(root["blur"]),
            shadow = parseShadowConfig(root["shadow"]),
            backgroundStyleName = kbStyleMap?.get("backgroundStyle")?.toString()
                ?: root["backgroundStyle"]?.toString(),
            toolbarBackgroundStyleName = toolbarStyleMap?.get("backgroundStyle")?.toString()
                ?: root["toolbarBackgroundStyle"]?.toString(),
            panelBackgroundStyleName = panelStyleMap?.get("backgroundStyle")?.toString()
                ?: root["panelBackgroundStyle"]?.toString(),
            candidateContextMenu = parseCandidateContextMenu(root["candidateContextMenu"], warnings),
            keyboardLayout = parseLayoutTree(root["keyboardLayout"]),
            toolbarLayout = parseLayoutTree(root["toolbarLayout"]),
            horizontalCandidatesLayout = parseLayoutTree(root["horizontalCandidatesLayout"]),
            verticalCandidatesLayout = parseLayoutTree(root["verticalCandidatesLayout"]),
            buttons = buttons,
            styles = styles,
            stackSizes = stackSizes,
            notifications = notifications,
            toolbarEntries = parseToolbarEntries(root),
            topLevelKeyCount = root.size,
        )
        return CskinParseResult.Success(doc, warnings)
    }

    fun parseLayoutDocument(yamlText: String?, schemaVersion: Int): CskinLayoutDocument =
        (parseLayoutDocumentChecked(yamlText, schemaVersion) as? CskinParseResult.Success)?.value
            ?: CskinLayoutDocument()

    private fun parseBlurConfig(raw: Any?): CskinBlurConfig? {
        return when (raw) {
            is Boolean -> CskinBlurConfig(enabled = raw, radius = if (raw) 18f else 0f).sanitized()
            is Number -> {
                val r = raw.toFloat()
                CskinBlurConfig(enabled = r > 0f, radius = r).sanitized()
            }
            is Map<*, *> -> {
                val enabled = (raw["enabled"] as? Boolean) ?: true
                val radius = (raw["radius"] as? Number)?.toFloat() ?: 0f
                val strength = (raw["strength"] as? Number)?.toFloat() ?: 0f
                val tintColor = parseCskinColor(raw["tintColor"] ?: raw["color"])
                val tintAlpha = parseAlpha(raw["tintAlpha"] ?: raw["alpha"], defaultValue = 0.72f)
                val preferPublicWindow = raw["preferPublicWindow"] as? Boolean ?: false
                CskinBlurConfig(
                    enabled = enabled && (radius > 0f || strength > 0f || enabled),
                    radius = if (radius > 0f || strength > 0f) radius else if (enabled) 18f else 0f,
                    strength = strength,
                    tintColor = tintColor,
                    tintAlpha = tintAlpha,
                    preferPublicWindow = preferPublicWindow,
                ).sanitized()
            }
            else -> null
        }
    }

    private fun parseShadowConfig(raw: Any?): CskinShadowConfig? {
        return when (raw) {
            is Boolean -> CskinShadowConfig(enabled = raw).sanitized()
            is Number -> {
                val r = raw.toFloat()
                CskinShadowConfig(enabled = r > 0f, radius = r).sanitized()
            }
            is Map<*, *> -> {
                val enabled = (raw["enabled"] as? Boolean) ?: true
                CskinShadowConfig(
                    enabled = enabled,
                    color = parseCskinColor(raw["color"] ?: raw["shadowColor"]),
                    radius = (raw["radius"] ?: raw["blur"] ?: raw["shadowRadius"])
                        ?.let { (it as? Number)?.toFloat() } ?: 2f,
                    offsetX = (raw["offsetX"] ?: raw["x"] ?: raw["shadowOffsetX"])
                        ?.let { (it as? Number)?.toFloat() } ?: 0f,
                    offsetY = (raw["offsetY"] ?: raw["y"] ?: raw[true] ?: raw["shadowOffsetY"])
                        ?.let { (it as? Number)?.toFloat() } ?: 1f,
                    spread = (raw["spread"] as? Number)?.toFloat() ?: 0f,
                ).sanitized()
            }
            else -> null
        }
    }

    private fun parseAlpha(raw: Any?, defaultValue: Float): Float {
        val value = when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.trim().removeSuffix("%").toFloatOrNull()?.let {
                if (raw.trim().endsWith("%")) it / 100f else it
            }
            else -> null
        } ?: return defaultValue
        return if (value > 1f && value <= 100f) {
            (value / 100f).coerceIn(0f, 1f)
        } else {
            value.coerceIn(0f, 1f)
        }
    }

    private fun parseCandidateContextMenu(
        raw: Any?,
        warnings: MutableList<String>,
    ): List<CskinCandidateMenuEntry> {
        val list = raw as? List<*> ?: return emptyList()
        val out = ArrayList<CskinCandidateMenuEntry>(list.size.coerceAtMost(16))
        for (item in list.take(16)) {
            when (item) {
                is String -> {
                    val trimmed = item.trim()
                    if (trimmed.isNotEmpty()) {
                        out += CskinCandidateMenuEntry(
                            id = trimmed,
                            title = trimmed,
                            action = inferMenuAction(trimmed),
                        )
                    }
                }
                is Map<*, *> -> {
                    val title = (item["title"] ?: item["label"] ?: item["name"])?.toString()?.trim()
                    if (title.isNullOrEmpty()) {
                        warnings += "Skipped candidateContextMenu entry with missing title"
                        continue
                    }
                    val action = (item["action"] ?: item["command"])?.toString()?.trim()
                        ?: inferMenuAction(title)
                    val id = item["id"]?.toString()?.trim().orEmpty().ifEmpty { action }
                    out += CskinCandidateMenuEntry(id = id, title = title, action = action)
                }
            }
        }
        return out
    }

    private fun inferMenuAction(label: String): String {
        val lower = label.lowercase()
        return when {
            lower.contains("copy") || label.contains("复制") -> "copy"
            lower.contains("forget") || lower.contains("delete") ||
                label.contains("遗忘") || label.contains("删") -> "forget"
            else -> "select"
        }
    }

    private fun isStackSize(map: Map<String, Any?>): Boolean =
        map.containsKey("size") && map.keys.all { it == "size" }

    private fun isButton(map: Map<String, Any?>): Boolean {
        if (map.containsKey("buttonStyleType") || map.containsKey("notificationType")) return false
        if (isStackSize(map)) return false
        return map.containsKey("action") || map.containsKey("backgroundStyle") ||
            map.containsKey("foregroundStyle") || map.containsKey("type") ||
            map.containsKey("states") || map.containsKey("swipeUpAction") ||
            map.containsKey("swipeDownAction") || map.containsKey("hintSymbolsStyle") ||
            map.containsKey("uppercased") || map.containsKey("capsLocked") ||
            map.containsKey("preediting") || map.containsKey("repeatAction") ||
            map.containsKey("notification")
    }

    private fun parseLength(raw: Any?): Float? = when (raw) {
        is Number -> raw.toFloat()
        is String -> {
            val s = raw.trim()
            when {
                s.endsWith("vh") -> s.removeSuffix("vh").trim().toFloatOrNull()
                    ?.let { it / 23.7f * 216f }
                s.endsWith("pt") -> s.removeSuffix("pt").trim().toFloatOrNull()
                else -> s.toFloatOrNull()
            }
        }
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    fun parseLayoutTree(
        raw: Any?,
        depth: Int = 0,
        budget: IntArray = intArrayOf(MAX_LAYOUT_NODES),
    ): List<CskinLayoutNode> {
        if (depth > 32 || budget[0] <= 0) return emptyList()
        val list = (raw as? List<*>)?.take(512) ?: return emptyList()
        return list.mapNotNull { item ->
            if (budget[0] <= 0) return@mapNotNull null
            budget[0]--
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            when {
                m.containsKey("HStack") -> {
                    val body = m["HStack"] as? Map<String, Any?> ?: emptyMap()
                    CskinLayoutNode.HStack(
                        styleName = body["style"]?.toString(),
                        subviews = parseLayoutTree(body["subviews"], depth + 1, budget),
                    )
                }
                m.containsKey("VStack") -> {
                    val body = m["VStack"] as? Map<String, Any?> ?: emptyMap()
                    CskinLayoutNode.VStack(
                        styleName = body["style"]?.toString(),
                        subviews = parseLayoutTree(body["subviews"], depth + 1, budget),
                    )
                }
                m.containsKey("Cell") -> {
                    val cell = m["Cell"]
                    val name = when (cell) {
                        is Map<*, *> -> (cell["name"] ?: cell["button"])?.toString()
                        else -> cell?.toString()
                    }
                    name?.let { CskinLayoutNode.Cell(it) }
                }
                else -> null
            }
        }
    }

    fun parseButton(
        name: String,
        m: Map<String, Any?>,
        notifications: Map<String, Map<String, Any?>>,
        schemaVersion: Int,
    ): CskinButtonDef {
        val v2States = (m["states"] as? List<*>).orEmpty()
            .mapNotNull { (it as? Map<*, *>)?.let(::toStringMap) }
            .map(::parseStateRule)
        val v1States = ArrayList<CskinStateRule>()
        if (schemaVersion < 2) {
            when (val notif = m["notification"]) {
                is List<*> -> for (item in notif) {
                    when (item) {
                        is Map<*, *> -> toStringMap(item).let { inline ->
                            val type = inline["notificationType"]?.toString()
                            if (type != null) {
                                convertNotificationToState(inline)?.let { v1States += it }
                            }
                        }
                        else -> item?.toString()?.let { n ->
                            notifications[n]?.let(::convertNotificationToState)?.let { v1States += it }
                        }
                    }
                }
                is Map<*, *> -> convertNotificationToState(toStringMap(notif))?.let { v1States += it }
                is String -> notifications[notif]?.let(::convertNotificationToState)?.let { v1States += it }
            }
        }
        val splitMap = m["split"] as? Map<*, *>
        val base = parseOverride(m)
        return CskinButtonDef(
            name = name,
            size = parseSize(m["size"]),
            bounds = (m["bounds"] as? Map<*, *>)?.let { parseBounds(toStringMap(it)) },
            base = base,
            uppercased = (m["uppercased"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
            capsLocked = (m["capsLocked"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
            preediting = (m["preediting"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
            split = splitMap?.let { parseOverride(toStringMap(it)) },
            splitSize = splitMap?.get("size")?.let(::parseSize),
            states = v1States + v2States,
            animations = stringList(m["animation"]),
            hintStyle = base.hintStyle,
            hintSymbolsStyle = base.hintSymbolsStyle,
            swipeUpForegroundStyle = m["swipeUpForegroundStyle"]?.toString(),
            swipeDownForegroundStyle = m["swipeDownForegroundStyle"]?.toString(),
            type = m["type"]?.toString(),
            dataSource = m["dataSource"]?.toString(),
            maxColumns = (m["maxColumns"] as? Number)?.toInt()?.takeIf { it in 1..16 },
        )
    }

    private fun parseToolbarEntries(root: Map<String, Any?>): List<CskinToolbarEntry> {
        val out = ArrayList<CskinToolbarEntry>()
        for ((key, value) in root) {
            if (!key.contains("DataSource")) continue
            val list = value as? List<*> ?: continue
            for (item in list.take(32)) {
                val m = item as? Map<*, *> ?: continue
                out += CskinToolbarEntry(
                    label = m["label"]?.toString().orEmpty(),
                    action = m["action"],
                    styleName = m["styleName"]?.toString(),
                )
            }
        }
        return out
    }

    private fun toStringMap(m: Map<*, *>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(m.size)
        for ((k, v) in m) out[k.toString()] = v
        return out
    }

    private fun convertNotificationToState(n: Map<String, Any?>): CskinStateRule? {
        val type = n["notificationType"]?.toString() ?: return null
        val cond = when (type) {
            "preeditChanged" -> CskinWhenCondition(preediting = true)
            "returnKeyType" -> {
                val types = numberSet(n["returnKeyType"])
                CskinWhenCondition(returnKeyTypes = types.takeIf { it.isNotEmpty() })
            }
            "rime" -> if (n["rimeNotificationType"] == "schemaChanged") {
                CskinWhenCondition()
            } else {
                null
            }
            "symbolicKeyboardLockedState" -> CskinWhenCondition(symbolicKeyboardLocked = true)
            else -> null
        } ?: return null
        return CskinStateRule(whenCondition = cond, overrideData = parseOverride(n))
    }

    private fun parseStateRule(m: Map<String, Any?>): CskinStateRule {
        val w = toStringMap((m["when"] as? Map<*, *>) ?: emptyMap<String, Any?>())
        val rimeOpt = w["rimeOption"]
        val (optName, optVal) = when (rimeOpt) {
            is String -> rimeOpt to (w["rimeOptionValue"] as? Boolean
                ?: w["value"] as? Boolean ?: true)
            is Map<*, *> -> (rimeOpt["name"] ?: rimeOpt["option"])?.toString() to
                (rimeOpt["value"] as? Boolean ?: true)
            else -> null to true
        }
        val skinState = w["skinState"]
        val (stateKey, stateValues) = when (skinState) {
            is String -> skinState to stringList(w["skinStateValue"]).toSet()
            is Map<*, *> -> skinState["key"]?.toString() to
                stringList(skinState["values"] ?: skinState["value"]).toSet()
            else -> null to emptySet()
        }
        val cond = CskinWhenCondition(
            rimeOptionName = optName,
            rimeOptionValue = optVal,
            rimeSchemas = stringList(w["rimeSchema"]).takeIf { it.isNotEmpty() }?.toSet(),
            returnKeyTypes = numberSet(w["returnKeyType"]).takeIf { it.isNotEmpty() },
            returnKeyEnabled = w["returnKeyEnabled"] as? Boolean,
            hasText = w["hasText"] as? Boolean,
            preediting = w["preediting"] as? Boolean,
            skinStateKey = stateKey,
            skinStateValues = stateValues.takeIf { it.isNotEmpty() },
            symbolicKeyboardLocked = w["symbolicKeyboardLocked"] as? Boolean,
        )
        return CskinStateRule(
            whenCondition = cond,
            overrideData = parseOverride(m),
            uppercased = (m["uppercased"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
            capsLocked = (m["capsLocked"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
            preediting = (m["preediting"] as? Map<*, *>)?.let { parseOverride(toStringMap(it)) },
        )
    }

    private fun parseOverride(m: Map<String, Any?>): CskinButtonOverride {
        val fgPresent = m.containsKey("foregroundStyle")
        val fgVal = m["foregroundStyle"]
        return CskinButtonOverride(
            backgroundStyle = m["backgroundStyle"]?.toString(),
            foregroundStyles = if (fgPresent && fgVal != null) stringList(fgVal) else null,
            clearForeground = fgPresent && fgVal == null,
            action = m["action"],
            repeatAction = m["repeatAction"],
            swipeUpAction = m["swipeUpAction"],
            swipeDownAction = m["swipeDownAction"],
            clearSwipeUp = m.containsKey("swipeUpAction") && m["swipeUpAction"] == null,
            clearSwipeDown = m.containsKey("swipeDownAction") && m["swipeDownAction"] == null,
            hintStyle = m["hintStyle"]?.toString(),
            clearHintStyle = m.containsKey("hintStyle") && m["hintStyle"] == null,
            hintSymbolsStyle = m["hintSymbolsStyle"]?.toString(),
            clearHintSymbolsStyle = m.containsKey("hintSymbolsStyle") &&
                m["hintSymbolsStyle"] == null,
            disabled = m["disabled"] as? Boolean,
            zPosition = (m["zPosition"] as? Number)?.toFloat(),
            pressedZPosition = (m["pressedZPosition"] as? Number)?.toFloat(),
        )
    }

    private fun parseStyle(name: String, m: Map<String, Any?>): CskinStyleDef {
        val type = when (m["buttonStyleType"]?.toString()) {
            "text" -> CskinStyleType.TEXT
            "systemImage" -> CskinStyleType.SYSTEM_IMAGE
            "assetImage" -> CskinStyleType.ASSET_IMAGE
            "fileImage" -> CskinStyleType.FILE_IMAGE
            else -> CskinStyleType.GEOMETRY
        }
        val center = m["center"] as? Map<*, *>
        val sysImg = m["systemImageName"]
        val (androidImg, iosImg) = when (sysImg) {
            is Map<*, *> -> sysImg["android"]?.toString() to sysImg["ios"]?.toString()
            is String -> null to sysImg
            else -> null to null
        }
        val shadowRaw = m["shadow"] ?: run {
            val sc = m["shadowColor"]
            val sr = m["shadowRadius"]
            val sx = m["shadowOffsetX"]
            val sy = m["shadowOffsetY"]
            if (sc != null || sr != null || sx != null || sy != null) {
                mapOf(
                    "enabled" to true,
                    "color" to sc,
                    "radius" to sr,
                    "offsetX" to sx,
                    "offsetY" to sy,
                )
            } else {
                null
            }
        }
        return CskinStyleDef(
            name = name,
            type = type,
            normalColor = parseCskinColor(m["normalColor"]),
            highlightColor = parseCskinColor(m["highlightColor"]),
            normalLowerEdgeColor = parseCskinColor(m["normalLowerEdgeColor"]),
            highlightLowerEdgeColor = parseCskinColor(m["highlightLowerEdgeColor"]),
            lowerEdgeHeight = (m["lowerEdgeHeight"] as? Number)?.toFloat()?.coerceIn(0f, 8f) ?: 1.5f,
            borderColor = parseCskinColor(m["normalBorderColor"] ?: m["borderColor"]),
            borderSize = (m["borderSize"] as? Number)?.toFloat()?.coerceIn(0f, 8f) ?: 0f,
            cornerRadius = (m["cornerRadius"] as? Number)?.toFloat()?.coerceIn(0f, 32f) ?: 0f,
            continuousCorners = (m["continuousCorners"] as? Boolean) ?: true,
            alpha = parseAlpha(m["alpha"], defaultValue = 1f),
            blur = parseBlurConfig(m["blur"]),
            shadow = parseShadowConfig(shadowRaw),
            insets = parseInsets(m["insets"] as? Map<*, *>),
            text = m["text"]?.toString(),
            fontSize = (m["fontSize"] as? Number)?.toFloat() ?: 18f,
            fontWeight = m["fontWeight"]?.toString(),
            centerX = (center?.get("x") as? Number)?.toFloat() ?: 0.5f,
            centerY = ((center?.get("y") ?: center?.get(true)) as? Number)
                ?.toFloat() ?: 0.5f,
            androidSystemImage = androidImg,
            iosSystemImage = iosImg,
            assetImageName = m["assetImageName"]?.toString(),
            normalImageRef = imageRef(m["normalImage"]),
            highlightImageRef = imageRef(m["highlightImage"]),
        )
    }

    private fun imageRef(raw: Any?): String? = when (raw) {
        is Map<*, *> -> {
            val file = raw["file"]?.toString()
            val image = raw["image"]?.toString()
            when {
                file != null && image != null -> "$file#$image"
                else -> image ?: file
            }
        }
        else -> raw?.toString()
    }

    private fun parseSize(raw: Any?): CskinSize {
        val m = raw as? Map<*, *> ?: return CskinSize()
        return CskinSize(
            width = parseDim(m["width"]),
            height = parseDim(m["height"]),
        )
    }

    private fun parseDim(raw: Any?): CskinDimension = when (raw) {
        is Number -> CskinDimension.Fixed(raw.toFloat())
        is Map<*, *> -> (raw["percentage"] as? Number)?.toFloat()
            ?.let { CskinDimension.Fraction(it) } ?: CskinDimension.Auto
        is String -> {
            val s = raw.trim()
            when {
                s.contains("/") -> {
                    val parts = s.split("/")
                    val n = parts.getOrNull(0)?.trim()?.toFloatOrNull()
                    val d = parts.getOrNull(1)?.trim()?.toFloatOrNull()
                    if (n != null && d != null && d != 0f) {
                        CskinDimension.Fraction(n / d)
                    } else {
                        CskinDimension.Auto
                    }
                }
                s.endsWith("%") -> s.removeSuffix("%").trim().toFloatOrNull()
                    ?.let { CskinDimension.Fraction(it / 100f) } ?: CskinDimension.Auto
                else -> s.toFloatOrNull()?.let { CskinDimension.Fixed(it) }
                    ?: CskinDimension.Auto
            }
        }
        else -> CskinDimension.Auto
    }

    private fun parseBounds(m: Map<String, Any?>): CskinBounds {
        val align = when (m["alignment"]?.toString()) {
            "leftTop" -> CskinAlignment.LEFT_TOP
            "centerTop" -> CskinAlignment.CENTER_TOP
            "rightTop" -> CskinAlignment.RIGHT_TOP
            "left" -> CskinAlignment.LEFT
            "right" -> CskinAlignment.RIGHT
            "leftBottom" -> CskinAlignment.LEFT_BOTTOM
            "centerBottom" -> CskinAlignment.CENTER_BOTTOM
            "rightBottom" -> CskinAlignment.RIGHT_BOTTOM
            else -> CskinAlignment.CENTER
        }
        return CskinBounds(
            width = parseDim(m["width"]).let {
                if (it is CskinDimension.Auto) CskinDimension.Fraction(1f) else it
            },
            height = parseDim(m["height"]).let {
                if (it is CskinDimension.Auto) CskinDimension.Fraction(1f) else it
            },
            alignment = align,
        )
    }

    private fun parseInsets(m: Map<*, *>?): CskinInsets = if (m == null) {
        CskinInsets()
    } else {
        CskinInsets(
            top = (m["top"] as? Number)?.toFloat() ?: 0f,
            left = (m["left"] as? Number)?.toFloat() ?: 0f,
            bottom = (m["bottom"] as? Number)?.toFloat() ?: 0f,
            right = (m["right"] as? Number)?.toFloat() ?: 0f,
        )
    }

    private fun stringList(raw: Any?): List<String> = when (raw) {
        is String -> listOf(raw)
        is List<*> -> raw.mapNotNull { it?.toString() }
        else -> emptyList()
    }

    private fun numberSet(raw: Any?): Set<Int> = when (raw) {
        is Number -> setOf(raw.toInt())
        is String -> setOfNotNull(raw.trim().toIntOrNull())
        is List<*> -> raw.mapNotNull { (it as? Number)?.toInt() ?: it?.toString()?.trim()?.toIntOrNull() }
            .toSet()
        else -> emptySet()
    }
}
