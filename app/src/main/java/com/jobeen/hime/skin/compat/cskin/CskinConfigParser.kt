// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat.cskin

import java.io.StringReader
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.inspector.TagInspector

/**
 * 外部皮肤（Cskin）`config.yaml` 与布局页 YAML 解析器（M1）。
 *
 * 使用 SnakeYAML `SafeConstructor`（限制别名数量、嵌套深度与文档体积），
 * 只构造惰性 Map/List/Scalar，不执行任何脚本或自定义类型。
 * 同时兼容 Schema v1（`notification`）与 v2（`states` / `when`）。
 */
object CskinConfigParser {

    private const val MAX_BYTES = 2 * 1024 * 1024
    private const val MAX_DEPTH = 64
    private const val MAX_ALIASES = 200
    const val MAX_LAYOUT_NODES = 8192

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

    private fun loadRoot(text: String?): Map<String, Any?>? {
        if (text.isNullOrBlank() || text.toByteArray(Charsets.UTF_8).size > MAX_BYTES) return null
        return runCatching {
            newYaml().load<Any>(StringReader(text)) as? Map<String, Any?>
        }.getOrNull()
    }

    // ---- config.yaml ------------------------------------------------

    fun parseConfig(yamlText: String?): CskinSkinConfig {
        val root = loadRoot(yamlText) ?: return CskinSkinConfig()
        val schemaVersion = (root["schemaVersion"] as? Number)?.toInt()
            ?: root["schemaVersion"]?.toString()?.trim()?.toIntOrNull()
            ?: 1
        val name = root["name"]?.toString().orEmpty()
        val author = root["author"]?.toString().orEmpty()
        val reserved = setOf("schemaVersion", "name", "author", "fontFace", "keySound")
        val keyboards = linkedMapOf<String, CskinDeviceRoutes>()
        for ((key, value) in root) {
            if (key in reserved) continue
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
        return CskinSkinConfig(
            schemaVersion = schemaVersion,
            name = name,
            author = author,
            fontFace = parseFontFaces(root["fontFace"]),
            keySound = parseKeySound(root["keySound"]),
            keyboards = keyboards,
        )
    }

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

    /** Unicode 区间：`"0x4E00-0x9FFF"` / `"4E00-9FFF"` / `[start, end]`。 */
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

    // ---- 布局文档 ----------------------------------------------------

    @Suppress("UNCHECKED_CAST")
    fun parseLayoutDocument(yamlText: String?, schemaVersion: Int): CskinLayoutDocument {
        val root = loadRoot(yamlText) ?: return CskinLayoutDocument()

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

        return CskinLayoutDocument(
            preeditHeight = parseLength(root["preeditHeight"]) ?: 24f,
            toolbarHeight = parseLength(root["toolbarHeight"]) ?: 44f,
            keyboardHeight = parseLength(root["keyboardHeight"]) ?: 216f,
            floatTargetScaleX = scaleNum ?: (scaleMap?.get("x") as? Number)?.toFloat() ?: 1f,
            floatTargetScaleY = scaleNum ?: (scaleMap?.get("y") as? Number)?.toFloat() ?: 1f,
            floatKeyboardAlpha = (root["floatKeyboardAlpha"] as? Number)?.toFloat() ?: 0.95f,
            floatKeyboardLocked = root["floatKeyboardLockedState"] as? Boolean ?: false,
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

    /** 长度声明：数字（pt）、`"216pt"`、`"23.7vh"`（按 216pt 基准折算）。 */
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
        // S5 总量预算：全树共享计数（此前每层 take(512)，深度 32
        // 下总量无界）；真实布局远小于此，畸形展开到顶即截断。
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

    /**
     * 解析单个按键定义（供转换器复用同一套 v1/v2 归一逻辑）。
     */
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

    /** horizontalSymbols*DataSource 顶层列表 → 工具栏条目（有界）。 */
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
        return CskinStyleDef(
            name = name,
            type = type,
            normalColor = parseCskinColor(m["normalColor"]),
            highlightColor = parseCskinColor(m["highlightColor"]),
            normalLowerEdgeColor = parseCskinColor(m["normalLowerEdgeColor"]),
            highlightLowerEdgeColor = parseCskinColor(m["highlightLowerEdgeColor"]),
            borderColor = parseCskinColor(m["normalBorderColor"]),
            borderSize = (m["borderSize"] as? Number)?.toFloat() ?: 0f,
            cornerRadius = (m["cornerRadius"] as? Number)?.toFloat() ?: 0f,
            insets = parseInsets(m["insets"] as? Map<*, *>),
            text = m["text"]?.toString(),
            fontSize = (m["fontSize"] as? Number)?.toFloat() ?: 18f,
            fontWeight = m["fontWeight"]?.toString(),
            centerX = (center?.get("x") as? Number)?.toFloat() ?: 0.5f,
            // YAML 1.1 把未引号 y 解析为布尔 true 键，兼容两种写法。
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
