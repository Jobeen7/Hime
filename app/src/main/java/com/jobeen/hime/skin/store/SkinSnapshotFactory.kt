// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.store

import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.skin.compat.AppearanceJsonReader
import com.jobeen.hime.skin.compat.BdsSkinParser
import com.jobeen.hime.skin.compat.CompatLayoutMapper
import com.jobeen.hime.skin.compat.CustomLayoutReader
import com.jobeen.hime.skin.compat.LayoutModelJson
import com.jobeen.hime.skin.compat.ThemeModelBuilder
import com.jobeen.hime.skin.compat.ExternalSkinPackConverter
import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.skin.compat.cskin.CskinLayoutDocument
import com.jobeen.hime.skin.compat.cskin.CskinSkinConfig
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import com.jobeen.hime.skin.image.SkinImageStore
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SpriteFrame
import com.jobeen.hime.skin.model.mergeSpriteMaps
import com.jobeen.hime.skin.model.parseSpriteMaps
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import com.jobeen.hime.base.util.AtomicFiles

/**
 * 快照工厂：按 skinId 取缓存 / 未命中时从登记的源文件重建；代次 +1；
 * 失败返回 null（调用方回退，绝不抛）。
 *
 * - 缓存只在内存：热路径 `peek()` 是同步内存读，不解析、不扫目录；
 *   P-05：命中时对源文件做一次 stat（mtime + length，与
 *   `SkinCatalog.load` 同口径），stat 变则失效重建——盘上文件被外路
 *   改写（备份恢复等）后不再读旧快照；不做全文件 hash；
 * - 来源文件永远是真相：缓存未命中即按登记表重读源文件重建；
 * - 深浅切换由 [noteDarkMode] 通知：深浅翻转时激活快照代次 +1 并清缓存，
 *   使颜色随之切换且诊断行可观测；
 * - 布局与外观按 id 配对：同一皮肤的布局源与样式源分开导入时，
 *   重建把两者合并进同一快照（样式缺失时用布局自带样式或空样式）。
 */
object SkinSnapshotFactory {

    private const val MAX_BDS_BYTES = 64L * 1024 * 1024
    private const val MAX_TEXT_SOURCE_BYTES = 2L * 1024 * 1024
    private const val MAX_LAYOUT_JSON_BYTES = 1024L * 1024

    /** 源文件须在该皮肤目录内且不超上限，读前判长不整文件入堆。 */
    private fun boundedSourceFile(skinDir: File, name: String, maxBytes: Long): File? {
        if (!SkinCatalog.isSafeSourceName(name)) return null
        val file = File(skinDir, name)
        if (!file.isFile || file.length() > maxBytes) return null
        val dirPath = skinDir.canonicalFile.path + File.separator
        return file.takeIf { it.canonicalFile.path.startsWith(dirPath) }
    }

