// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinSnapshot
import com.jobeen.hime.skin.model.SkinSource
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.SkinAction
import java.io.File
import java.security.MessageDigest

/**
 * 皮肤包直读（BDS → [SkinSnapshot]）：读 Info/页面/变体/KEY 几何/图层/切图/背景。
 *
 * 一期范围：布局 + 背景 + 按键图层数据（切图换算为精灵矩形，随快照的
 * keyStyles 表携带，键的 styleRef 指向它）；声音与动画 tween 不做
 * （二期；渲染侧不另建动画/声音渲染器）。
 * 键面图片只落资产文件、不参与一期渲染：快照的键样式表是数据契约，
 * 渲染接线（按键面精灵图）待覆写装配恢复时消费，不在本文件里另起渲染器。
 * 失败返回 null + issue 列表，绝不抛异常、不落盘半成品。
 */
object BdsSkinParser {

    data class Result(val snapshot: SkinSnapshot?, val issues: List<SkinIssue>)

    private val PAGES = linkedMapOf(
        "py_26" to "中文26键",
        "py_9" to "中文九宫格",
        "en_26" to "英文26键",
        "num_9" to "数字",
    )

    private const val MIN_KEYS = 8
    // 像素预算与导入层上限取图片供给的统一常量（S9 分层：导入层拦文件、
    // 解码层拦像素，数字只在一处定义）。
    private const val MAX_EXTRACTED_IMAGES = 64
    private const val MAX_EXTRACTED_BYTES = 32L * 1024 * 1024

    /** 键盘面板尺寸域（与参考实现同口径）。 */
    private const val MIN_PANEL_SIZE = 100f
    private const val MAX_PANEL_SIZE = 4096f

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun parse(
        archiveFile: File,
        skinId: String,
        assetDir: File,
        sourceHash: String,
    ): Result {
        val issues = mutableListOf<SkinIssue>()
        fun issue(code: String, detail: String) {
            if (issues.none { it.code == code && it.detail == detail }) {
                if (issues.size < 50) issues += skinReadIssue(code, detail, skinId)
            }
        }
        val archive = try {
            BdsArchive(archiveFile)
        } catch (e: Exception) {
            return Result(null, listOf(skinReadIssue("invalid_archive", e.message ?: "not a valid skin package", skinId)))
        }
        return try {
            archive.use { zip ->
                parseArchive(zip, skinId, assetDir, sourceHash, issues, ::issue)
            }
        } catch (e: Exception) {
            // 解析期任何抛错（CRC/加密/损坏）都转为整包拒收，绝不抛给调用方。
            runCatching { assetDir.deleteRecursively() }
            Result(null, issues + skinReadIssue("invalid_archive", e.message ?: "skin parse failed", skinId))
        }
    }

