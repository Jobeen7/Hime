// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.runtime

import android.content.Context
import android.content.res.Configuration
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.data.App
import com.jobeen.hime.data.merge.MergeWiring
import com.jobeen.hime.data.keyboard.theme.KeyboardColors
import com.jobeen.hime.input.keyboard.impl.NumberKeyboard
import com.jobeen.hime.input.keyboard.key.KeyDef
import com.jobeen.hime.skin.editor.KeyAnimationApplier
import com.jobeen.hime.skin.editor.KeyFaceImageResolver
import com.jobeen.hime.skin.editor.KeyPatchApplier
import com.jobeen.hime.skin.layout.LayoutKeyDefBuilder
import com.jobeen.hime.skin.library.SkinLibraryPrefs
import com.jobeen.hime.skin.model.KeyboardTypes
import com.jobeen.hime.skin.model.KeyGradient
import com.jobeen.hime.skin.model.KeyGradientPoint
import com.jobeen.hime.skin.model.SkinImageRef
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.parseSkinHexColor
import com.jobeen.hime.skin.model.resolveSchemaNameVariable
import com.jobeen.hime.skin.model.parseSpriteMaps
import com.jobeen.hime.skin.pack.KeyboardSkinDocument
import com.jobeen.hime.skin.pack.KeyboardSkinStore
import com.jobeen.hime.skin.pack.ThemePackStore
import com.jobeen.hime.skin.pack.ThemePack
import java.io.File
import java.util.IdentityHashMap
import java.util.Locale

/** Named keyboard pages share Hime's existing layout, gesture and image renderer. */
object KeyboardSkinRuntime {
    private const val PAGE_PREFIX = "custom:skinpage."
    private val EXACT_KEY_ID = Regex("key_[a-z0-9_]{1,80}")
    private val LETTER_KEY_ID = Regex("(key_[a-z]|t9_key_[2-9]|t1[4578]_key_[0-9]{1,2})")

    /** A colour-only pack has no layout binding, so it cannot use [active]. */
    fun applyThemePackStyles(
        context: Context,
        rows: List<List<KeyDef>>,
        colors: KeyboardColors.ColorScheme,
        layoutName: String?,
    ): List<List<KeyDef>> = runCatching {
        val family = SkinLibraryPrefs.getActivePackFamily(context) ?: return rows
        if (!ThemePackStore.isLoaded()) ThemePackStore.load(context)
        val pack = ThemePackStore.families().firstOrNull { it.familyId == family }
            ?.packFor(SkinColorMode.isDark(context)) ?: return rows
        applyThemePackSurfaces(
            rows, pack,
            applyGradient = layoutName != NumberKeyboard.NAME &&
                colors.keyBackground == pack.color("keyBackgroundColor"),
        )
    }.getOrDefault(rows)

    /** Fallback only: explicit page/editor faces keep precedence, and source defs stay immutable. */
    internal fun applyThemePackStyles(rows: List<List<KeyDef>>, pack: ThemePack): List<List<KeyDef>> {
        return applyThemePackSurfaces(rows, pack, applyGradient = true)
    }

