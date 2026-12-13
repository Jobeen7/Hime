// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.diag.DiagLog
import com.jobeen.hime.skin.store.AtomicFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File

/**
 * 图标主题（F09b）：随包发行的图标主题文件（assets 内
 * `skin/bundled/icon_themes/` 目录下的 JSON 文件，来源记“内置图标主题”）。
 *
 * 文件格式：`{name, author, version, thumbnail_svg, icons: {key: svg}}`，
 * key 如 `keys.capslock.none` / `keys.letter.a`，值为内联 SVG 字符串。
 * 登记表只存元数据（id / 名称 / 作者 / 版本 / 图标数 / 源哈希 /
 * 资产路径）与一条预览 SVG（thumbnail_svg 或代表图标），不存全文；SVG 内容只在激活某套主题时按需解析
 * 一次并缓存（单套缓存，切换即换出——图标主题文件最大约 490 KB，
 * 启动期与热路径一律不解析）。
 *
 * 本文件只做登记与按需取图；图标主题编辑 / QR 导入是 C25 的事，
 * 不在此做。
 */
data class IconThemePack(
    /** 稳定 id（`icon:<slug>`）。 */
    val iconThemeId: String,
    /** assets 内相对路径（`skin/bundled/icon_themes/<file>`）。 */
    val assetPath: String,
    val name: String,
    val author: String,
    val version: Int,
    /** 图标键集合（只记键，不记 SVG 全文；按需取图时再读文件）。 */
    val iconKeys: Set<String>,
    /**
     * 列表预览 SVG：优先文件自带 thumbnail_svg，缺失时回落代表槽位
     * 图标（见 IconThemeParser.PREVIEW_SLOTS）；只存这一条，不存全文。
     */
    val previewSvg: String? = null,
) {
    val iconCount: Int get() = iconKeys.size
}

/** 图标主题解析结果：成功带包（不含 SVG 全文），失败带稳定原因码。 */
sealed class IconThemeResult {
    data class Ok(val pack: IconThemePack) : IconThemeResult()
    data class Failed(val reason: String, val detail: String) : IconThemeResult()
}

object IconThemeParser {

    /** 无 thumbnail_svg 时按序取的代表槽位（辨识度高的功能键优先）。 */
    private val PREVIEW_SLOTS = listOf(
        "keys.emoji", "keys.backspace", "keys.return.default",
        "keys.capslock.none", "toolbar.clipboard", "system.hide_keyboard",
    )

    /** 预览 SVG 上限（与图标值上限同口径，超限不进内存常驻）。 */
    private const val MAX_PREVIEW_CHARS = 32768

    private fun previewSvgOf(root: JsonObject, icons: JsonObject): String? {
        val thumb = (root["thumbnail_svg"] as? JsonPrimitive)?.content
            ?.takeIf { it.isNotBlank() && it.length <= MAX_PREVIEW_CHARS }
        if (thumb != null) return thumb
        for (slot in PREVIEW_SLOTS) {
            val svg = (icons[slot] as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() && it.length <= MAX_PREVIEW_CHARS }
            if (svg != null) return svg
        }
        return icons.values.firstNotNullOfOrNull { value ->
            (value as? JsonPrimitive)?.content
                ?.takeIf { it.isNotBlank() && it.length <= MAX_PREVIEW_CHARS }
        }
    }

    /** 图标主题文件上限 2 MB（与外观 JSON 的带图预算同口径）。 */
    const val MAX_ICON_THEME_BYTES = 2 * 1024 * 1024

    private val json = JsonUtil.lenient