    private fun parseArchive(
        zip: BdsArchive,
        skinId: String,
        assetDir: File,
        sourceHash: String,
        issues: MutableList<SkinIssue>,
        issue: (String, String) -> Unit,
    ): Result {
        val info = try {
            zip.text("Info.txt").lineSequence()
                .filter { '=' in it }
                .associate { it.substringBefore('=').trim() to it.substringAfter('=').trim() }
        } catch (_: Exception) {
            issue("info_missing", "Info.txt 缺失，名字回落为皮肤 id")
            emptyMap()
        }
        val name = info["Name"].orEmpty().ifBlank { skinId }.take(120)
        val available = PAGES.keys.filter { page ->
            listOf("light", "dark").any { "$it/port/$page.ini" in zip.entries }
        }
        if ("py_26" !in available && "py_9" !in available) {
            return Result(null, issues + skinReadIssue("no_chinese_page", "此皮肤暂不支持：缺少中文键盘布局", skinId))
        }
        val page = if ("py_26" in available) "py_26" else "py_9"
        val base = readVariant(zip, "light", "port", page, skinId, assetDir, issue)
            ?: readVariant(zip, "dark", "port", page, skinId, assetDir, issue)
            ?: return Result(null, issues + skinReadIssue("no_usable_variant", "无可用的竖屏布局变体", skinId))
        if (base.keys.size < MIN_KEYS) {
            return Result(null, issues + skinReadIssue("too_few_keys", "${PAGES[page]}布局有效按键不足", skinId))
        }
        // 深色背景（有则取，无则回落浅色；深色按键几何与浅色共用同一布局）。
        val darkBackground = readVariantBackground(zip, "dark", "port", page, skinId, assetDir, issue)
        val (rows, keyStyles) = buildRows(base.keys, base.width, issue)
        val layout = LayoutModel(
            layoutId = skinId,
            name = "$name · ${PAGES[page]}",
            rows = rows,
        )
        val style = SkinStyle(
            backgroundImage = base.background,
            darkBackgroundImage = darkBackground,
            keyStyles = keyStyles,
        )
        val snapshot = SkinSnapshot(
            skinId = skinId,
            name = name,
            source = SkinSource.BDS,
            sourceHash = sourceHash,
            generation = 1,
            layout = layout,
            style = style,
            assetDir = assetDir,
        )
        return Result(snapshot, issues)
    }

    private data class PlacedKey(
        val section: String,
        val boxX: Float,
        val boxY: Float,
        val boxW: Float,
        val boxH: Float,
        val label: String,
        val center: String,
        val up: String?,
        val down: String?,
        val left: String?,
        val right: String?,
        val spriteRef: Pair<String, String>?,
    ) {
        fun toLayoutKey(baseWidth: Int, stableId: String, issue: (String, String) -> Unit): LayoutKeyModel {
            return LayoutKeyModel(
                stableId = stableId,
                label = label,
                widthWeight = (boxW * 100.0 / baseWidth).coerceAtLeast(0.1),
                rowSpan = 1,
                alignSpanEnd = false,
                tap = mapAction(center, issue),
                swipeUp = up?.let { mapAction(it, issue) },
                swipeDown = down?.let { mapAction(it, issue) },
                longPress = null,
                swipeLeft = left?.let { mapAction(it, issue) },
                swipeRight = right?.let { mapAction(it, issue) },
                styleRef = spriteRef?.let { stableId },
            )
        }
    }

    private data class VariantLayout(
        val width: Int,
        val height: Int,
        val background: String?,
        val keys: List<PlacedKey>,
    )

    /** 读一个变体（tone/direction/page）：几何 + 背景 + 按键（含图层切图引用）。 */
    private fun readVariant(
        zip: BdsArchive,
        tone: String,
        direction: String,
        page: String,
        skinId: String,
        assetDir: File,
        issue: (String, String) -> Unit,
    ): VariantLayout? {
        val path = "$tone/$direction/$page.ini"
        if (path !in zip.entries) return null
        val reader = ResourceReader(zip, assetDir, skinId, issue)
        val prefix = "$tone/res"
        val css = BdsIni(zip.text("$prefix/default.css"))
        val gen = BdsIni(zip.text("$tone/$direction/gen.ini"))
        val panel = gen["PANEL"]
        val size = floats(panel["SIZE"])
        if (size.size != 2 || !size.all { it in MIN_PANEL_SIZE..MAX_PANEL_SIZE }) {
            issue("bad_panel_size", "$path 键盘尺寸无效")
            return null
        }
        val w = size[0].toInt()
        val h = size[1].toInt()
        val background = run {
            val layers = ids(panel["BACK_STYLE"])
                .mapNotNull { reader.imageRef(prefix, css, it) }
            layers.firstOrNull()?.let { (assetId, _) -> assetId }
                ?: reader.firstPngUnder("$prefix/")
        }
        val data = BdsIni(zip.text(path))
        val placed = mutableListOf<PlacedKey>()
        data.sections.forEach { (section, value) ->
            if (!section.matches(Regex("KEY[0-9]+"))) return@forEach
            val rect = floats(value["VIEW_RECT"])
            if (rect.size != 4 || rect[2] <= 0 || rect[3] <= 0 ||
                rect[0] < 0 || rect[1] < 0 || rect[0] >= w || rect[1] >= h
            ) return@forEach
            val boxW = rect[2].coerceAtMost(w.toFloat())
            val boxH = minOf(rect[3], h - rect[1])
            val center = value["CENTER"].orEmpty()
            if (center.isBlank()) return@forEach
            val up = value["UP"]
            val spriteRef = run {
                val backIds = ids(value["BACK_STYLE"])
                val foreIds = ids(value["FORE_STYLE"])
                (backIds + foreIds).firstNotNullOfOrNull { reader.imageRef(prefix, css, it) }
            }
            placed += PlacedKey(
                section = section,
                boxX = rect[0],
                boxY = rect[1],
                boxW = boxW,
                boxH = boxH,
                label = displayLabel(center, page, up),
                center = center,
                up = up,
                down = value["DOWN"],
                left = value["LEFT"],
                right = value["RIGHT"],
                spriteRef = spriteRef,
            )
        }
        return VariantLayout(w, h, background, placed)
    }