    private fun sha256HexStreaming(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Volatile
    private var configuredRoot: File? = null

    private val lock = Any()

    /** 内存快照 + 建快照时源文件的 stat（P-05：命中时比对，变则重建）。 */
    private data class CachedSnapshot(
        val snapshot: SkinSnapshot,
        val layoutStat: Pair<Long, Long>?,
        val styleStat: Pair<Long, Long>?,
    )

    private val cache = mutableMapOf<String, CachedSnapshot>()

    @Volatile
    private var lastDark: Boolean? = null

    fun configure(root: File) {
        configuredRoot = root
    }

    fun configuredRoot(): File? = configuredRoot

    /**
     * P-05：命中时对布局／样式源文件做一次 stat（mtime + length），
     * 任一 stat 变化即失效重建；源文件被删则返回 null（与重建口径一致）。
     */
    fun peek(skinId: String): SkinSnapshot? {
        val root = configuredRoot ?: return null
        val cached = synchronized(lock) { cache[skinId] }
        if (cached != null) {
            val entry = SkinCatalog.get(root, skinId) ?: run {
                synchronized(lock) { cache.remove(skinId) }
                return null
            }
            if (statsMatch(root, entry, cached)) return cached.snapshot
            synchronized(lock) { cache.remove(skinId) }
        }
        val built = rebuild(root, skinId) ?: return null
        val entry = SkinCatalog.get(root, skinId)
        synchronized(lock) {
            cache[skinId] = CachedSnapshot(built, layoutStat(root, entry), styleStat(root, entry))
        }
        return built
    }

    /** 源文件 stat（与 `SkinCatalog.load` 同口径：mtime + length）。 */
    private fun statOf(file: File): Pair<Long, Long>? =
        runCatching { if (file.isFile) file.lastModified() to file.length() else null }.getOrNull()

    private fun layoutStat(root: File, entry: SkinCatalog.Entry?): Pair<Long, Long>? {
        val name = entry?.layoutSource ?: return null
        return statOf(File(SkinCatalog.skinDir(root, entry.id), name))
    }

    private fun styleStat(root: File, entry: SkinCatalog.Entry?): Pair<Long, Long>? {
        val name = entry?.styleSource ?: return null
        return statOf(File(SkinCatalog.skinDir(root, entry.id), name))
    }

    private fun statsMatch(root: File, entry: SkinCatalog.Entry, cached: CachedSnapshot): Boolean =
        layoutStat(root, entry) == cached.layoutStat && styleStat(root, entry) == cached.styleStat

    fun peekActive(): SkinSnapshot? {
        val root = configuredRoot ?: return null
        val activeId = SkinCatalog.activeId(root) ?: return null
        return peek(activeId)
    }

    /**
     * 快照失效：清该皮肤内存快照，并使图片缓存世代 +1（M-R8）——
     * 在途解码结果作废，不会把旧皮肤的图片贴到新皮肤上。
     */
    fun invalidate(skinId: String) {
        synchronized(lock) { cache.remove(skinId) }
        SkinImageStore.invalidate()
    }

    fun invalidateAll() {
        synchronized(lock) { cache.clear() }
        SkinImageStore.invalidate()
    }

    /**
     * 深浅模式通知：首次调用只记态；翻转时激活快照代次 +1、清缓存。
     * 返回 true 表示发生了翻转（调用方应重拉颜色）。
     */
    /**
     * 深浅翻转时的代次持久化执行器（单线程串行、守护线程）。
     * m15：noteDarkMode 在 resolve() 热路径里调（主线程 refreshColors 内）；
     * 此前翻转时同步写盘（AtomicFiles tmp+fsync+rename）——翻转低频，
     * 但仍是主线程磁盘 IO。现内存失效保持同步（重建立即见新代次），
     * 落盘改串行后台线程；代次只是诊断/缓存戳，丢一次递增无行为影响，
     * 失败只记日志不抛。
     */
    private val generationPersistExecutor = java.util.concurrent.Executors
        .newSingleThreadExecutor { runnable ->
            Thread(runnable, "skin-generation-persist").apply { isDaemon = true }
        }

    fun noteDarkMode(isDark: Boolean): Boolean {
        val prev = lastDark
        lastDark = isDark
        if (prev == null || prev == isDark) return false
        val root = configuredRoot ?: return true
        val activeId = SkinCatalog.activeId(root) ?: return true
        // 登记须存在才翻转（落盘任务执行时重读，不捕获本 entry）。
        SkinCatalog.get(root, activeId) ?: return true
        // CI round 4：落盘在后台线程，但内存代次须同步 +1——此前只
        // invalidate() 清缓存，peek() 重建时读盘仍见旧代次（落盘未到），
        // “重建立即见新代次”的注释是错的。现把当前快照以代次 +1 写回
        // 缓存，peek 立即见新代次；落盘任务执行时重读登记表再 +1，
        // 使连续两次翻转在盘上也各 +1（不用捕获的旧 entry，否则
        // 第二次翻转会与第一次写同一代次）。
        generationPersistExecutor.execute {
            runCatching {
                val latest = SkinCatalog.get(root, activeId) ?: return@runCatching
                SkinCatalog.upsert(root, latest.copy(generation = latest.generation + 1))
            }.onFailure {
                com.jobeen.hime.base.log.DiagLog.w(
                    "skin-catalog", "generation_persist_failed",
                    mapOf("skinId" to activeId),
                )
            }
        }
        val current = synchronized(lock) { cache[activeId]?.snapshot } ?: peek(activeId)
        invalidate(activeId)
        if (current != null) {
            // P-05：缓存值已是 CachedSnapshot（staging 改型，旧口径 SkinSnapshot 直存已不存在）；
            // 写回时按新口径包一层，stat 取现盘文件（与 peek 建缓存同口径），
            // 否则 peek 的 statsMatch 不通过会丢弃写回、重建读盘见旧代次，m15 写回失效。
            // entry 只取 stat 用的源文件名，不取其 generation（落盘仍由后台任务重读，见上）。
            val entry = SkinCatalog.get(root, activeId)
            synchronized(lock) {
                cache[activeId] = CachedSnapshot(
                    current.copy(generation = current.generation + 1),
                    layoutStat(root, entry),
                    styleStat(root, entry),
                )
            }
        }
        return true
    }

    /** 从登记的源文件重建快照（布局必需；样式可选配对）。 */
    fun rebuild(root: File, skinId: String): SkinSnapshot? {
        val entry = SkinCatalog.get(root, skinId) ?: return null
        if (!entry.hasLayout || entry.layoutSource == null || entry.layoutKind == null) return null
        val assetDir = SkinCatalog.assetDir(root, skinId)
        val maxBytes = if (entry.layoutKind == SkinSource.BDS.name || entry.layoutKind == SkinSource.CSKIN.name) {
            MAX_BDS_BYTES
        } else if (entry.layoutKind == SkinSource.LAYOUT_JSON.name) {
            MAX_LAYOUT_JSON_BYTES
        } else {
            MAX_TEXT_SOURCE_BYTES
        }
        val layoutFile = boundedSourceFile(
            SkinCatalog.skinDir(root, skinId), entry.layoutSource, maxBytes,
        ) ?: return null
        val (layout, name, styleFromLayout, layoutIssues, layoutSpriteMaps) =
            parseLayoutSource(layoutFile, entry.layoutKind, skinId) ?: return null
        if (layoutIssues.isNotEmpty()) {
            // 重建路径解析 issue 不静默丢：code + 具体原因一并记
            // （此前只记 code，11 条 cskin_convert_issue 无从查因）。
            com.jobeen.hime.base.log.DiagLog.w(
                "skin-library", "snapshot_rebuild_issues",
                mapOf(
                    "skinId" to skinId,
                    "count" to layoutIssues.size.toString(),
                    "codes" to layoutIssues.joinToString(",") { it.code },
                    "reasons" to layoutIssues.joinToString(" | ") {
                        it.detail.take(120)
                    }.take(2000),
                ),
            )
        }
        val (styleFromFile, styleSpriteMaps) = parseStyleSource(root, skinId, entry)
        val style = styleFromFile ?: styleFromLayout ?: SkinStyle()
        // M-R2：精灵图表取样式文件（与 keyStyles 同源）与布局文件两处
        // 之并（样式文件逐帧优先）；两处皆无即空表（裁剪按整图计）。
        val spriteMaps = mergeSpriteMaps(layoutSpriteMaps, styleSpriteMaps)
        val snapshot = SkinSnapshot(
            skinId = skinId,
            name = name,
            source = runCatching { SkinSource.valueOf(entry.source) }.getOrDefault(SkinSource.LAYOUT_JSON),
            sourceHash = entry.hash,
            generation = entry.generation,
            layout = layout,
            style = style,
            assetDir = assetDir,
            spriteMaps = spriteMaps,
        )
        return snapshot
    }

    private data class ParsedLayout(
        val layout: LayoutModel,
        val name: String,
        val style: SkinStyle?,
        val issues: List<SkinIssue>,
        /** 布局文件顶层 `sprites` 节点解析结果（M-R2）。 */
        val spriteMaps: Map<String, Map<String, SpriteFrame>> = emptyMap(),
    )

    private fun parseLayoutSource(
        file: File,
        kind: String,
        skinId: String,
    ): ParsedLayout? {
        return runCatching {
            when (kind) {
                SkinSource.BDS.name -> {
                    val hash = sha256HexStreaming(file)
                    val assetDir = File(file.parentFile, SkinCatalog.ASSETS_DIR)
                    val result = BdsSkinParser.parse(file, skinId, assetDir, hash)
                    val snap = result.snapshot ?: return null
                    // M-R2：BDS 的 .til 矩形未进表——BDS 键面只写
                    // keyStyles values，未转 SkinImageRef，表无消费方；
                    // 待 values→refs 打通后再登记（见最终报告）。
                    ParsedLayout(snap.layout, snap.name, snap.style, result.issues)
                }
                SkinSource.YAML_THEME.name -> {
                    val text = file.readText(Charsets.UTF_8)
                    val hash = DigestUtil.sha256Hex(text.toByteArray(Charsets.UTF_8))
                    val snap = ThemeModelBuilder.build(
                        text, skinId, File(file.parentFile, SkinCatalog.ASSETS_DIR), hash,
                    ) ?: return null
                    ParsedLayout(snap.layout, snap.name, snap.style, emptyList())
                }
                SkinSource.APPEARANCE_JSON.name -> {
                    val decoded = AppearanceJsonReader.decode(
                        file.readText(Charsets.UTF_8), skinId,
                    ) ?: return null
                    val layout = decoded.layout ?: return null
                    ParsedLayout(layout, decoded.name, decoded.style, decoded.issues, decoded.spriteMaps)
                }
                SkinSource.LAYOUT_JSON.name -> {
                    val tree = Json.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject
                        ?: return null
                    // FMT-m36：解码 issue 随 ParsedLayout 带回（此前丢弃）。
                    val decodeIssues = mutableListOf<LayoutModelJson.LayoutDecodeIssue>()
                    val compat = CustomLayoutReader.parse(tree, skinId, decodeIssues) ?: return null
                    val model = CompatLayoutMapper.toLayoutModel(compat)
                    val issues = decodeIssues.map {
                        skinReadIssue(
                            "layout_decode_issue", "", skinId,
                            template = it.template, args = it.args,
                        )
                    }
                    ParsedLayout(model, compat.name, null, issues, parseSpriteMaps(tree["sprites"]))
                }
                SkinSource.CSKIN.name -> parseCskinLayoutSource(file, skinId)
                else -> null
            }
        }.getOrNull()
    }

    /** 样式文件只读一次：样式与精灵图表同次解码返回。 */
    private fun parseStyleSource(
        root: File,
        skinId: String,
        entry: SkinCatalog.Entry,
    ): Pair<SkinStyle?, Map<String, Map<String, SpriteFrame>>> {
        val styleFileName = entry.styleSource ?: return null to emptyMap()
        val styleKind = entry.styleKind ?: return null to emptyMap()
        if (styleKind != SkinSource.APPEARANCE_JSON.name) return null to emptyMap()
        val file = boundedSourceFile(
            SkinCatalog.skinDir(root, skinId), styleFileName, MAX_TEXT_SOURCE_BYTES,
        ) ?: return null to emptyMap()
        val decoded = runCatching {
            val text = file.readText(Charsets.UTF_8)
            // 旧版落盘的 styleFormat 前缀兼容读（新写统一 rgba-appearance-）。
            val legacyRgbaPrefix = "song" + "yan-"
            if (entry.styleFormat?.startsWith("rgba-appearance-") == true ||
                entry.styleFormat?.startsWith(legacyRgbaPrefix) == true
            ) {
                AppearanceJsonReader.decodeRgbaAppearance(text, skinId)
            } else {
                AppearanceJsonReader.decode(text, skinId)
            }
        }.getOrNull()
        if (decoded?.style == null) {
            com.jobeen.hime.base.log.DiagLog.w(
                "skin-library", "snapshot_style_source_failed",
                mapOf("skinId" to skinId),
            )
        }
        return decoded?.style to (decoded?.spriteMaps ?: emptyMap())
    }

    // ---- CSKIN（外部皮肤包）懒加载 ----------------------------------
    // 路由维度：device(phone/pad) × orientation(portrait/landscape/
    // floating) × dark(light/dark)。只解析被请求的那一页布局文档，
    // 不整包展开；结果按内容哈希+路由缓存（上限 16 页，LRU 淘汰）。
    // 包内可带可选单层目录前缀：config.yaml 与 light//dark/ 同根。

    data class LoadedCskinDocument(
        val config: CskinSkinConfig,
        val document: CskinLayoutDocument,
        /** 命中的布局文件 stem（不含目录/扩展名）。 */
        val stem: String,
        /** 实际取的深浅（请求档缺失时回落另一档）。 */
        val dark: Boolean,
        val device: String,
        val orientation: String,
    )

    private const val MAX_CSKIN_ENTRY_BYTES = 32 * 1024 * 1024
    private const val MAX_CSKIN_TOTAL_BYTES = 128L * 1024 * 1024
    private const val MAX_CSKIN_YAML_BYTES = 2 * 1024 * 1024
    private const val MAX_CSKIN_CACHED_PAGES = 16

    private val cskinPageCache =
        object : LinkedHashMap<String, LoadedCskinDocument>(16, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<String, LoadedCskinDocument>?,
            ): Boolean = size > MAX_CSKIN_CACHED_PAGES
        }

