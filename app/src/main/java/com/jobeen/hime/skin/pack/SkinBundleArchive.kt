// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.base.feedback.ThemeSoundActions
import com.jobeen.hime.data.keyboard.theme.FontChoice
import com.jobeen.hime.data.keyboard.theme.GlobalFonts
import com.jobeen.hime.data.keyboard.theme.ThemeArchive
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.icon.MaterialSymbols
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic
import com.jobeen.hime.ui.theme.LauncherIcon
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

/**
 * 整套皮肤包归档（ZIP）：浅＋深双模主题、图标主题、布局、字体
 * 一包导入导出。与单主题归档（[ThemeArchive]，CompactTheme 口径）
 * 并存不替换：本格式的主题条目是主题包 JSON 原文（[ThemePackParser]
 * 可读，含绑定字段），导入后落为用户主题包并把绑定改指随包安装
 * 的图标／布局／字体（安装漏斗见 SkinBundleInstaller）。
 *
 * 格式 v1 条目白名单（其余条目一律拒收，防路径穿越与夹带）：
 * - `manifest.json`：格式／版本／整套名／组件清单；
 * - `theme-light.json` / `theme-dark.json`：主题包 JSON（至少一套，
 *   槽位深浅须与包内 isDark 一致）；
 * - `icon-theme.json`：图标主题 JSON（[HimeIconTheme]）；
 * - `layout.json`：自创布局 JSON（[LayoutModelJson]）；
 * - `font.json` + `fonts/<文件名>`：绑定单字体选择与导入字体文件
 *   （系统／内置字体只记选择、不带文件；导入字体必带文件）；
 * - `assets/<资产 id>`：主题背景图字节（至多一张，id 与主题声明
 *   的 backgroundImage 一致才认领）。
 * manifest 组件清单须与实际条目严丝合缝（声明了没条目、没声明
 * 有条目都拒收）。主题 keySounds 引用的音频文件随包
 * （`sounds/<包内相对路径>`，引用与文件严丝合缝，缺文件/孤儿
 * 文件都拒收）；字体集名（bindFontSet）指向导入字体文件时该
 * 文件经 font 组件随包，命名字体集无注册表只保留名字。
 *
 * 安全口径（沿用安全审计后的归档校验）：整包／单条目／解压总量
 * 三重上限、条目数上限、条目名白名单（反斜杠／`..`／绝对路径／
 * 盘符一律拒）、重复条目拒、限长读防解压炸弹。纯 JVM 逻辑，
 * 不触 Android 框架，可主机单测。
 */
object SkinBundleArchive {

    const val FORMAT = "hime-skin-bundle"
    const val VERSION = 1
    const val MANIFEST_ENTRY = "manifest.json"
    const val LIGHT_THEME_ENTRY = "theme-light.json"
    const val DARK_THEME_ENTRY = "theme-dark.json"
    const val ICON_THEME_ENTRY = "icon-theme.json"
    const val LAYOUT_ENTRY = "layout.json"
    const val FONT_ENTRY = "font.json"
    const val KEYBOARD_SKIN_ENTRY = "keyboard-skin.json"
    const val FONT_DIR_PREFIX = "fonts/"
    const val ASSET_DIR_PREFIX = "assets/"
    const val SKIN_ASSET_DIR_PREFIX = "skin-assets/"
    const val SOUND_DIR_PREFIX = "sounds/"
    const val SURFACE_ASSET_DIR_PREFIX = "surface-assets/"
    /** Candidate, floating, and key face assets shared by both theme variants. */
    const val MAX_SURFACE_ASSETS = 128

    /** 整包上限 64 MiB（导入字体单文件上限 32 MiB，其余组件合计远小于此）。 */
    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024