    private fun applyThemePackSurfaces(
        rows: List<List<KeyDef>>,
        pack: ThemePack,
        applyGradient: Boolean,
    ): List<List<KeyDef>> {
        // Role/ID-selected key art is independent of theme layout binding.
        var result = applyKeySurfaces(rows, pack.keySurfaces)
        val ramp = pack.keyBackgroundGradient.takeIf { applyGradient } ?: return result
        val stops = ramp.colors.map { parseSkinHexColor(it) ?: return result }
        if (stops.size !in 2..4) return result
        val (start, end) = when (ramp.direction) {
            "horizontal" -> KeyGradientPoint(0f, .5f) to KeyGradientPoint(1f, .5f)
            "vertical" -> KeyGradientPoint(.5f, 0f) to KeyGradientPoint(.5f, 1f)
            "diagonal" -> KeyGradientPoint(0f, 0f) to KeyGradientPoint(1f, 1f)
            else -> return result
        }
        val gradient = KeyGradient(stops, startPoint = start, endPoint = end)
        result = result.map { row ->
            row.map { def ->
                val face = def.appearance
                if ((face.variant != KeyDef.Appearance.Variant.Normal && face.variant != KeyDef.Appearance.Variant.AltForeground) ||
                    face.skinFaceColor != null || face.skinGradient != null ||
                    face.skinImageAssetId != null || face.skinFaceSpriteRef != null || !face.skinCskinLayers.isNullOrEmpty()
                ) def else {
                    val copy = KeyPatchApplier.copyAppearance(face).apply { skinGradient = gradient }
                    KeyDef(copy, def.behaviors, def.popups, def.id).also { it.copyDefVarsFrom(def) }
                }
            }
        }
        return result
    }

    /** Apply imported global/key-kind normal and pressed artwork to ordinary Hime key faces. */
    internal fun applyKeySurfaces(
        rows: List<List<KeyDef>>,
        surfaces: Map<String, com.jobeen.hime.skin.pack.ThemePackKeySurface>,
    ): List<List<KeyDef>> {
        if (surfaces.isEmpty()) return rows
        var changed = false
        val result = rows.map { row ->
            row.map { def ->
                val face = def.appearance
                // SkinSnapshot/KeyDef explicit styling wins as one complete face.
                if (face.skinFaceColor != null || face.skinGradient != null ||
                    face.skinImageAssetId != null || face.skinFaceSpriteRef != null ||
                    !face.skinCskinLayers.isNullOrEmpty()
                ) return@map def
                val id = def.id.orEmpty().lowercase(Locale.ROOT)
                val exact = id.takeIf { EXACT_KEY_ID.matches(it) }
                    ?.let { surfaces["id:$it"] }
                val specific = when {
                    id == "space" || id.endsWith("_space") -> "space"
                    id == "enter" || id == "return" || id.endsWith("_enter") || id.endsWith("_return") -> "enter"
                    id == "delete" || id == "backspace" || id.endsWith("_delete") || id.endsWith("_backspace") -> "backspace"
                    else -> null
                }
                val isLetterKey = id.matches(LETTER_KEY_ID)
                val kind = when {
                    face.variant == KeyDef.Appearance.Variant.Accent -> "action"
                    face.variant == KeyDef.Appearance.Variant.Alternative -> "function"
                    isLetterKey && (face.variant == KeyDef.Appearance.Variant.Normal ||
                        face.variant == KeyDef.Appearance.Variant.AltForeground) -> "letter"
                    else -> null
                }
                val surface = exact ?: specific?.let { surfaces[it] } ?:
                    kind?.let { surfaces[it] } ?: surfaces["key"] ?: return@map def
                val normal = surface.normal?.takeIf { face.skinImageAssetId == null }
                val pressed = surface.pressed?.takeIf { face.skinPressedImageAssetId == null }
                if (normal == null && pressed == null) return@map def
                changed = true
                val copy = KeyPatchApplier.copyAppearance(face).apply {
                    normal?.let { skinImageAssetId = it }
                    pressed?.let { skinPressedImageAssetId = it }
                }
                KeyDef(copy, def.behaviors, def.popups, def.id).also { it.copyDefVarsFrom(def) }
            }
        }
        return if (changed) result else rows
    }

    data class ActiveSkin(
        val skinId: String,
        val name: String,
        val boundLayoutId: String,
        val document: KeyboardSkinDocument,
        val dark: Boolean,
        val landscape: Boolean = false,
        val device: String = "phone",
        val floating: Boolean = false,
    )