    /** 只读深色背景（不重建布局）：深色变体缺失时返回 null，调用方回落浅色背景。 */
    private fun readVariantBackground(
        zip: BdsArchive,
        tone: String,
        direction: String,
        page: String,
        skinId: String,
        assetDir: File,
        issue: (String, String) -> Unit,
    ): String? {
        val path = "$tone/$direction/$page.ini"
        if (path !in zip.entries) return null
        val reader = ResourceReader(zip, assetDir, skinId, issue)
        val prefix = "$tone/res"
        val css = runCatching { BdsIni(zip.text("$prefix/default.css")) }.getOrNull() ?: return null
        val gen = runCatching { BdsIni(zip.text("$tone/$direction/gen.ini")) }.getOrNull() ?: return null
        val layers = ids(gen["PANEL"]["BACK_STYLE"])
            .mapNotNull { reader.imageRef(prefix, css, it) }
        return layers.firstOrNull()?.first
    }

    /** 资源提取：`.til` 切图换算为精灵矩形；PNG 落资产目录并返回逻辑 id。 */
    private class ResourceReader(
        private val zip: BdsArchive,
        private val assetDir: File,
        private val skinId: String,
        private val issue: (String, String) -> Unit,
    ) {
        private val extracted = linkedMapOf<String, String>()
        private var extractedBytes = 0L

        /** STYLE 层引用的图片：返回（资产逻辑 id，`x,y,w,h` 切图矩形）或 null。 */
        fun imageRef(prefix: String, css: BdsIni, styleId: Int): Pair<String, String>? {
            val value = css["STYLE$styleId"]["NM_IMG"] ?: return null
            val parts = value.split(',')
            if (parts.size < 2) return null
            val name = parts[0].trim()
            val index = parts[1].trim().toIntOrNull() ?: return null
            if (!name.matches(Regex("[A-Za-z0-9_.-]+")) || name == "..") {
                issue("bad_image_ref", "图片引用不合法：$name")
                return null
            }
            val tilPath = "$prefix/$name.til"
            if (tilPath !in zip.entries) return null
            val rect = floats(BdsIni(zip.text(tilPath))["IMG$index"]["SOURCE_RECT"]).map { it.toInt() }
            if (rect.size != 4) return null
            val pngPath = "$prefix/$name.png"
            val assetId = extractPng(pngPath) ?: return null
            val sheet = pngDimensions(zip.read(pngPath))
            if (sheet != null) {
                val (sw, sh) = sheet
                if (rect[0] < 0 || rect[1] < 0 || rect[2] <= 0 || rect[3] <= 0 ||
                    rect[0].toLong() + rect[2] > sw || rect[1].toLong() + rect[3] > sh
                ) {
                    issue("bad_sprite_rect", "已跳过无效切图：$name,$index")
                    return null
                }
            }
            return assetId to rect.joinToString(",")
        }

        /** 首个 PNG（背景回落用）：按名字排序取第一张可提取的。 */
        fun firstPngUnder(prefix: String): String? {
            val candidates = zip.entries.keys.filter { it.startsWith(prefix) && it.endsWith(".png", true) }.sorted()
            for (path in candidates) {
                extractPng(path)?.let { return it }
            }
            return null
        }

        /** PNG 提取并落盘：返回资产逻辑 id（`<skinId>/assets/<file>`，图片存储可解析）。 */
        fun extractPng(path: String): String? {
            extracted[path]?.let { return it }
            if (extracted.size >= MAX_EXTRACTED_IMAGES) {
                issue("too_many_images", "提取图片数超限，已截断")
                return null
            }
            if (path !in zip.entries) {
                issue("missing_resource", "缺少资源：$path")
                return null
            }
            val bytes = zip.read(path) // CRC/加密等完整性失败直接抛（外层转整包拒收）
            val dims = pngDimensions(bytes)
            if (dims == null) {
                issue("bad_image", "图片无效：$path")
                return null
            }
            // S9 导入校验层：只读文件头/字节数，不解像素——单文件 1 MiB、
            // 单边 4096 px、总像素 2400 万，三项任一超限即跳过该图。
            if (bytes.size.toLong() > SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES) {
                issue("image_too_large", "图片文件过大：$path")
                return null
            }
            if (dims.first > SkinImageStoreLogic.MAX_IMPORT_IMAGE_SIDE_PX ||
                dims.second > SkinImageStoreLogic.MAX_IMPORT_IMAGE_SIDE_PX
            ) {
                issue("image_too_large", "图片单边超限：$path")
                return null
            }
            if (dims.first.toLong() * dims.second > SkinImageStoreLogic.MAX_DECODE_PIXELS) {
                issue("image_too_large", "图片尺寸过大：$path")
                return null
            }
            if (extractedBytes + bytes.size > MAX_EXTRACTED_BYTES) {
                issue("too_many_images", "提取图片总量超限，已截断")
                return null
            }
            // 落盘名按包内路径加前缀（light/res/bg.png → light-res-bg.png），
            // 浅/深色同名图不再互相覆盖。
            val fileName = path.replace('/', '-').takeIf {
                it.matches(Regex("[A-Za-z0-9_.-]+")) && it != ".." && it.isNotEmpty()
            } ?: run {
                issue("bad_image_name", "图片名不合法：$path")
                return null
            }
            val dest = File(assetDir, fileName)
            val ok = runCatching {
                assetDir.mkdirs()
                dest.writeBytes(bytes)
                true
            }.getOrDefault(false)
            if (!ok) {
                issue("asset_write_failed", "资产落盘失败：$fileName")
                return null
            }
            extractedBytes += bytes.size
            val assetId = "$skinId/assets/$fileName"
            extracted[path] = assetId
            return assetId
        }
    }