    /** 解压总量上限与整包同口径（高压缩比炸弹在此截断）。 */
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /**
     * One manifest, up to eight fixed component files, keyboard assets, and
     * sound refs from both light/dark themes (each can declare 256 actions
     * and three tiers).
     */
    private const val MAX_ENTRIES = 9 + MAX_SURFACE_ASSETS + KeyboardSkinDocument.MAX_ASSETS +
        ThemeSoundActions.MAX_ACTIONS * 2 + 6
    private const val MAX_MANIFEST_BYTES = 64 * 1024
    private const val MAX_ICON_BYTES = 2 * 1024 * 1024
    private const val MAX_LAYOUT_BYTES = 1024 * 1024
    private const val MAX_FONT_JSON_BYTES = 16 * 1024
    private const val MAX_KEYBOARD_SKIN_BYTES = KeyboardSkinDocument.MAX_DOCUMENT_BYTES
    const val MAX_SOUND_BYTES = 4 * 1024 * 1024

    private val json = JsonUtil.lenient

    @Serializable
    data class Manifest(
        val format: String,
        val version: Int,
        val name: String,
        val components: List<String>,
        val backgroundAssetId: String? = null,
    )

    @Serializable
    private data class FontManifest(
        val choice: String,
        val fileName: String? = null,
    )

    /** 字体组件：绑定单字体选择 + 导入字体文件（选择为导入文件时必填）。 */
    data class FontComponent(
        val choice: FontChoice,
        val fileName: String? = null,
        val fileBytes: ByteArray? = null,
    ) {
        override fun equals(other: Any?): Boolean =
            other is FontComponent && choice == other.choice &&
                fileName == other.fileName &&
                (fileBytes?.contentEquals(other.fileBytes ?: ByteArray(0)) ?: (other.fileBytes == null))

        override fun hashCode(): Int =
            31 * (31 * choice.hashCode() + (fileName?.hashCode() ?: 0)) +
                (fileBytes?.contentHashCode() ?: 0)
    }

    /** 导出入参：各组件原文（主题／图标／布局 JSON 字节），至少一套主题。 */
    data class Components(
        val name: String,
        val lightThemeJson: ByteArray? = null,
        val darkThemeJson: ByteArray? = null,
        val iconThemeJson: ByteArray? = null,
        val layoutJson: ByteArray? = null,
        val font: FontComponent? = null,
        val background: ThemeArchive.BackgroundAsset? = null,
        /** keySounds 音频文件：包内相对路径 → 字节（与主题引用严丝合缝）。 */
        val sounds: Map<String, ByteArray> = emptyMap(),
        val keyboardSkinJson: ByteArray? = null,
        /** `resources/...` → image bytes. */
        val keyboardSkinAssets: Map<String, ByteArray> = emptyMap(),
        /** Theme surface asset id (candidate, floating, or key face) → portable image bytes. */
        val surfaceAssets: Map<String, ByteArray> = emptyMap(),
    )

    /** 导入结果：各组件已解析校验，安装方直接落盘，不再二次解析。 */
    data class Bundle(
        val name: String,
        val lightTheme: ThemePack?,
        val darkTheme: ThemePack?,
        val iconTheme: HimeIconTheme?,
        val layout: LayoutModelJson.DecodedLayout?,
        val font: FontComponent?,
        val background: ThemeArchive.BackgroundAsset?,
        val sounds: Map<String, ByteArray> = emptyMap(),
        val keyboardSkin: KeyboardSkinDocument? = null,
        val keyboardSkinAssets: Map<String, ByteArray> = emptyMap(),
        val surfaceAssets: Map<String, ByteArray> = emptyMap(),
    )