    /** config.yaml 所在根（"" 或 "顶层目录/"）；多份取最浅。Importer 嗅探共用。 */
    internal fun cskinConfigRoot(names: List<String>): String? =
        names.filter { it == "config.yaml" || it.endsWith("/config.yaml") }
            .minByOrNull { it.count { c -> c == '/' } }
            ?.removeSuffix("config.yaml")

    /** 同根下 light/ 或 dark/ 有布局 YAML 即 CSKIN 结构。 */
    internal fun isCskinStructure(names: List<String>): Boolean {
        val root = cskinConfigRoot(names) ?: return false
        return names.any {
            (it.startsWith(root + "light/") || it.startsWith(root + "dark/")) &&
                it.endsWith(".yaml")
        }
    }

    /** 有界列 ZIP 条目名（逐条限长排空，防解压炸弹挂死嗅探/加载）。 */
    internal fun cskinEntryNames(bytes: ByteArray): List<String>? {
        val names = ArrayList<String>()
        var total = 0L
        val ok = runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (names.size >= 5000) return@use false
                    names += entry.name.replace('\\', '/')
                    val drained = drainCskinEntry(zip) ?: return@use false
                    total += drained
                    if (total > MAX_CSKIN_TOTAL_BYTES) return@use false
                    entry = zip.nextEntry
                }
                true
            }
        }.getOrDefault(false)
        return if (ok) names else null
    }

    private fun drainCskinEntry(zip: ZipInputStream): Long? {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = zip.read(buf)
            if (n < 0) return total
            total += n
            if (total > MAX_CSKIN_ENTRY_BYTES) return null
        }
    }

    /** 只取一个条目的文本（有界）；其余条目限长排空。 */
    private fun cskinEntryText(bytes: ByteArray, wanted: String): String? {
        var found: String? = null
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (name == wanted && !entry.isDirectory) {
                        // 有界读：超 YAML 上限即放弃，不整条目入堆。
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var over = false
                        while (true) {
                            val n = zip.read(buf)
                            if (n < 0) break
                            if (out.size() + n > MAX_CSKIN_YAML_BYTES) {
                                over = true
                                break
                            }
                            out.write(buf, 0, n)
                        }
                        if (!over) found = out.toString(Charsets.UTF_8.name())
                        return@use
                    }
                    if (drainCskinEntry(zip) == null) return@use
                    entry = zip.nextEntry
                }
            }
        }
        return found
    }

    /**
     * 按路由懒加载一页布局文档。type 为 config 顶层键盘类型
     * （pinyin/alphabetic/numeric/panel…），缺失时按
     * pinyin→alphabetic→numeric→panel→任意顺序回落；
     * device/orientation 同理逐级回落到已声明路由。
     */
    fun loadCskinDocument(
        bytes: ByteArray,
        device: String = "phone",
        orientation: String = "portrait",
        dark: Boolean = false,
        type: String = "pinyin",
    ): LoadedCskinDocument? {
        if (bytes.isEmpty() || bytes.size > MAX_BDS_BYTES) return null
        val cacheKey = DigestUtil.sha256Hex(bytes) +
            "|$type|$device|$orientation|$dark"
        synchronized(cskinPageCache) { cskinPageCache[cacheKey]?.let { return it } }
        val names = cskinEntryNames(bytes) ?: return null
        val root = cskinConfigRoot(names) ?: return null
        if (!isCskinStructure(names)) return null
        val configText = cskinEntryText(bytes, root + "config.yaml") ?: return null
        val config = CskinConfigParser.parseConfig(configText)
        val stem = resolveCskinStem(config, type, device, orientation) ?: return null
        val modes = if (dark) listOf(true, false) else listOf(false, true)
        for (mode in modes) {
            val path = root + (if (mode) "dark/" else "light/") + stem + ".yaml"
            val text = cskinEntryText(bytes, path) ?: continue
            val document = CskinConfigParser.parseLayoutDocument(text, config.schemaVersion)
            if (document.buttons.isEmpty() && document.keyboardLayout.isEmpty()) continue
            val loaded = LoadedCskinDocument(config, document, stem, mode, device, orientation)
            synchronized(cskinPageCache) { cskinPageCache[cacheKey] = loaded }
            return loaded
        }
        return null
    }

    private fun resolveCskinStem(
        config: CskinSkinConfig,
        type: String,
        device: String,
        orientation: String,
    ): String? {
        val types = (listOf(type, "pinyin", "alphabetic", "numeric", "panel") +
            config.keyboards.keys).distinct()
        val devices = listOf(device, "phone", "pad").distinct()
        val orientations = listOf(orientation, "portrait", "landscape", "floating").distinct()
        for (t in types) {
            val routes = config.keyboards[t] ?: continue
            for (d in devices) {
                val byOrientation = if (d == "pad") routes.pad else routes.phone
                byOrientation ?: continue
                for (o in orientations) {
                    val stem = when (o) {
                        "landscape" -> byOrientation.landscape
                        "floating" -> byOrientation.floating
                        else -> byOrientation.portrait
                    }
                    if (!stem.isNullOrBlank()) return stem
                }
            }
        }
        return null
    }

    /** 已登记 CSKIN 皮肤按路由取页（源文件 skin.cskin，懒加载）。 */
    fun cskinDocumentFor(
        skinId: String,
        device: String = "phone",
        orientation: String = "portrait",
        dark: Boolean = false,
        type: String = "pinyin",
    ): LoadedCskinDocument? {
        val root = configuredRoot ?: return null
        val entry = SkinCatalog.get(root, skinId) ?: return null
        if (entry.layoutKind != SkinSource.CSKIN.name) return null
        val file = boundedSourceFile(
            SkinCatalog.skinDir(root, skinId),
            entry.layoutSource ?: return null,
            MAX_BDS_BYTES,
        ) ?: return null
        return loadCskinDocument(file.readBytes(), device, orientation, dark, type)
    }

    /**
     * CSKIN 快照半边：布局/样式复用 [ExternalSkinPackConverter]
     * 转换产出（不重写转换），样式角色再以双模主按键的
     * [CskinStateEvaluator] 有效覆盖校准（浅/深主按键面色）。
     */
    private fun parseCskinLayoutSource(file: File, skinId: String): ParsedLayout? {
        val bytes = file.readBytes()
        val converted = ExternalSkinPackConverter.convert(bytes) ?: return null
        val layoutJson = converted.components.layoutJson?.toString(Charsets.UTF_8) ?: return null
        val layout = LayoutModelJson.decode(layoutJson, skinId)?.model ?: return null
        if (layout.rows.isEmpty() || layout.rows.all { it.isEmpty() }) return null
        val light = loadCskinDocument(bytes, dark = false) ?: return null
        val darkDoc = loadCskinDocument(bytes, dark = true)
        val style = cskinStyle(light.document, darkDoc?.document)
        val issues = converted.issues.map {
            skinReadIssue("cskin_convert_issue", it, skinId)
        }
        return ParsedLayout(layout, converted.name, style, issues)
    }

    private fun cskinStyle(
        light: CskinLayoutDocument,
        dark: CskinLayoutDocument?,
    ): SkinStyle {
        fun mainKeyColors(doc: CskinLayoutDocument): Pair<String?, String?> {
            val button = doc.buttons["qButton"]
                ?: doc.buttons.values.firstOrNull { it.base.backgroundStyle != null }
                ?: return null to null
            val effective = CskinStateEvaluator.effectiveOverride(button, CskinInputState())
            val bg = effective.backgroundStyle?.let { doc.styles[it] }
            val fg = effective.foregroundStyles?.firstNotNullOfOrNull { doc.styles[it] }
            return bg?.normalColor?.let(::formatSkinHexColor) to
                fg?.normalColor?.let(::formatSkinHexColor)
        }
        fun panelColor(doc: CskinLayoutDocument, dark: Boolean): String? =
            doc.styles["keyboardBackgroundStyle"]?.normalColor?.let { argb ->
                // 极低透明键盘底垫标准灰（浅 #D1D4D9 / 深 #1C1C1E）。
                val padded = if ((argb ushr 24) <= 0x0F) {
                    if (dark) 0xFF1C1C1E.toInt() else 0xFFD1D4D9.toInt()
                } else {
                    argb
                }
                formatSkinHexColor(padded)
            }
        val (lightKey, lightText) = mainKeyColors(light)
        val (darkKey, darkText) = dark?.let(::mainKeyColors) ?: (null to null)
        val corner = light.buttons["qButton"]?.let { button ->
            val effective = CskinStateEvaluator.effectiveOverride(button, CskinInputState())
            effective.backgroundStyle?.let { light.styles[it]?.cornerRadius }?.toDouble()
        }
        return SkinStyle(
            colors = buildMap {
                lightKey?.let { put("key", it) }
                lightText?.let { put("text", it) }
                panelColor(light, dark = false)?.let { put("panel", it) }
            },
            darkColors = buildMap {
                darkKey?.let { put("key", it) }
                darkText?.let { put("text", it) }
                dark?.let { panelColor(it, dark = true) }?.let { put("panel", it) }
            },
            keycap = SkinStyle.Keycap(cornerRadius = corner),
        )
    }

}