    /**
     * 按 y 分组、按 x 排序后定行列 stableId（`r{row}c{col}`，与行列坐标绑定）；
     * 有图层切图的键同时进 keyStyles 表（键名即 stableId，渲染侧按 styleRef 取）。
     */
    private fun buildRows(
        keys: List<PlacedKey>,
        baseWidth: Int,
        issue: (String, String) -> Unit,
    ): Pair<List<List<LayoutKeyModel>>, Map<String, SkinStyle.KeyFaceStyle>> {
        val keyStyles = mutableMapOf<String, SkinStyle.KeyFaceStyle>()
        val grouped = keys.groupBy { it.boxY.toInt() }.toSortedMap()
        val rows = grouped.values.mapIndexed { rowIdx, rowKeys ->
            rowKeys.sortedBy { it.boxX }.mapIndexed { colIdx, key ->
                val stableId = "r${rowIdx}c${colIdx}"
                key.spriteRef?.let { ref ->
                    keyStyles[stableId] = SkinStyle.KeyFaceStyle(
                        mapOf("image" to ref.first, "sprite" to ref.second),
                    )
                }
                key.toLayoutKey(baseWidth, stableId, issue)
            }
        }
        return rows to keyStyles
    }

    private fun floats(value: String?) =
        value.orEmpty().split(',').mapNotNull { it.trim().toFloatOrNull()?.takeIf(Float::isFinite) }