    /**
     * 导出：组件 → ZIP 字节；任一组件校验不过返回 null（不写半套包）。
     * 校验与导入同一漏斗（[validateComponents]），导出能写出的包
     * 导入必能读回。
     */
    fun export(components: Components): ByteArray? {
        if (validateComponents(components) == null) return null
        val entries = LinkedHashMap<String, ByteArray>()
        val componentNames = ArrayList<String>()
        components.lightThemeJson?.let {
            entries[LIGHT_THEME_ENTRY] = it
            componentNames.add("lightTheme")
        }
        components.darkThemeJson?.let {
            entries[DARK_THEME_ENTRY] = it
            componentNames.add("darkTheme")
        }
        components.iconThemeJson?.let {
            entries[ICON_THEME_ENTRY] = it
            componentNames.add("iconTheme")
        }
        components.layoutJson?.let {
            entries[LAYOUT_ENTRY] = it
            componentNames.add("layout")
        }
        components.font?.let { font ->
            entries[FONT_ENTRY] = json.encodeToString(
                FontManifest(FontChoice.store(font.choice), font.fileName),
            ).toByteArray(Charsets.UTF_8)
            componentNames.add("font")
            if (font.fileName != null && font.fileBytes != null) {
                entries[FONT_DIR_PREFIX + font.fileName] = font.fileBytes
            }
        }
        components.background?.let { bg ->
            entries[ASSET_DIR_PREFIX + bg.assetId] = bg.bytes
            componentNames.add("background")
        }
        if (components.sounds.isNotEmpty()) {
            for ((ref, data) in components.sounds) {
                entries[SOUND_DIR_PREFIX + ref] = data
            }
            componentNames.add("sounds")
        }
        components.keyboardSkinJson?.let { bytes ->
            entries[KEYBOARD_SKIN_ENTRY] = bytes
            componentNames.add("keyboardSkin")
            for ((path, data) in components.keyboardSkinAssets) {
                entries[SKIN_ASSET_DIR_PREFIX + path] = data
            }
        }
        if (components.surfaceAssets.isNotEmpty()) {
            for ((assetId, data) in components.surfaceAssets) {
                entries[SURFACE_ASSET_DIR_PREFIX + assetId] = data
            }
            componentNames.add("surfaceAssets")
        }
        val manifest = Manifest(
            FORMAT, VERSION, components.name.trim(), componentNames,
            components.background?.assetId,
        )
        val manifestBytes = json.encodeToString(manifest).toByteArray(Charsets.UTF_8)
        if (entries.size + 1 > MAX_ENTRIES ||
            entries.values.sumOf { it.size.toLong() } + manifestBytes.size > MAX_TOTAL_BYTES
        ) return null
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zos.write(manifestBytes)
            zos.closeEntry()
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        val bytes = out.toByteArray()
        return bytes.takeIf { it.size <= MAX_ARCHIVE_BYTES }
    }