    private data class SnapshotKey(
        val root: String, val skinId: String, val boundLayoutId: String,
        val pageId: String, val dark: Boolean,
    )
    private data class CachedSnapshot(val document: KeyboardSkinDocument, val value: SkinSnapshot)
    private val snapshots = object : LinkedHashMap<SnapshotKey, CachedSnapshot>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SnapshotKey, CachedSnapshot>?): Boolean =
            size > 96
    }
    private val hashes = IdentityHashMap<KeyboardSkinDocument, String>()

    @Volatile private var cachedActive: ActiveSkin? = null
    @Volatile private var cachedActiveKey: String? = null

    fun active(context: Context): ActiveSkin? = runCatching {
        val familyId = SkinLibraryPrefs.getActivePackFamily(context) ?: return null
        if (!ThemePackStore.isLoaded()) ThemePackStore.load(context)
        val dark = SkinColorMode.isDark(context)
        val pack = ThemePackStore.families().firstOrNull { it.familyId == familyId }
            ?.packFor(dark) ?: return null
        val bound = pack.binding.layoutId?.removePrefix(LayoutTypeRouting.PREFIX)
            ?.takeIf { it.isNotBlank() } ?: return null
        val config = context.resources.configuration
        val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val device = if (config.smallestScreenWidthDp >= 600) "tablet" else "phone"
        // Q3：按 (family,dark,landscape,device,skinId,bound) 缓存，
        // 避免每次同步 stat/读盘解码；invalidate 清缓存。
        val floating = MergeWiring.isFloatingOn(context)
        val cacheKey = "$familyId|$dark|$landscape|$device|$floating|${pack.skinId}|$bound|${KeyboardSkinStore.generation}"
        cachedActive?.takeIf { cachedActiveKey == cacheKey }?.let { return it }
        val document = KeyboardSkinStore.load(App.skinLibraryDir, pack.skinId) ?: return null
        ActiveSkin(
            pack.skinId, pack.name, bound, document, dark, landscape, device, floating,
        ).also {
            cachedActive = it
            cachedActiveKey = cacheKey
        }
    }.getOrNull()

    /** Null means no page is declared, so callers keep their existing built-in fallback. */
    fun resolveType(type: String, @Suppress("UNUSED_PARAMETER") schemaDefault: String): String? =
        runCatching { active(appContext)?.let { resolveType(it, type) } }.getOrNull()

    internal fun resolveType(active: ActiveSkin, type: String): String? {
        val pageId = pageForType(active.document, type, active.landscape, active.device, active.floating) ?: return null
        return nameForPage(active, pageId, type)
    }

    /** Avoid resolvePage's default-page fallback for undeclared tool/number pages. */
    internal fun pageForType(
        document: KeyboardSkinDocument,
        type: String,
        landscape: Boolean = false,
        device: String = "phone",
        floating: Boolean = false,
    ): String? {
        val aliases = when (type) {
            KeyboardTypes.NUMERIC -> listOf(KeyboardTypes.NUMERIC, KeyboardTypes.NUMBER_PAD)
            KeyboardTypes.NUMBER_PAD -> listOf(KeyboardTypes.NUMBER_PAD, KeyboardTypes.NUMERIC)
            else -> listOf(type)
        }
        val orientation = if (landscape) "landscape" else "portrait"
        for (alias in aliases) {
            val candidates = (if (floating) listOf(
                "$device:floating:$alias", "phone:floating:$alias",
            ) else emptyList()) + listOf(
                "$device:$orientation:$alias", "phone:$orientation:$alias",
                "$device:portrait:$alias", "phone:portrait:$alias",
            )
            for (route in candidates) {
                document.routes[route]?.takeIf { it in document.pages }?.let { return it }
            }
            if (alias in document.pages) return alias
        }
        return document.defaultPage.takeIf { type == KeyboardTypes.PINYIN && it in document.pages }
    }

    internal fun nameForPage(active: ActiveSkin, pageId: String, type: String? = null): String =
        if (pageId == active.document.defaultPage && (type == null || type == KeyboardTypes.PINYIN)) {
            LayoutTypeRouting.nameFor(active.boundLayoutId)
        } else {
            // One source page may serve numeric and symbolic routes. Keep the request's
            // semantic type in its runtime name so resume/memory reconciliation does not
            // reinterpret a shared symbolic page as a number keyboard.
            "$PAGE_PREFIX${active.skinId}." + (type?.let { "$it:" } ?: "") + pageId
        }

    private fun namedPage(active: ActiveSkin, name: String): Pair<String, String?>? {
        val prefix = "$PAGE_PREFIX${active.skinId}."
        val payload = name.takeIf { it.startsWith(prefix) }?.removePrefix(prefix) ?: return null
        // Accept previously constructed names without a type prefix.
        if (payload in active.document.pages) return payload to null
        val type = payload.substringBefore(':')
        if (!Regex("[A-Za-z0-9_-]{1,64}").matches(type)) return null
        val pageId = payload.substringAfter(':', "")
        return (pageId to type).takeIf {
            pageId in active.document.pages &&
                // The name may have been created before rotation. Validate ownership
                // against all declared routes, then resolve its type for the new device
                // configuration in pageIdForName rather than rejecting the old page ID.
                (pageForType(active.document, type, active.landscape, active.device) == pageId ||
                    active.document.routes.any { (route, target) ->
                        target == pageId && route.substringAfterLast(':') in typeAliases(type)
                    })
        }
    }

    internal fun pageIdForName(active: ActiveSkin, name: String): String? {
        if (name == LayoutTypeRouting.nameFor(active.boundLayoutId)) {
            return pageForType(active.document, KeyboardTypes.PINYIN, active.landscape, active.device)
        }
        val (sourcePage, type) = namedPage(active, name) ?: return null
        return if (type == null) sourcePage else {
            pageForType(active.document, type, active.landscape, active.device)
        }
    }

    fun typeForPageName(name: String): String? =
        runCatching { active(appContext)?.let { typeForPageName(it, name) } }.getOrNull()

    internal fun typeForPageName(active: ActiveSkin, name: String): String? {
        val pageId = pageIdForName(active, name) ?: return null
        if (name == LayoutTypeRouting.nameFor(active.boundLayoutId)) return KeyboardTypes.PINYIN
        namedPage(active, name)?.second?.let { return it }
        // Prefer the current device/orientation when a page serves more than one route.
        val types = listOf(
            KeyboardTypes.PINYIN, KeyboardTypes.ALPHABETIC, KeyboardTypes.NUMERIC,
            KeyboardTypes.NUMBER_PAD, KeyboardTypes.SYMBOLIC, KeyboardTypes.EMOJIS,
            KeyboardTypes.IMAGES, KeyboardTypes.LAYOUT_SWITCH, KeyboardTypes.RETURN_PATH,
            KeyboardTypes.FLOAT_PANEL,
        ) + active.document.routes.keys.map { it.substringAfterLast(':') }
        return types.distinct().firstOrNull {
            pageForType(active.document, it, active.landscape, active.device) == pageId
        } ?: active.document.routes.entries.firstOrNull { it.value == pageId }
            ?.key?.substringAfterLast(':')
    }

    /** Named built-ins can be reached by input-field forcing as well as by type switches. */
    fun resolveSwitchTarget(requested: String, schemaDefault: String): String? =
        runCatching { active(appContext)?.let { resolveSwitchTarget(it, requested, schemaDefault) } }.getOrNull()

    internal fun resolveSwitchTarget(active: ActiveSkin, requested: String, schemaDefault: String): String? {
        namedPage(active, requested)?.second?.let { type -> return resolveType(active, type) }
        if (pageIdForName(active, requested) != null) return requested
        if (LayoutTypeRouting.layoutIdOf(requested) != null) return null
        val type = LayoutTypeRouting.builtinTypeForLayoutName(requested)
            ?: KeyboardTypes.PINYIN.takeIf { requested == schemaDefault }
            ?: return null
        return resolveType(active, type)
    }

    private fun typeAliases(type: String): List<String> = when (type) {
        KeyboardTypes.NUMERIC -> listOf(KeyboardTypes.NUMERIC, KeyboardTypes.NUMBER_PAD)
        KeyboardTypes.NUMBER_PAD -> listOf(KeyboardTypes.NUMBER_PAD, KeyboardTypes.NUMERIC)
        else -> listOf(type)
    }

    fun snapshotFor(context: Context, name: String): SkinSnapshot? {
        val active = active(context) ?: return null
        val pageId = pageIdForName(active, name) ?: return null
        return snapshotFor(active, pageId, App.skinLibraryDir)
    }

    /** Panel refresh receives either a logical type or a resolved layout name. */
    fun panelSnapshotFor(context: Context, type: String?): SkinSnapshot? = runCatching {
        val active = active(context) ?: return null
        val pageId = if (type == null) active.document.defaultPage else {
            pageIdForName(active, type) ?: pageForType(active.document, type, active.landscape, active.device)
        }
        pageId?.let { snapshotFor(active, it, App.skinLibraryDir) }
    }.getOrNull()

    /** Option names used by visual face conditions across this active skin's pages. */
    fun conditionOptionNames(context: Context): Set<String> = runCatching {
        val active = active(context) ?: return emptySet()
        active.document.pages.values.asSequence()
            .flatMap { page -> (listOf(page.lightStyle) + listOfNotNull(page.darkStyle)).asSequence() }
            .flatMap { it.keyStyles.values.asSequence() }
            .flatMap { it.conditionalVariants.asSequence() }
            .mapNotNull { it.condition.option }
            .filter { it.isNotBlank() }
            .toSet()
    }.getOrDefault(emptySet())

    fun hasReturnKeyFaceConditions(context: Context): Boolean = runCatching {
        active(context)?.document?.pages?.values.orEmpty().any { page ->
            (listOf(page.lightStyle) + listOfNotNull(page.darkStyle)).any { style ->
                style.keyStyles.values.any { face ->
                    face.conditionalVariants.any { it.condition.returnKeyTypes.isNotEmpty() }
                }
            }
        }
    }.getOrDefault(false)

    @Synchronized
    internal fun snapshotFor(active: ActiveSkin, pageId: String, root: File): SkinSnapshot? {
        val page = active.document.pages[pageId] ?: return null
        val key = SnapshotKey(root.absolutePath, active.skinId, active.boundLayoutId, pageId, active.dark)
        snapshots[key]?.takeIf { it.document === active.document }?.let { return it.value }
        val layout = active.document.layoutModel(pageId) ?: return null
        val selectedStyle = if (active.dark) page.darkStyle ?: page.lightStyle else page.lightStyle
        val style = remapStyle(selectedStyle.copy(
            colors = selectedStyle.colorsFor(active.dark), darkColors = emptyMap(),
        ), active.skinId)
        if (hashes.size > 8) hashes.clear()
        val hash = hashes[active.document] ?: DigestUtil.sha256Hex(active.document.encode()).also {
            hashes[active.document] = it
        }
        val snapshot = SkinSnapshot(
            skinId = active.skinId,
            name = active.name,
            source = SkinSource.APPEARANCE_JSON,
            sourceHash = hash,
            generation = hash.hashCode(),
            layout = layout.copy(layoutId = nameForPage(active, pageId).removePrefix(LayoutTypeRouting.PREFIX)),
            style = style,
            skinFontFaces = active.document.fontFaces,
            spriteMaps = parseSpriteMaps(page.sprites).mapKeys { (file, _) -> assetId(active.skinId, file) },
            assetDir = KeyboardSkinStore.assetDir(root, active.skinId),
        )
        snapshots[key] = CachedSnapshot(active.document, snapshot)
        return snapshot
    }

    internal fun assetId(skinId: String, ref: String): String = KeyboardSkinStore.assetId(skinId, ref)

    internal fun remapStyle(style: SkinStyle, skinId: String): SkinStyle {
        fun image(ref: SkinImageRef?): SkinImageRef? = ref?.copy(file = assetId(skinId, ref.file))
        return style.copy(
            backgroundImage = style.backgroundImage?.let { assetId(skinId, it) },
            darkBackgroundImage = style.darkBackgroundImage?.let { assetId(skinId, it) },
            candidateSurfaceImage = style.candidateSurfaceImage?.let { assetId(skinId, it) },
            floatingSurfaceImage = style.floatingSurfaceImage?.let { assetId(skinId, it) },
            decorations = style.decorations.map { layer ->
                layer.copy(
                    normalImage = image(layer.normalImage),
                    highlightImage = image(layer.highlightImage),
                )
            },
            keyStyles = style.keyStyles.mapValues { (_, face) ->
                face.copy(
                    values = face.values.mapValues { (k, v) ->
                        if (k == "cartoonImages" || k == "physicsImages") {
                            v.split(',').joinToString(",") { assetId(skinId, it) }
                        } else v
                    },
                    normalImage = image(face.normalImage), pressedImage = image(face.pressedImage),
                    leftConnectedImage = image(face.leftConnectedImage),
                    rightConnectedImage = image(face.rightConnectedImage),
                    layers = face.layers.map { layer ->
                        layer.copy(
                            normalImage = image(layer.normalImage),
                            highlightImage = image(layer.highlightImage),
                        )
                    },
                    conditionalVariants = face.conditionalVariants.map { variant ->
                        variant.copy(
                            normalImage = image(variant.normalImage),
                            pressedImage = image(variant.pressedImage),
                            layers = variant.layers.map { layer ->
                                layer.copy(
                                    normalImage = image(layer.normalImage),
                                    highlightImage = image(layer.highlightImage),
                                )
                            },
                        )
                    },
                )
            },
        )
    }

    /** Shared construction path: named values first, per-key/state overrides last, then images. */
    fun rowsFor(
        snapshot: SkinSnapshot,
        inputState: InputStateSnapshot = InputStateSnapshot(),
    ): List<List<KeyDef>> {
        val keyStyles = snapshot.style.keyStyles.mapValues { (_, face) ->
            val selected = face.conditionalVariants.lastOrNull { it.condition.matches(inputState) }
                ?: return@mapValues face
            val replacedFields = buildSet {
                if (selected.overridesBackground) addAll(listOf(
                    "face", "pressed", "border", "pressedBorder", "lowerEdge", "pressedLowerEdge",
                    "radius", "borderWidth",
                ))
                if (selected.overridesForeground) addAll(listOf(
                    "text", "pressedText", "altText", "textSize", "altTextSize", "fontFamily",
                    "altFontFamily", "fontWeight", "altFontWeight", "biasX", "biasY", "hidePrimaryText",
                    "label", "secondaryLabel",
                ))
            }
            face.copy(
                values = (face.values - replacedFields) + selected.values,
                normalImage = if (selected.overridesBackground) selected.normalImage else selected.normalImage ?: face.normalImage,
                pressedImage = if (selected.overridesBackground) selected.pressedImage else selected.pressedImage ?: face.pressedImage,
                layers = selected.layers,
                normalImageContentMode = if (selected.overridesBackground) selected.normalImageContentMode
                    else selected.normalImageContentMode ?: face.normalImageContentMode,
                pressedImageContentMode = if (selected.overridesBackground) selected.pressedImageContentMode
                    else selected.pressedImageContentMode ?: face.pressedImageContentMode,
            )
        }
        val colors = snapshot.style.colors
        fun color(value: String): Int? = parseSkinHexColor(value)
            ?: colors[value.removePrefix("$")]?.let(::parseSkinHexColor)
        val styledLayout = snapshot.layout.copy(rows = snapshot.layout.rows.map { row -> row.map { key ->
            val values = keyStyles[key.styleRef]?.values.orEmpty()
            // $rimeSchemaName 全路径解析：布局标签/副标/样式标签
            // 一律以当前方案名替换，legacy bundle 路径不原文上屏。
            key.copy(
                label = resolveSchemaNameVariable(
                    values["label"] ?: key.label, inputState.schemaName,
                ),
                secondaryLabel = (values["secondaryLabel"] ?: key.secondaryLabel)
                    ?.let { resolveSchemaNameVariable(it, inputState.schemaName) },
            )
        } })
        val rows = LayoutKeyDefBuilder.toKeyDefs(styledLayout, inputState).map { row ->
            row.map { def ->
                val face = keyStyles[def.skinStyleRef]
                val patch = face?.values.orEmpty() +
                    def.skinStyleOverrides.orEmpty()
                val resolved = KeyPatchApplier.applyToDef(def, patch, ::color)
                // These definitions were freshly built for this keyboard. Copy the appearance
                // before adding immutable layer/sprite references so later assembly never
                // changes the source definition or another page's cached appearance.
                val appearance = KeyPatchApplier.copyAppearance(resolved.appearance).apply {
                    skinCskinLayers = face?.layers?.takeIf { it.isNotEmpty() }
                        ?.map { layer ->
                            layer.copy(
                                text = layer.text?.let {
                                    resolveSchemaNameVariable(
                                        it, inputState.schemaName,
                                    )
                                },
                            )
                        }
                    skinFontSnapshot = snapshot.takeIf { it.skinFontFaces.isNotEmpty() }
                    skinFontFamily = face?.values?.get("fontFamily") ?: snapshot.style.typography.family
                    skinAltFontFamily = face?.values?.get("altFontFamily") ?: skinFontFamily
                    val defaultWeight = when (snapshot.style.typography.weight) {
                        "regular" -> 400; "medium" -> 500; "semibold" -> 600; else -> null
                    }
                    skinFontWeight = face?.values?.get("fontWeight")?.toIntOrNull() ?: defaultWeight
                    skinAltFontWeight = face?.values?.get("altFontWeight")?.toIntOrNull() ?: defaultWeight
                    skinHidePrimaryText = face?.values?.get("hidePrimaryText") == "true"
                    skinSpriteMaps = snapshot.spriteMaps
                    fun number(key: String, min: Float, max: Float): Float? =
                        face?.values?.get(key)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(min, max)
                    skinTextSize = number("textSize", 4f, 96f)
                    skinAltTextSize = number("altTextSize", 4f, 48f)
                    skinCornerRadiusDp = number("radius", 0f, 100f)
                    skinBorderWidthDp = number("borderWidth", 0f, 8f)
                    skinContentBiasX = number("biasX", 0f, 1f)
                    skinContentBiasY = number("biasY", 0f, 1f)
                    val visibleWidth = number("visibleWidthFraction", .01f, 1f)
                    val visibleHeight = number("visibleHeightFraction", .01f, 1f)
                    if (visibleWidth != null || visibleHeight != null) {
                        val alignment = face?.values?.get("visibleAlignment")?.lowercase()
                        val vertical = face?.values?.get("visibleVerticalAlignment")?.lowercase()
                        skinVisibleBounds = com.jobeen.hime.skin.model.KeyVisibleBounds(
                            widthFraction = visibleWidth,
                            horizontal = when (alignment) {
                                "left" -> com.jobeen.hime.skin.model.KeyBoundsHorizontal.LEFT
                                "right" -> com.jobeen.hime.skin.model.KeyBoundsHorizontal.RIGHT
                                else -> com.jobeen.hime.skin.model.KeyBoundsHorizontal.CENTER
                            },
                            vertical = when (vertical ?: alignment) {
                                "top" -> com.jobeen.hime.skin.model.KeyBoundsVertical.TOP
                                "bottom" -> com.jobeen.hime.skin.model.KeyBoundsVertical.BOTTOM
                                else -> com.jobeen.hime.skin.model.KeyBoundsVertical.CENTER
                            },
                            heightFraction = visibleHeight,
                        )
                    }
                    val animDefs = mutableListOf<com.jobeen.hime.skin.model.KeyAnimationDef>()
                    number("animationScale", .1f, 3f)?.let { scale ->
                        animDefs += com.jobeen.hime.skin.model.KeyAnimationDef.Scale(
                            scale, number("pressDuration", 1f, 5000f)?.toInt() ?: 60,
                            number("releaseDuration", 1f, 5000f)?.toInt() ?: 120, true,
                        )
                    }
                    val endX = number("animationEndX", -2000f, 2000f)
                    val endY = number("animationEndY", -2000f, 2000f)
                    val endAlpha = number("animationEndAlpha", 0f, 1f)
                    if (endX != null || endY != null || endAlpha != null) {
                        animDefs += com.jobeen.hime.skin.model.KeyAnimationDef.Transform(
                            target = face?.values?.get("animationTarget"),
                            trigger = com.jobeen.hime.skin.model.KeyAnimationTrigger.PRESS,
                            durationMs = number("pressDuration", 1f, 5000f)?.toInt() ?: 120,
                            delayMs = 0, bezier = null,
                            easing = com.jobeen.hime.skin.model.KeyAnimationEasing.EASE_OUT,
                            repeatCount = 0, autoReverse = true, restoreOnFinish = true,
                            holdUntilRelease = true,
                            releaseDurationMs = number("releaseDuration", 1f, 5000f)?.toInt() ?: 120,
                            anchorX = null, anchorY = null,
                            positionUnit = com.jobeen.hime.skin.model.KeyAnimationPositionUnit.DP,
                            detached = false, endScale = null,
                            endTranslationX = endX, endTranslationY = endY,
                            endAlpha = endAlpha, endRotationDeg = null,
                        )
                    }
                    face?.values?.get("cartoonImages")?.split(',')?.filter { it.isNotBlank() }
                        ?.takeIf { it.isNotEmpty() }?.let { frames ->
                            animDefs += com.jobeen.hime.skin.model.KeyAnimationDef.Cartoon(
                                frames, number("cartoonFps", 1f, 60f)?.toInt() ?: 12,
                                number("cartoonTargetScale", .1f, 4f), null,
                            )
                        }
                    face?.values?.get("physicsImages")?.split(',')?.filter { it.isNotBlank() }
                        ?.takeIf { it.isNotEmpty() }?.let { frames ->
                            animDefs += com.jobeen.hime.skin.model.KeyAnimationDef.Physics(
                                frames, false,
                                number("physicsStartX", -2000f, 2000f),
                                number("physicsStartY", -2000f, 2000f),
                                number("physicsEndX", -2000f, 2000f),
                                number("physicsEndY", -2000f, 2000f),
                                null, null,
                                face.values["physicsOpacity"] == "true",
                                face.values["physicsRotation"] == "true",
                                null, null,
                                number("physicsDuration", 50f, 2000f)?.toInt() ?: 300,
                                com.jobeen.hime.skin.model.KeyAnimationPositionUnit.DP,
                            )
                        }
                    if (animDefs.isNotEmpty()) skinAnimations = animDefs
                }
                KeyDef(appearance, resolved.behaviors, resolved.popups, resolved.id).also {
                    it.copyDefVarsFrom(resolved)
                }
            }
        }
        return KeyAnimationApplier.applyToRows(
            KeyFaceImageResolver.applyToRows(rows, keyStyles), snapshot.style,
        )
    }

    @Synchronized
    fun invalidate() {
        snapshots.clear()
        hashes.clear()
        cachedActive = null
        cachedActiveKey = null
    }
}