    /**
     * 解析一份图标主题字节（纯函数，可 JVM 单测；只读键名与元数据，
     * SVG 全文不进内存常驻——解析期取键名后即丢弃）。
     * 失败口径：超限 / 非 JSON / 缺 name / icons 非对象或为空 /
     * version 非整数——一律 Failed，不抛异常。
     *
     * m-1：只消费标准槽位（[HimeIconTheme.KEY_SLOTS]）——
     * KeyIconSlotMap.slotFor 只产出这些槽位。来源主题里超出此表的
     * keys.* 槽（如水彩的 keys.letter.*／keys.numpad.*／标点槽）
     * 校验照收（B 批 M-F4 已放宽），键名保留在登记表内，但绘制链路永不取用；
     * 不跨主题复制资产、不把来源槽硬映射到标准槽。
     */
    fun parse(bytes: ByteArray, iconThemeId: String, assetPath: String): IconThemeResult {
        if (bytes.size > MAX_ICON_THEME_BYTES) {
            return IconThemeResult.Failed("too_large", "size=${bytes.size}")
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrElse {
            return IconThemeResult.Failed("not_utf8", it.javaClass.simpleName)
        }
        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse {
                return IconThemeResult.Failed("not_json", it.javaClass.simpleName)
            }
        return parseObject(root, iconThemeId, assetPath)
    }

    /**
     * 解析全文为可应用的图标主题（选中时按需调用）：图标映射原样带入，
     * 不得只带名称／作者／版本——空映射应用后键面与工具栏都不会变。
     * 顶层缩放／禁用分类／桌面图标字段在位时一并带入，缺失取模型默认。
     * 失败口径与 [parse] 一致：超限／非 JSON／缺 name／icons 空返回 null。
     */
    fun parseFullTheme(bytes: ByteArray): HimeIconTheme? {
        if (bytes.size > MAX_ICON_THEME_BYTES) return null
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull() ?: return null
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return null
        val name = (root["name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return null
        val iconsObject = root["icons"] as? JsonObject ?: return null
        val icons = LinkedHashMap<String, String>(iconsObject.size)
        for ((key, value) in iconsObject) {
            val svg = (value as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
                ?: continue
            icons[key] = svg
        }
        if (icons.isEmpty()) return null
        fun floatField(key: String): Float? =
            (root[key] as? JsonPrimitive)?.content?.toFloatOrNull()
        val disabled = (root["disabled_categories"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet()
            ?: emptySet()
        return HimeIconTheme(
            name = name,
            author = (root["author"] as? JsonPrimitive)?.content.orEmpty(),
            version = (root["version"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1,
            launcherIcon = (root["launcher_icon"] as? JsonPrimitive)?.content.orEmpty(),
            icons = icons,
            toolbarIconScale = floatField("toolbar_icon_scale") ?: 1f,
            keyIconScale = floatField("key_icon_scale") ?: 1f,
            spaceIconScale = floatField("space_icon_scale"),
            disabledCategories = disabled,
        )
    }

    fun parseObject(root: JsonObject, iconThemeId: String, assetPath: String): IconThemeResult {
        val name = (root["name"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() }
            ?: return IconThemeResult.Failed("missing_name", "name absent or blank")
        val author = (root["author"] as? JsonPrimitive)?.content.orEmpty()
        // FMT-m28：缺失 version 取 1，与模型 HimeIconTheme.version
        // 的默认值一致（此前登记比模型严格，手写缺 version 的文件在
        // 登记处被拒）；在位但非整数仍 Failed（畸形值，不是缺失）。
        val versionNode = root["version"] as? JsonPrimitive
        val version = if (versionNode == null) {
            1
        } else {
            versionNode.content.toIntOrNull()
                ?: return IconThemeResult.Failed("bad_version", "version is not int")
        }
        val icons = root["icons"] as? JsonObject
            ?: return IconThemeResult.Failed("missing_icons", "icons absent or not object")
        if (icons.isEmpty()) {
            return IconThemeResult.Failed("empty_icons", "icons is empty")
        }
        return IconThemeResult.Ok(
            IconThemePack(
                iconThemeId = iconThemeId,
                assetPath = assetPath,
                name = name,
                author = author,
                version = version,
                iconKeys = icons.keys.toSet(),
                previewSvg = previewSvgOf(root, icons),
            ),
        )
    }
}

@Serializable
data class IconThemeCatalogEntry(
    val iconThemeId: String,
    val name: String,
    val author: String,
    val version: Int,
    val iconCount: Int,
    val sourceHash: String,
    val assetPath: String,
    /** 来源：内置记 `bundled-icon-theme`；用户导入（C25）另记它值，清理只删内置。 */
    val source: String = BUNDLED_ICON_THEME_SOURCE,
)

/** 内置图标主题的来源标记（顶层常量：数据类构造器默认值不引用 companion）。 */
const val BUNDLED_ICON_THEME_SOURCE = "bundled-icon-theme"

@Serializable
data class IconThemeCatalogFile(
    val version: Int = 1,
    val entries: List<IconThemeCatalogEntry> = emptyList(),
)

/**
 * 图标主题登记 + 按需取图。
 *
 * 登记表落盘 `skin_library/icon_themes.json`（原子写；损坏读作空表
 * 并记错重建）。取图只针对当前激活的一套：首次取图时解析该文件
 * 全文为 key->svg 映射并缓存，切换主题或源文件变化时失效；
 * 未激活 / 键缺失 / 文件损坏时返回 null（调用方保留默认图标，
 * 不以空白或他图标冒充）。
 */
object IconThemeRegistry {

    const val FILE_NAME = "icon_themes.json"
    const val MAX_CATALOG_BYTES = 1024L * 1024L

    private val json = JsonUtil.lenientPretty

    fun fileFor(libraryDir: File): File = File(libraryDir, FILE_NAME)

    fun load(libraryDir: File): List<IconThemeCatalogEntry> {
        val file = fileFor(libraryDir)
        if (!file.isFile) return emptyList()
        if (file.length() > MAX_CATALOG_BYTES) {
            DiagLog.w("icon-theme", "catalog_too_large", mapOf("size" to file.length()))
            return emptyList()
        }
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrElse {
            DiagLog.w(
                "icon-theme", "catalog_unreadable",
                mapOf("error" to it.javaClass.simpleName),
            )
            return emptyList()
        }
        return runCatching { json.decodeFromString<IconThemeCatalogFile>(text).entries }
            .getOrElse {
                DiagLog.w(
                    "icon-theme", "catalog_corrupt",
                    mapOf("error" to it.javaClass.simpleName),
                )
                emptyList()
            }
    }

    fun save(libraryDir: File, entries: List<IconThemeCatalogEntry>): Boolean {
        return runCatching {
            AtomicFiles.write(
                fileFor(libraryDir),
                json.encodeToString(IconThemeCatalogFile(entries = entries)),
            )
            true
        }.getOrElse {
            DiagLog.w(
                "icon-theme", "catalog_save_failed",
                mapOf("error" to it.javaClass.simpleName),
            )
            false
        }
    }

    /** 内置图标主题登记（幂等，与 SkinCatalog.seedBundled 同口径）。 */
    fun seedBundled(
        libraryDir: File,
        seeds: List<IconThemeSeed>,
    ): SeedResult {
        val current = load(libraryDir).toMutableList()
        var upserted = 0
        for ((pack, hash) in seeds) {
            val entry = IconThemeCatalogEntry(
                iconThemeId = pack.iconThemeId,
                name = pack.name,
                author = pack.author,
                version = pack.version,
                iconCount = pack.iconCount,
                sourceHash = hash,
                assetPath = pack.assetPath,
            )
            val old = current.firstOrNull { it.iconThemeId == pack.iconThemeId }
            if (old != entry) {
                val idx = current.indexOfFirst { it.iconThemeId == pack.iconThemeId }
                if (idx >= 0) current[idx] = entry else current.add(entry)
                upserted++
            }
        }
        val ids = seeds.map { it.pack.iconThemeId }.toSet()
        val stale = current.filter {
            it.source == BUNDLED_ICON_THEME_SOURCE && it.iconThemeId !in ids
        }
        if (stale.isNotEmpty()) current.removeAll(stale.toSet())
        val saved = save(libraryDir, current)
        return SeedResult(entries = current, upserted = upserted, removed = stale.size, saved = saved)
    }

    data class IconThemeSeed(val pack: IconThemePack, val sourceHash: String)

    data class SeedResult(
        val entries: List<IconThemeCatalogEntry>,
        val upserted: Int,
        val removed: Int,
        val saved: Boolean,
    )

    // ---- 按需取图（单套缓存） ----

    @Volatile
    private var cachedThemeId: String? = null

    @Volatile
    private var cachedIcons: Map<String, String>? = null

    @Volatile
    private var cachedSourceHash: String? = null

    @Volatile
    private var cachedDisabledCategories: Set<String> = emptySet()

    /**
     * 取某键的 SVG（调用方传已读到的文件字节：Store 不直接读 assets，
     * 保持可测；字节超限或解析失败返回 null 并记错，不抛）。
     * 缓存 key = 主题 id + 源哈希；任一变化即重解析。
     */
    @Synchronized
    fun svgFor(iconThemeId: String, sourceHash: String, bytes: ByteArray, key: String): String? {
        if (bytes.size > IconThemeParser.MAX_ICON_THEME_BYTES) {
            DiagLog.w("icon-theme", "theme_too_large", mapOf("id" to iconThemeId))
            return null
        }
        if (cachedThemeId != iconThemeId || cachedSourceHash != sourceHash) {
            val parsed = parseIcons(bytes)
            if (parsed == null) {
                DiagLog.w("icon-theme", "theme_parse_failed", mapOf("id" to iconThemeId))
                return null
            }
            cachedThemeId = iconThemeId
            cachedSourceHash = sourceHash
            cachedIcons = parsed
            cachedDisabledCategories = parseDisabledCategories(bytes)
        }
        // 对端口径：分类禁用时该类槽位回退默认图标，键面与工具栏同口径。
        if (HimeIconTheme.categoryForSlot(key) in cachedDisabledCategories) return null
        return cachedIcons?.get(key)
    }

    /** 清缓存（切换主题 / 登记变化时调；下次取图重解析）。 */
    @Synchronized
    fun clearCache() {
        cachedThemeId = null
        cachedSourceHash = null
        cachedIcons = null
        cachedDisabledCategories = emptySet()
    }

    /** 解析顶层 disabled_categories（内部用；缺失／畸形返回空集）。 */
    private fun parseDisabledCategories(bytes: ByteArray): Set<String> {
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return emptySet()
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return emptySet()
        return (root["disabled_categories"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content }
            ?.toSet()
            ?: emptySet()
    }

    /** 解析全文为 key->svg（内部用；失败返回 null，不抛）。 */
    fun parseIcons(bytes: ByteArray): Map<String, String>? {
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull() ?: return null
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return null
        val icons = root["icons"] as? JsonObject ?: return null
        val out = LinkedHashMap<String, String>(icons.size)
        for ((key, value) in icons) {
            val svg = (value as? JsonPrimitive)?.content ?: continue
            out[key] = svg
        }
        return out.ifEmpty { null }
    }
}