    private fun ids(value: String?) =
        value.orEmpty().split(',').mapNotNull { it.trim().toIntOrNull()?.takeIf { id -> id > 0 } }.take(20)

    /** PNG 尺寸（IHDR）：非 PNG 或截断返回 null。 */
    fun pngDimensions(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 33) return null
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        if (!bytes.sliceArray(0..7).contentEquals(sig)) return null
        if (bytes.sliceArray(12..15).toString(Charsets.US_ASCII) != "IHDR") return null
        val w = ((bytes[16].toInt() and 0xFF) shl 24) or ((bytes[17].toInt() and 0xFF) shl 16) or
            ((bytes[18].toInt() and 0xFF) shl 8) or (bytes[19].toInt() and 0xFF)
        val h = ((bytes[20].toInt() and 0xFF) shl 24) or ((bytes[21].toInt() and 0xFF) shl 16) or
            ((bytes[22].toInt() and 0xFF) shl 8) or (bytes[23].toInt() and 0xFF)
        if (w <= 0 || h <= 0) return null
        return w to h
    }

    /** 九宫格数字规则：UP 为 2–9 且 CENTER 为单个字母时，键义为该数字。 */
    private fun displayLabel(value: String, page: String, up: String?): String {
        if (page == "py_9" && up?.matches(Regex("[2-9]")) == true && !value.startsWith('F')) return up
        return when (value) {
            "F36" -> "退格"
            "F38" -> "空格"
            "F39" -> "回车"
            "F10" -> "Shift"
            "F1" -> "符号"
            "F6" -> "数字"
            "F15", "F16" -> "中/EN"
            "F4" -> "返回"
            "F62" -> "收起"
            else -> value
        }
    }

    /**
     * 功能码 → 强类型动作（行为映射表）：
     * F36 退格 / F38 空格 / F39 回车 / F10 上档 / F62 收起 / F76·F31 设置 /
     * F15·F16 中英切换；F1/F6/F4 跨页切换一期不支持（目标页未作为独立布局导入），
     * 记 issue 后落为空操作，不静默编造切换目标；未知 F 码同理。
     */
    private fun mapAction(value: String?, issue: (String, String) -> Unit): SkinAction? {
        if (value.isNullOrBlank()) return null
        return when (value) {
            "F36" -> SkinAction.Command(WhitelistAction.DELETE)
            "F38" -> SkinAction.Command(WhitelistAction.SPACE)
            "F39" -> SkinAction.Command(WhitelistAction.ENTER)
            "F10" -> SkinAction.Command(WhitelistAction.MOMENTARY_SHIFT)
            "F62" -> SkinAction.Command(WhitelistAction.DISMISS_KEYBOARD)
            "F76", "F31" -> SkinAction.Command(WhitelistAction.SETTINGS)
            "F15", "F16" -> SkinAction.Command(WhitelistAction.TOGGLE_ASCII_MODE)
            "F1", "F6", "F4" -> {
                issue("page_switch_unsupported", "跨页切换键一期不支持：$value（目标页未导入）")
                SkinAction.Command(WhitelistAction.NONE)
            }
            else -> if (value.matches(Regex("F[0-9]+"))) {
                issue("unmapped_function_key", "未映射的功能键：$value")
                SkinAction.Command(WhitelistAction.NONE)
            } else {
                SkinAction.Text(value)
            }
        }
    }
}