    /**
     * 是否整套包：有界扫描 manifest 条目且格式字段对得上。批量
     * 导入先嗅探分流——整套包走本解析（坏包如实报错，不回落单
     * 主题解析掩盖错误），其余走单主题归档。
     */
    fun isBundle(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return false
        return runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entries = 0
                var total = 0L
                var entry = zip.nextEntry
                while (entry != null) {
                    if (++entries > MAX_ENTRIES) return false
                    val cap = if (entry.name == MANIFEST_ENTRY) {
                        MAX_MANIFEST_BYTES
                    } else {
                        MAX_TOTAL_BYTES.toInt()
                    }
                    val data = zip.readCapped(cap) ?: return false
                    total += data.size
                    if (total > MAX_TOTAL_BYTES) return false
                    if (entry.name == MANIFEST_ENTRY) {
                        val manifest = runCatching {
                            json.decodeFromString<Manifest>(data.toString(Charsets.UTF_8))
                        }.getOrNull() ?: return false
                        return manifest.format == FORMAT
                    }
                    entry = zip.nextEntry
                }
                false
            }
        }.getOrDefault(false)
    }

    /** 导入：ZIP 字节 → 已校验组件；任一校验失败返回 null，不抛。 */
    fun import(bytes: ByteArray): Bundle? {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return null
        return runCatching {
            val raw = LinkedHashMap<String, ByteArray>()
            var total = 0L
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entries = 0
                var entry = zip.nextEntry
                while (entry != null) {
                    if (++entries > MAX_ENTRIES) return null
                    val name = entry.name
                    if (!isWhitelistedEntry(name)) return null
                    if (raw.containsKey(name)) return null
                    val data = zip.readCapped(entryCap(name)) ?: return null
                    total += data.size
                    if (total > MAX_TOTAL_BYTES) return null
                    raw[name] = data
                    entry = zip.nextEntry
                }
            }
            val manifestBytes = raw[MANIFEST_ENTRY] ?: return null
            val manifest = json.decodeFromString<Manifest>(
                manifestBytes.toString(Charsets.UTF_8),
            )
            if (manifest.format != FORMAT || manifest.version != VERSION) return null
            if (manifest.name.isBlank() || manifest.name.length > 128) return null
            val font = raw[FONT_ENTRY]?.let { fontBytes ->
                val fontManifest = json.decodeFromString<FontManifest>(
                    fontBytes.toString(Charsets.UTF_8),
                )
                val choice = FontChoice.parse(fontManifest.choice)
                // 存储串须原样往返：解析回落跟随的未知串不收（不静默换字体）。
                if (FontChoice.store(choice) != fontManifest.choice) return null
                val fileBytes = fontManifest.fileName?.let { fileName ->
                    raw[FONT_DIR_PREFIX + fileName] ?: return null
                }
                FontComponent(choice, fontManifest.fileName, fileBytes)
            }
            val sounds = raw.entries
                .filter { it.key.startsWith(SOUND_DIR_PREFIX) }
                .associate { it.key.removePrefix(SOUND_DIR_PREFIX) to it.value }
            val keyboardSkinAssets = raw.entries
                .filter { it.key.startsWith(SKIN_ASSET_DIR_PREFIX) }
                .associate { it.key.removePrefix(SKIN_ASSET_DIR_PREFIX) to it.value }
            val surfaceAssets = raw.entries
                .filter { it.key.startsWith(SURFACE_ASSET_DIR_PREFIX) }
                .associate { it.key.removePrefix(SURFACE_ASSET_DIR_PREFIX) to it.value }
            val background = manifest.backgroundAssetId?.let { assetId ->
                val data = raw[ASSET_DIR_PREFIX + assetId] ?: return null
                ThemeArchive.BackgroundAsset(assetId, data)
            }
            // manifest 组件清单与实际条目严丝合缝。
            val declared = manifest.components.toSet()
            if (declared.size != manifest.components.size) return null
            val actual = buildSet {
                if (raw.containsKey(LIGHT_THEME_ENTRY)) add("lightTheme")
                if (raw.containsKey(DARK_THEME_ENTRY)) add("darkTheme")
                if (raw.containsKey(ICON_THEME_ENTRY)) add("iconTheme")
                if (raw.containsKey(LAYOUT_ENTRY)) add("layout")
                if (raw.containsKey(FONT_ENTRY)) add("font")
                if (background != null) add("background")
                if (sounds.isNotEmpty()) add("sounds")
                if (raw.containsKey(KEYBOARD_SKIN_ENTRY)) add("keyboardSkin")
                if (surfaceAssets.isNotEmpty()) add("surfaceAssets")
            }
            if (declared != actual) return null
            // 白名单内但未被认领的条目（孤儿字体文件／背景图）拒收。
            val claimed = buildSet {
                add(MANIFEST_ENTRY)
                addAll(
                    listOf(
                        LIGHT_THEME_ENTRY, DARK_THEME_ENTRY, ICON_THEME_ENTRY,
                        LAYOUT_ENTRY, FONT_ENTRY,
                    ).filter { raw.containsKey(it) },
                )
                font?.fileName?.let { add(FONT_DIR_PREFIX + it) }
                background?.let { add(ASSET_DIR_PREFIX + it.assetId) }
                sounds.keys.forEach { add(SOUND_DIR_PREFIX + it) }
                if (raw.containsKey(KEYBOARD_SKIN_ENTRY)) add(KEYBOARD_SKIN_ENTRY)
                keyboardSkinAssets.keys.forEach { add(SKIN_ASSET_DIR_PREFIX + it) }
                surfaceAssets.keys.forEach { add(SURFACE_ASSET_DIR_PREFIX + it) }
            }
            if (raw.keys != claimed) return null
            validateComponents(
                Components(
                    name = manifest.name,
                    lightThemeJson = raw[LIGHT_THEME_ENTRY],
                    darkThemeJson = raw[DARK_THEME_ENTRY],
                    iconThemeJson = raw[ICON_THEME_ENTRY],
                    layoutJson = raw[LAYOUT_ENTRY],
                    font = font,
                    background = background,
                    sounds = sounds,
                    keyboardSkinJson = raw[KEYBOARD_SKIN_ENTRY],
                    keyboardSkinAssets = keyboardSkinAssets,
                    surfaceAssets = surfaceAssets,
                ),
            )
        }.getOrNull()
    }

    /**
     * 组件校验漏斗（导出／导入共用）：逐组件走既有解析器，
     * 任一不过返回 null。主题槽位深浅与包内 isDark 须一致；
     * 背景图 id 须与某套主题声明的 backgroundImage 一致。
     */
    private fun validateComponents(components: Components): Bundle? {
        if (components.name.isBlank() || components.name.length > 128) return null
        if (components.lightThemeJson == null && components.darkThemeJson == null &&
            components.keyboardSkinJson == null
        ) {
            return null
        }
        val light = components.lightThemeJson?.let { bytes ->
            val pack = parseTheme(bytes, "bundle:light") ?: return null
            if (pack.isDark) return null
            pack
        }
        val dark = components.darkThemeJson?.let { bytes ->
            val pack = parseTheme(bytes, "bundle:dark") ?: return null
            if (!pack.isDark) return null
            pack
        }
        val icon = components.iconThemeJson?.let { bytes ->
            if (bytes.size > MAX_ICON_BYTES) return null
            val theme = IconThemeParser.parseFullTheme(bytes) ?: return null
            val normalized = theme.normalized()
            val error = normalized.validate(
                launcherSlugs = LauncherIcon.SLUGS.toSet(),
                knownMaterialNames = MaterialSymbols.NAMES.keys,
            )
            if (error != null) return null
            normalized
        }
        val layout = components.layoutJson?.let { bytes ->
            if (bytes.size > MAX_LAYOUT_BYTES) return null
            val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
                ?: return null
            LayoutModelJson.decode(text, "bundle-layout") ?: return null
        }
        val font = components.font?.let { f ->
            when (val choice = f.choice) {
                is FontChoice.Imported -> {
                    // 导入字体必带文件：文件名与选择 fileId 一致、扩展名
                    // 与大小走 GlobalFonts 导入同口径。
                    if (f.fileName != choice.fileId || f.fileBytes == null) return null
                    if (!GlobalFonts.isDeletableFileName(choice.fileId)) return null
                    val ext = choice.fileId.substringAfterLast('.', "").lowercase()
                    if (ext !in GlobalFonts.IMPORT_EXTENSIONS) return null
                    if (f.fileBytes.isEmpty() ||
                        f.fileBytes.size > GlobalFonts.MAX_IMPORT_BYTES
                    ) {
                        return null
                    }
                }
                else -> {
                    // 系统／内置／跟随只记选择，带文件即夹带，拒收。
                    if (f.fileName != null || f.fileBytes != null) return null
                }
            }
            f
        }
        val background = components.background?.let { bg ->
            if (!SkinImageStoreLogic.isSafeAssetId(bg.assetId)) return null
            if (bg.bytes.isEmpty() || bg.bytes.size > ThemeArchive.MAX_ENTRY_BYTES) {
                return null
            }
            val declared = listOfNotNull(light, dark)
                .any { it.backgroundImage == bg.assetId }
            if (!declared) return null
            bg
        }
        val referencedSounds = listOfNotNull(light, dark)
            .flatMap { pack -> pack.keySounds.referencedFiles() }.toSet()
        if (components.sounds.keys != referencedSounds) return null
        for ((ref, data) in components.sounds) {
            if (!ThemeKeySoundsParser.isSafeRelativeSoundRef(ref) ||
                !ThemeKeySoundsParser.isSupportedSoundExtension(ref)
            ) {
                return null
            }
            if (data.isEmpty() || data.size > MAX_SOUND_BYTES) return null
        }
        val keyboardSkin = components.keyboardSkinJson?.let { bytes ->
            if (bytes.size > MAX_KEYBOARD_SKIN_BYTES) return null
            val document = KeyboardSkinDocument.decode(bytes) ?: return null
            if (!document.validateAssets(components.keyboardSkinAssets)) return null
            document
        }
        if (keyboardSkin == null && components.keyboardSkinAssets.isNotEmpty()) return null
        if (!validSurfaceAssets(surfaceAssetRefs(listOfNotNull(light, dark)), components.surfaceAssets)) return null
        // Reject the same aggregate that import's bounded reader rejects, before allocating a ZIP.
        val totalBytes = listOfNotNull(
            components.lightThemeJson, components.darkThemeJson, components.iconThemeJson,
            components.layoutJson, components.keyboardSkinJson, components.font?.fileBytes,
            components.background?.bytes,
        ).sumOf { it.size.toLong() } + components.sounds.values.sumOf { it.size.toLong() } +
            components.keyboardSkinAssets.values.sumOf { it.size.toLong() } +
            components.surfaceAssets.values.sumOf { it.size.toLong() }
        if (totalBytes > MAX_TOTAL_BYTES) return null
        return Bundle(
            name = components.name.trim(),
            lightTheme = light,
            darkTheme = dark,
            iconTheme = icon,
            layout = layout,
            font = font,
            background = background,
            sounds = components.sounds,
            keyboardSkin = keyboardSkin,
            keyboardSkinAssets = components.keyboardSkinAssets.mapValues { it.value.copyOf() },
            surfaceAssets = components.surfaceAssets.mapValues { it.value.copyOf() },
        )
    }

    private fun parseTheme(bytes: ByteArray, skinId: String): ThemePack? {
        if (bytes.size > ThemePackParser.MAX_THEME_BYTES) return null
        val result = ThemePackParser.parse(bytes, skinId, "bundle/theme.json")
        return (result as? ThemePackResult.Ok)?.pack
    }

    internal fun surfaceAssetRefs(packs: List<ThemePack>): Set<String> = packs.flatMap {
        listOfNotNull(it.candidateSurfaceImage, it.floatingSurfaceImage) +
            it.keySurfaces.values.flatMap { surface -> listOfNotNull(surface.normal, surface.pressed) }
    }.toSet()

    internal fun isSafeSurfaceAssetId(assetId: String): Boolean =
        SkinImageStoreLogic.isSafeAssetId(assetId) && SkinImageStoreLogic.hasImageExtension(assetId) &&
            assetId.split('/').none { it.isEmpty() || it == "." || it == ".." }

    /** Exact references prevent missing images and orphan archive payloads alike. */
    internal fun validSurfaceAssets(refs: Set<String>, assets: Map<String, ByteArray>): Boolean {
        if (refs.size > MAX_SURFACE_ASSETS || assets.keys != refs) return false
        return assets.all { (id, data) ->
            if (!isSafeSurfaceAssetId(id) || !UserBackgroundStoreLogic.isValidImage(data)) return@all false
            val extension = UserBackgroundStoreLogic.detectExtension(data) ?: return@all false
            val declared = id.substringAfterLast('.').lowercase()
            if (declared != extension && !(declared == "jpeg" && extension == "jpg")) return@all false
            val (width, height) = UserBackgroundStoreLogic.decodeBounds(data) ?: return@all false
            width <= SkinImageStoreLogic.MAX_IMPORT_IMAGE_SIDE_PX && height <= SkinImageStoreLogic.MAX_IMPORT_IMAGE_SIDE_PX
        }
    }

    /** 条目名白名单：固定名 + fonts/<安全文件名> + assets/<安全资产 id>。 */
    private fun isWhitelistedEntry(name: String): Boolean {
        if (name.isEmpty() || name.contains('\\') || name.startsWith("/") ||
            Regex("^[A-Za-z]:").containsMatchIn(name)
        ) {
            return false
        }
        if (name in FIXED_ENTRIES) return true
        if (name.startsWith(FONT_DIR_PREFIX)) {
            val fileName = name.removePrefix(FONT_DIR_PREFIX)
            return GlobalFonts.isDeletableFileName(fileName)
        }
        if (name.startsWith(ASSET_DIR_PREFIX)) {
            val assetId = name.removePrefix(ASSET_DIR_PREFIX)
            return SkinImageStoreLogic.isSafeAssetId(assetId)
        }
        if (name == KEYBOARD_SKIN_ENTRY) return true
        if (name.startsWith(SKIN_ASSET_DIR_PREFIX)) {
            val path = name.removePrefix(SKIN_ASSET_DIR_PREFIX)
            return KeyboardSkinDocument.isSafeAssetPath(path) ||
                KeyboardSkinDocument.isSafeFontAssetPath(path)
        }
        if (name.startsWith(SOUND_DIR_PREFIX)) {
            val ref = name.removePrefix(SOUND_DIR_PREFIX)
            return ThemeKeySoundsParser.isSafeRelativeSoundRef(ref) &&
                ThemeKeySoundsParser.isSupportedSoundExtension(ref)
        }
        if (name.startsWith(SURFACE_ASSET_DIR_PREFIX)) {
            return isSafeSurfaceAssetId(name.removePrefix(SURFACE_ASSET_DIR_PREFIX))
        }
        return false
    }

    private fun entryCap(name: String): Int = when {
        name == MANIFEST_ENTRY -> MAX_MANIFEST_BYTES
        name == LIGHT_THEME_ENTRY || name == DARK_THEME_ENTRY ->
            ThemePackParser.MAX_THEME_BYTES
        name == ICON_THEME_ENTRY -> MAX_ICON_BYTES
        name == LAYOUT_ENTRY -> MAX_LAYOUT_BYTES
        name == FONT_ENTRY -> MAX_FONT_JSON_BYTES
        name == KEYBOARD_SKIN_ENTRY -> MAX_KEYBOARD_SKIN_BYTES
        name.startsWith(FONT_DIR_PREFIX) -> GlobalFonts.MAX_IMPORT_BYTES.toInt()
        name.startsWith(SOUND_DIR_PREFIX) -> MAX_SOUND_BYTES
        name.startsWith(ASSET_DIR_PREFIX) -> ThemeArchive.MAX_ENTRY_BYTES
        name.startsWith(SKIN_ASSET_DIR_PREFIX) -> KeyboardSkinDocument.MAX_ASSET_BYTES
        name.startsWith(SURFACE_ASSET_DIR_PREFIX) -> SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES.toInt()
        else -> 0
    }

    private val FIXED_ENTRIES = setOf(
        MANIFEST_ENTRY, LIGHT_THEME_ENTRY, DARK_THEME_ENTRY,
        ICON_THEME_ENTRY, LAYOUT_ENTRY, FONT_ENTRY, KEYBOARD_SKIN_ENTRY,
    )

    /** 限长读一条目：超限返回 null（ZipInputStream 本身不设上限）。 */
    private fun ZipInputStream.readCapped(limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = read(buf)
            if (n < 0) break
            total += n
            if (total > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
