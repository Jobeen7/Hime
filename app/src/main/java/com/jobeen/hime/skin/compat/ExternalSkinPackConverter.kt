// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.base.util.readCapped

import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.data.merge.LayoutImport
import com.jobeen.hime.engine.event.KeyModifier
import com.jobeen.hime.engine.event.KeyModifiers
import com.jobeen.hime.input.keyboard.key.KeyboardAction
import com.jobeen.hime.skin.compat.cskin.CskinButtonDef
import com.jobeen.hime.skin.compat.cskin.CskinConfigParser
import com.jobeen.hime.skin.icon.HimeIconTheme
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.pack.SkinBundleArchive
import com.jobeen.hime.skin.runtime.CskinInputState
import com.jobeen.hime.skin.runtime.CskinStateEvaluator
import com.jobeen.hime.skin.runtime.KeyVariant
import com.jobeen.hime.skin.runtime.VariantCondition
import java.io.ByteArrayInputStream
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import java.util.zip.ZipInputStream
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 外部皮肤包转换层：吃「单顶层目录 + config.yaml + light/dark
 * 布局 YAML」的外部皮肤包（内容嗅探，不看扩展名），组装现有
 * [SkinBundleArchive.Components]（双模主题 + 图标主题 + 主布局
 * + 按键音），走既有 validate→installer 漏斗，不新造格式、
 * 不新入口。
 *
 * 转换口径：
 * - 主键盘面兼容 layout.json；已声明页面及设备/方向路由保存为
 *   KeyboardSkinDocument，运行时按类型选择对应页面。
 * - 逐键色归并为普通/特殊/重音三档进主题角色，昼夜双模天然
 *   成立；几何数值（圆角/边框宽与色/键距）归并进主题包
 *   geometry 段与边框角色，工具栏图标映射进图标主题工具栏槽，
 *   候选细色进候选角色；逐键外观、字号与基础按压缩放保存到页面样式。
 * - 系统图标名经映射表转自有 Material 图标名，由方案色染色，
 *   昼夜自动跟随；图片前景保留命名子图，仅小型整图兼容图标槽。
 * - 动作逐项对应白名单；不可直译项（深链/短语名/脚本名/浮动
 *   面板/皮肤自有状态等）剔除并登记，绝不静默。
 * - v1 状态写法（notification / uppercasedState* / 条件前景）
 *   与 v2（states / uppercased / capsLocked）双吃归一。
 * - 悬空引用（样式/按键/文件缺失）容错：占位或回落 + 登记，
 *   不崩、不整包拒绝（config 或主布局双模缺失除外）。
 */
object ExternalSkinPackConverter {

    /** 整包上限与整套包导入同口径。 */
    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
    private const val MAX_ENTRIES = 5000
    private const val MAX_TOTAL_BYTES = 128L * 1024 * 1024
    private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
    private const val MAX_LAYOUT_BYTES = 2 * 1024 * 1024
    private const val MAX_ICON_IMAGE_BYTES = 24 * 1024
    private const val MAX_ISSUES = 200

    data class Result(
        val components: SkinBundleArchive.Components,
        /** 缺失/降级登记（去重计数后的人读条目）。 */
        val issues: List<String>,
        val name: String,
        val mainStem: String,
        val rowCount: Int,
        val keyCount: Int,
        val iconCount: Int,
    )

    /** issue 收集器：同类合并计数，上限截断并登记截断本身。 */
    internal class Issues {
        private val counts = LinkedHashMap<String, Int>()
        fun add(issue: String) {
            counts[issue] = (counts[issue] ?: 0) + 1
        }
        fun list(): List<String> {
            val out = counts.entries.map { (k, v) -> if (v > 1) "$k ×$v" else k }
            return if (out.size > MAX_ISSUES) {
                out.take(MAX_ISSUES) + "其余登记条目已截断（共 ${out.size} 类）"
            } else {
                out
            }
        }
    }

    // ---- 内容嗅探 -------------------------------------------------

    /**
     * 内容判定：ZIP 内含 `config.yaml` 且同根下有 light/ 与
     * dark/ 布局 YAML。不看扩展名；整套包（manifest.json）
     * 不命中本判定（嗅探链中整套包在先）。
     */
    fun isExternalPack(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_ARCHIVE_BYTES) return false
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte()) {
            return false
        }
        val names = runCatching { entryNames(bytes) }.getOrNull() ?: return false
        val root = configRoot(names) ?: return false
        val hasLight = names.any { it.startsWith(root + "light/") && it.endsWith(".yaml") }
        val hasDark = names.any { it.startsWith(root + "dark/") && it.endsWith(".yaml") }
        return hasLight && hasDark
    }

    private fun entryNames(bytes: ByteArray): List<String>? {
        val names = ArrayList<String>()
        var drainedTotal = 0L
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (names.size >= MAX_ENTRIES) return null
                names += entry.name.replace('\\', '/')
                // 有界排空：nextEntry 会无界解压丢弃上一条目，高压缩比
                // 条目可挂死嗅探；逐条限长 + 总量预算，超限整包拒绝。
                val drained = drainCapped(zip, MAX_ENTRY_BYTES) ?: return null
                drainedTotal += drained
                if (drainedTotal > MAX_TOTAL_BYTES) return null
                entry = zip.nextEntry
            }
        }
        return names
    }

    /** 有界排空当前条目：返回排空字节数，超 cap 返回 null（不继续读）。 */
    private fun drainCapped(zip: ZipInputStream, cap: Int): Long? {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = zip.read(buf)
            if (n < 0) return total
            total += n
            if (total > cap) return null
        }
    }

    /** config.yaml 所在根（"" 或 "顶层目录/"）；多份取最浅。 */
    private fun configRoot(names: List<String>): String? =
        names.filter { it == "config.yaml" || it.endsWith("/config.yaml") }
            .minByOrNull { it.count { c -> c == '/' } }
            ?.removeSuffix("config.yaml")

    // ---- 解包 -----------------------------------------------------

    private class Pack(
        val root: String,
        val files: Map<String, ByteArray>,
        val names: List<String>,
    ) {
        fun text(path: String): String? =
            files[root + path]?.toString(Charsets.UTF_8)
        fun bytes(path: String): ByteArray? = files[root + path]
        fun exists(path: String): Boolean = names.any { it == root + path }
    }

    private fun unzip(bytes: ByteArray, issues: Issues): Pack? {
        val files = LinkedHashMap<String, ByteArray>()
        val names = ArrayList<String>()
        val seenNames = HashSet<String>()
        var total = 0L
        val ok = runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (names.size >= MAX_ENTRIES) return@use false
                    val name = entry.name.replace('\\', '/')
                    // ZIP names are case-insensitive on common desktop file
                    // systems. Reject aliases rather than silently allowing a
                    // later entry to overwrite the earlier map entry.
                    if (!seenNames.add(name.lowercase())) {
                        issues.add("重复条目拒绝：$name")
                        return@use false
                    }
                    names += name
                    if (!entry.isDirectory && isSafeEntryName(name)) {
                        val data = zip.readCapped(MAX_ENTRY_BYTES)
                        if (data == null) {
                            // 超限即整包拒绝：无界排空是解压炸弹面。
                            issues.add("条目超限拒绝整包：$name")
                            return@use false
                        }
                        total += data.size
                        if (total > MAX_TOTAL_BYTES) return@use false
                        // 只留转换要用的小文件；大图/字体不整读进内存表。
                        if (shouldKeep(name, data.size)) files[name] = data
                    } else if (!entry.isDirectory) {
                        issues.add("不安全条目名拒绝整包：$name")
                        return@use false
                    } else if (drainCapped(zip, MAX_ENTRY_BYTES) == null) {
                        issues.add("目录条目数据超限拒绝整包：$name")
                        return@use false
                    }
                    entry = zip.nextEntry
                }
                true
            }
        }.getOrDefault(false)
        if (!ok) return null
        val root = configRoot(names) ?: return null
        return Pack(root, files, names)
    }

    private fun isSafeEntryName(name: String): Boolean =
        name.isNotBlank() && !name.startsWith("/") &&
            name.split('/').none { it.isBlank() || it == "." || it == ".." } &&
            name.none { it.code < 32 } &&
            !Regex("^[A-Za-z]:").containsMatchIn(name)

    /** 保留：config、双模布局 YAML、音效、字体、resources 图片。 */
    private fun shouldKeep(name: String, size: Int): Boolean {
        // Prefixing the safe ZIP path lets root-level and single-folder packs
        // share the same namespace checks (both are accepted by configRoot).
        val path = "/$name"
        return when {
            path.endsWith("config.yaml") -> size <= MAX_LAYOUT_BYTES
            (path.contains("/light/") || path.contains("/dark/")) &&
                path.endsWith(".yaml") && !path.contains("/resources/") ->
                size <= MAX_LAYOUT_BYTES
            path.contains("/sound/") || path.contains("/sounds/") -> size <= 4 * 1024 * 1024
            path.contains("/fonts/") && path.substringAfterLast('.').lowercase() in setOf("ttf", "otf", "ttc") ->
                size <= 16 * 1024 * 1024
            path.contains("/resources/") && path.endsWith(".png") ->
                size <= com.jobeen.hime.skin.pack.KeyboardSkinDocument.MAX_ASSET_BYTES
            path.contains("/resources/") && path.endsWith(".yaml") -> size <= MAX_LAYOUT_BYTES
            else -> false
        }
    }


    // ---- YAML 节点小工具 ------------------------------------------

    private typealias YMap = Map<String, LayoutImport.YamlNode>

    private fun LayoutImport.YamlNode?.asMap(): YMap? =
        (this as? LayoutImport.MapNode)?.entries?.toMap()

    private fun LayoutImport.YamlNode?.asList(): List<LayoutImport.YamlNode> =
        (this as? LayoutImport.ListNode)?.items ?: emptyList()

    private fun LayoutImport.YamlNode?.scalar(): String? =
        (this as? LayoutImport.Scalar)?.text?.trim()?.takeIf { it.isNotEmpty() }

    private fun YMap?.get(key: String): LayoutImport.YamlNode? = this?.get(key)

    private fun parseYaml(text: String?): YMap? =
        text?.let { ExternalSkinYaml.parseTree(it) }.asMap()

    // ---- 主入口 ---------------------------------------------------

    fun convert(bytes: ByteArray): Result? {
        if (!isExternalPack(bytes)) return null
        val issues = Issues()
        val pack = unzip(bytes, issues) ?: return null
        val configText = pack.text("config.yaml")
        val config = parseYaml(configText) ?: return null
        val cskinConfig = CskinConfigParser.parseConfig(configText)
        val author = (config.get("author").scalar() ?: cskinConfig.author.takeIf { it.isNotBlank() })
            ?.take(64) ?: ""
        val folderName = pack.root.trim('/').substringAfterLast('/')
            .takeIf { it.isNotBlank() && !it.contains('\uFFFD') }
        val name = (config.get("name").scalar() ?: cskinConfig.name.takeIf { it.isNotBlank() })
            ?.take(64)
            ?: folderName?.take(64)
            ?: author.takeIf { it.isNotBlank() }?.let { "$it 皮肤" }
            ?: "外部皮肤"
        val schemaV2 = cskinConfig.schemaVersion >= 2 || config.get("schemaVersion").scalar() == "2"
        issues.add(
            if (schemaV2) "状态写法：v2（states）" else "状态写法：v1（notification）",
        )
        registerExtras(pack, config, issues)

        val stem = mainStem(config) ?: return null
        val lightDoc = parseYaml(pack.text("light/$stem.yaml")) ?: return null
        val darkDoc = parseYaml(pack.text("dark/$stem.yaml"))
        if (darkDoc == null) issues.add("dark 主布局缺失：$stem（深色回落浅色配色）")

        val sounds = ExternalSkinSoundConverter.convert(
            config.get("keySound"),
            pack::bytes,
            issues::add,
        )
        val lightTheme = themeJson(
            name = name, isDark = false, doc = lightDoc,
            soundRefs = sounds.refs, soundActions = sounds.actions, issues = issues,
        )
        val darkTheme = themeJson(
            name = name, isDark = true, doc = darkDoc ?: lightDoc,
            soundRefs = sounds.refs, soundActions = sounds.actions, issues = issues,
        )
        val layout = convertLayout(name, lightDoc, pack, issues)
        val completeSkin = completeKeyboardSkin(name, config, stem, pack, issues)
        val iconJson = iconThemeJson(name, author, layout.icons, issues)
        val components = SkinBundleArchive.Components(
            name = name.take(128),
            lightThemeJson = lightTheme,
            darkThemeJson = darkTheme,
            iconThemeJson = iconJson,
            layoutJson = LayoutModelJson.encode(layout.model).toByteArray(Charsets.UTF_8),
            sounds = sounds.files,
            keyboardSkinJson = completeSkin?.first?.encode(),
            keyboardSkinAssets = completeSkin?.second.orEmpty(),
        )
        return Result(
            components = components,
            issues = issues.list(),
            name = name,
            mainStem = stem,
            rowCount = layout.model.rows.size,
            keyCount = layout.model.rows.sumOf { it.size },
            iconCount = layout.icons.size,
        )
    }

    /** Keep every declared page in one validated document; source scripts are never executed. */
    private fun completeKeyboardSkin(
        name: String, config: YMap, main: String, pack: Pack, issues: Issues,
    ): Pair<com.jobeen.hime.skin.pack.KeyboardSkinDocument, Map<String, ByteArray>>? {
        val declarations = linkedMapOf<String, String>()
        val declaredStems = linkedSetOf(main)
        for ((type, devices) in config) {
            for ((device, orientations) in devices.asMap().orEmpty()) {
                val targetDevice = when (device) {
                    "phone", "iPhone" -> "phone"
                    "pad", "iPad" -> "tablet"
                    else -> continue
                }
                for ((orientation, value) in orientations.asMap().orEmpty()) {
                    if (orientation !in setOf("portrait", "landscape", "floating")) continue
                    val stem = value.scalar() ?: continue
                    declaredStems += stem
                    val targetType = when (type) {
                        "pinyin26", "pinyin_fixed26", "pinyin9" -> "pinyin"
                        "symbolics", "fuhao" -> "symbolic"
                        "emoji", "kaomoji" -> "emojis"
                        "calculator" -> "numeric"
                        "alphabetic26" -> "alphabetic"
                        else -> type
                    }
                    if (!Regex("[A-Za-z0-9_-]{1,64}").matches(targetType)) continue
                    declarations["$targetDevice:$orientation:$targetType"] = stem
                }
            }
        }
        val fontResult = ExternalSkinFonts.parse(config.get("fontFace"), pack::bytes, issues::add)
        val builder = ExternalKeyboardSkinBuilder(pack::bytes, issues::add, fontResult.faces)
        val pages = linkedMapOf<String, com.jobeen.hime.skin.pack.KeyboardSkinPage>()
        val ids = linkedMapOf<String, String>()
        for (stem in declaredStems.take(64)) {
            val light = parseYaml(pack.text("light/$stem.yaml")) ?: run {
                issues.add("键盘页面文件缺失：$stem")
                continue
            }
            val dark = parseYaml(pack.text("dark/$stem.yaml"))
            val model = convertLayout(name, light, pack, issues).model
            val id = "page-${ids.size}"
            if (model.keyCount == 0 || LayoutModelJson.decode(LayoutModelJson.encode(model), id) == null) {
                issues.add("动态集合页面使用 Hime 内置面板回退：$stem（${model.rows.size} 行/${model.keyCount} 键）")
                continue
            }
            pages[id] = builder.page(model, light, dark)
            ids[stem] = id
        }
        val defaultPage = ids[main] ?: return null
        val routes = declarations.mapNotNull { (route, stem) -> ids[stem]?.let { route to it } }.toMap()
        val document = com.jobeen.hime.skin.pack.KeyboardSkinDocument(
            defaultPage, pages, routes, fontFaces = fontResult.faces,
        )
        val assets = (builder.assets + fontResult.assets).filterKeys { it in document.assetReferences() }
        val invalid = document.validate()
        if (invalid.isNotEmpty() || !document.validateAssets(assets)) {
            issues.add("完整皮肤校验失败：${invalid.take(3).joinToString()}；保留基础主题")
            return null
        }
        issues.add("已保留 ${pages.size} 个键盘页面、${routes.size} 条设备方向路由、${assets.size} 张图片")
        return document to assets
    }

    /** 主键盘面：pinyin 手机竖屏优先，逐级回落。 */
    private fun mainStem(config: YMap): String? {
        val types = listOf("pinyin", "pinyin26", "alphabetic", "numeric", "symbolic", "symbolics")
        val devices = listOf("phone", "iPhone", "pad", "iPad")
        for (type in types) {
            val byDevice = config.get(type).asMap() ?: continue
            for (device in devices) {
                val stem = byDevice.get(device).asMap().get("portrait").scalar()
                if (stem != null) return stem
            }
        }
        // 任意类型/设备/方向的第一个声明。
        for ((_, v) in config) {
            val byDevice = v.asMap() ?: continue
            for ((_, dv) in byDevice) {
                val stem = dv.asMap().get("portrait").scalar()
                if (stem != null) return stem
            }
        }
        return null
    }

    private fun registerExtras(pack: Pack, config: YMap, issues: Issues) {
        val rel = pack.names.map { it.removePrefix(pack.root) }
        if (rel.any { it == "demo.png" || it.endsWith("/demo.png") }) {
            issues.add("demo 预览图无包条目，丢弃登记")
        }
        if (rel.any { it.startsWith("jsonnet/") }) {
            val metadataKeys = setOf("name", "author", "description", "schemaVersion", "fontFace", "keySound")
            val referencedStems = config.entries
                .filter { it.key !in metadataKeys }
                .flatMap { (_, devices) ->
                    devices.asMap().orEmpty().filterKeys {
                        it in setOf("phone", "iPhone", "pad", "iPad")
                    }.values.flatMap { orientations ->
                        orientations.asMap().orEmpty()
                            .filterKeys { it in setOf("portrait", "landscape", "floating") }
                            .values.mapNotNull { it.scalar() }
                    }
                }
                .distinct()
            val missing = referencedStems.filter { stem ->
                !pack.exists("light/$stem.yaml")
            }
            if (missing.isNotEmpty()) {
                issues.add(
                    "jsonnet 模板不执行；缺少编译布局输出，相关页面无法导入：" +
                        missing.take(8).joinToString() +
                        if (missing.size > 8) " 等 ${missing.size} 个" else "",
                )
            }
        }
        // Referenced page images are retained by completeKeyboardSkin. Unused
        // animation frames and preview images do not need an installed asset.
    }

    // ---- 按键音 ---------------------------------------------------

    // ---- 配色推导 -------------------------------------------------

    /** 色值：#RRGGBB / #RRGGBBAA（alpha 末尾）/ 缺 # 容错。 */
    internal fun parseColor(raw: String?): Int? {
        var s = raw?.trim() ?: return null
        if (s.startsWith("#")) s = s.substring(1)
        if (!s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return when (s.length) {
            6 -> (0xFF shl 24) or s.toInt(16)
            8 -> {
                val v = s.toLong(16)
                val rgb = (v shr 8).toInt()
                val a = (v and 0xFF).toInt()
                // Transparency is a deliberate part of layered skins, including alpha 0.
                (a shl 24) or rgb
            }
            else -> null
        }
    }

    private fun styleOf(doc: YMap, name: String?): YMap? =
        name?.let { doc.get(it).asMap() }

    private fun geometryColor(doc: YMap, styleName: String?, field: String): Int? =
        parseColor(styleOf(doc, styleName).get(field).scalar())
            ?.takeIf { (it ushr 24) >= 0x10 }

    /** 前景样式名列表（字符串/数组/条件对象三形态归一，取默认支）。 */
    private fun foregroundNames(node: LayoutImport.YamlNode?, issues: Issues): List<String> {
        val out = ArrayList<String>()
        fun addOne(n: LayoutImport.YamlNode?) {
            when {
                n == null -> Unit
                n is LayoutImport.Scalar -> n.scalar()?.let { out += it }
                n is LayoutImport.ListNode -> n.items.forEach { addOne(it) }
                n is LayoutImport.MapNode -> {
                    // 条件前景 {conditionKey, conditionValue, styleName}：
                    // 默认支（false/0）取用，其余支登记。
                    val m = n.asMap() ?: return
                    val value = m.get("conditionValue").scalar()
                    val isDefault = value == null || value == "false" ||
                        value == "0" || value.startsWith("[0")
                    if (isDefault) {
                        addOne(m.get("styleName"))
                    } else {
                        issues.add(
                            "条件前景非默认支登记未生效：" +
                                "${m.get("conditionKey").scalar()}=$value",
                        )
                    }
                }
            }
        }
        addOne(node)
        return out
    }

    private fun foregroundStyles(
        doc: YMap,
        button: YMap,
        issues: Issues,
    ): List<YMap> = foregroundNames(button.get("foregroundStyle"), issues)
        .mapNotNull { name ->
            val style = styleOf(doc, name)
            if (style == null) issues.add("悬空前景样式引用：$name")
            style
        }

    private fun modeOf(values: List<Int>): Int? =
        values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key

    private class Palette(
        val bg: Int, val keyBg: Int, val altBg: Int, val accentBg: Int,
        val keyText: Int, val altText: Int, val accentText: Int,
        val press: Int, val shadow: Int, val divider: Int,
        val candidateText: Int, val candidateComment: Int,
        val candidateLabel: Int, val preferredText: Int?,
        val candidateTextSize: Double?, val enterNeutralBg: Int?,
        val enterNeutralText: Int?, val altTextColor: Int?,
        val iconColor: Int?, val accentIconColor: Int?, val spaceBg: Int?,
        val toolbarIconColor: Int?, val candidateBg: Int?,
        val candidatePressed: Int?, val preferredBg: Int?,
        val preferredComment: Int?, val preferredIndex: Int?,
        val separator: Int?, val borderColor: Int?,
        val altBorderColor: Int?, val accentBorderColor: Int?,
        val cornerRadius: Double?, val borderWidth: Double?,
        val hMargin: Double?, val vMargin: Double?,
    )

    private fun derivePalette(doc: YMap, isDark: Boolean, issues: Issues): Palette {
        val layoutCells = mainCells(doc)
        val buttons = layoutCells.mapNotNull { doc.get(it).asMap() }
            .filter { it.get("action") != null }
        fun isCharKey(b: YMap): Boolean {
            val a = b.get("action")
            return a.asMap()?.get("character") != null
        }
        fun bgOf(b: YMap): Int? =
            geometryColor(doc, b.get("backgroundStyle").scalar(), "normalColor")
        // 字形前景层：只认承载文字/图标的样式，跳过几何装饰层。
        // 外部皮肤系样本把高光描边（micaTapRim，buttonStyleType=geometry）与
        // 径向渐变（micaTapCore）排在前景数组最前，其 normalColor 是
        // 近透明光晕色（如 #8ED8FF18）：混进字色众数或取「首个前景色」
        // 会把键字/回车图标/回车字染成近透明色（云母V2·气浪键字、
        // 云母V2·折光回车图标因此几乎不可见）。几何层的颜色归背景
        // 几何处理，不参与字形色推导。
        fun glyphStylesOf(b: YMap): List<YMap> = foregroundStyles(doc, b, issues)
            .filter { it.get("buttonStyleType").scalar() != "geometry" }
        fun fgColors(b: YMap): List<Int> = glyphStylesOf(b)
            .mapNotNull { parseColor(it.get("normalColor").scalar()) }

        val keyboardBgName = doc.get("keyboardStyle").asMap()
            .get("backgroundStyle").scalar()
            ?: "keyboardBackgroundStyle"
        val charButtons = buttons.filter { isCharKey(it) }
        val sysButtons = buttons.filter { !isCharKey(it) }
        val keyBg = modeOf(charButtons.mapNotNull { bgOf(it) })
            ?: modeOf(buttons.mapNotNull { bgOf(it) })
        val rawBg = geometryColor(doc, keyboardBgName, "normalColor") ?: keyBg
        // 极低透明键盘底（如 #ffffff03/#00000003）垫标准灰，
        // 否则整面透出宿主底、键帽立体感丢失（demo 还原）。
        val bg = rawBg?.let {
            if ((it ushr 24) <= 0x0F) {
                if (isDark) 0xFF1C1C1E.toInt() else 0xFFD1D4D9.toInt()
            } else {
                it
            }
        }
        val altBg = modeOf(sysButtons.mapNotNull { bgOf(it) }.filter { it != keyBg })
            ?: modeOf(sysButtons.mapNotNull { bgOf(it) }) ?: keyBg
        // 回车重音：notification/states 覆盖的背景，或回车键自身异色底。
        val enter = buttons.firstOrNull { it.get("action").scalar() == "enter" }
        var accentBg: Int? = null
        var accentText: Int? = null
        var accentIcon: Int? = null
        var enterNeutralBg: Int? = null
        var enterNeutralText: Int? = null
        if (enter != null) {
            enterNeutralBg = bgOf(enter)
            enterNeutralText = fgColors(enter).firstOrNull()
            for (override in stateOverrides(enter)) {
                val obg = geometryColor(
                    doc, override.get("backgroundStyle").scalar(), "normalColor",
                )
                if (obg != null && obg != enterNeutralBg) {
                    accentBg = obg
                    val overrideGlyphs = foregroundNames(
                        override.get("foregroundStyle"), issues,
                    ).mapNotNull { styleOf(doc, it) }
                        .filter { it.get("buttonStyleType").scalar() != "geometry" }
                    accentText = overrideGlyphs.firstNotNullOfOrNull {
                        parseColor(it.get("normalColor").scalar())
                    }
                    accentIcon = overrideGlyphs.firstNotNullOfOrNull {
                        if (it.get("buttonStyleType").scalar() != "systemImage") null
                        else parseColor(it.get("normalColor").scalar())
                    } ?: accentText
                }
            }
            if (accentBg == null && enterNeutralBg != null &&
                enterNeutralBg != keyBg && enterNeutralBg != altBg
            ) {
                accentBg = enterNeutralBg
                accentText = enterNeutralText
            }
        }
        val candidate = doc.get("candidateStyle").asMap()
            ?: doc.get("horizontalCandidateStyle").asMap()
        val preferred = parseColor(candidate.get("preferredTextColor").scalar())
        if (accentBg == null) accentBg = preferred ?: altBg ?: keyBg
        val keyText = modeOf(charButtons.flatMap { fgColors(it) })
            ?: modeOf(buttons.flatMap { fgColors(it) })
        val altText = modeOf(sysButtons.flatMap { fgColors(it) }) ?: keyText
        if (accentText == null) accentText = altText
        val keyGeoName = charButtons.firstOrNull {
            bgOf(it) == keyBg
        }?.get("backgroundStyle").scalar()
        val press = geometryColor(doc, keyGeoName, "highlightColor") ?: altBg
        val shadow = geometryColor(doc, keyGeoName, "normalLowerEdgeColor") ?: bg
        val divider = geometryColor(doc, keyGeoName, "normalBorderColor") ?: shadow
        val space = buttons.firstOrNull { it.get("action").scalar() == "space" }
        // 副字色：字符键前景中字号最小的 text 样式色。
        val altTextColor = charButtons.flatMap { b ->
            foregroundStyles(doc, b, issues).filter {
                it.get("buttonStyleType").scalar() == "text"
            }
        }.minByOrNull {
            it.get("fontSize").scalar()?.toDoubleOrNull() ?: 99.0
        }?.let { parseColor(it.get("normalColor").scalar()) }
        val iconColor = buttons.flatMap { b ->
            foregroundStyles(doc, b, issues).filter {
                it.get("buttonStyleType").scalar() == "systemImage"
            }
        }.mapNotNull { parseColor(it.get("normalColor").scalar()) }
            .let { modeOf(it) }
        // 工具栏图标色：工具栏声明按钮前景色众数（与键面图标色
        // 分开，样本工具栏金色 ≠ 键面深蓝，混用即工具栏不跟皮肤）。
        val toolbarIconColor = toolbarEntries(doc).flatMap { entry ->
            entry.foregroundNames.mapNotNull { name ->
                parseColor(styleOf(doc, name).get("normalColor").scalar())
            }
        }.let { modeOf(it) }
        // 候选细色：首选底/注释/序号、按压底、分隔线、候选栏底。
        // 只写首选字色不写首选底会让首选字压在候选底上不可见。
        val candidateBg = geometryColor(
            doc,
            doc.get("horizontalCandidatesStyle").asMap()
                .get("backgroundStyle").scalar(),
            "normalColor",
        )
        // 几何归并：逐键背景 geometry 的圆角/边框宽/边距/边框色
        // 取众数（普通键与特殊键分开边框色，回车取自身）。
        fun geoStyles(buttons: List<YMap>): List<YMap> = buttons.mapNotNull {
            styleOf(doc, it.get("backgroundStyle").scalar())
        }.filter { it.get("buttonStyleType").scalar() == "geometry" }
        fun modeDouble(values: List<Double>): Double? =
            values.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        val charGeo = geoStyles(charButtons)
        val sysGeo = geoStyles(sysButtons)
        val allGeo = charGeo + sysGeo
        fun geoNum(styles: List<YMap>, field: String): Double? =
            modeDouble(styles.mapNotNull {
                it.get(field).scalar()?.toDoubleOrNull()
            })
        fun insetNum(styles: List<YMap>, side: String): Double? =
            modeDouble(styles.mapNotNull {
                it.get("insets").asMap().get(side).scalar()?.toDoubleOrNull()
            })
        fun borderOf(styles: List<YMap>): Int? = modeOf(styles.mapNotNull {
            parseColor(it.get("normalBorderColor").scalar())
                ?.takeIf { c -> (c ushr 24) >= 0x10 }
        })
        val enterGeo = enter?.let {
            styleOf(doc, it.get("backgroundStyle").scalar())
        }
        // 图片皮肤（键面为图片、无几何色）等缺源色时按昼夜中性
        // 回落并登记，不冒充推导色。
        val fallback = if (isDark) 0xFF2A2A2A.toInt() else 0xFFF2F2F2.toInt()
        if (bg == null || keyBg == null || keyText == null) {
            issues.add("配色推导缺源色（图片键面/近透明底），缺项按昼夜中性回落登记")
        }
        return Palette(
            bg = bg ?: fallback,
            keyBg = keyBg ?: bg ?: fallback,
            altBg = altBg ?: keyBg ?: fallback,
            accentBg = accentBg ?: fallback,
            keyText = keyText ?: if (isDark) 0xFFEEEEEE.toInt() else 0xFF111111.toInt(),
            altText = altText ?: keyText ?: fallback,
            accentText = accentText ?: fallback,
            press = press ?: fallback,
            shadow = shadow ?: fallback,
            divider = divider ?: fallback,
            candidateText = parseColor(candidate.get("textColor").scalar())
                ?: keyText ?: fallback,
            candidateComment = parseColor(candidate.get("commentColor").scalar())
                ?: altText ?: fallback,
            candidateLabel = parseColor(candidate.get("indexColor").scalar())
                ?: altText ?: fallback,
            preferredText = preferred,
            candidateTextSize = candidate.get("textFontSize").scalar()?.toDoubleOrNull(),
            enterNeutralBg = enterNeutralBg,
            enterNeutralText = enterNeutralText,
            altTextColor = altTextColor,
            iconColor = iconColor,
            accentIconColor = accentIcon,
            spaceBg = space?.let { bgOf(it) },
            toolbarIconColor = toolbarIconColor,
            candidateBg = candidateBg,
            candidatePressed = parseColor(
                candidate.get("highlightBackgroundColor").scalar(),
            ),
            preferredBg = parseColor(
                candidate.get("preferredBackgroundColor").scalar(),
            ),
            preferredComment = parseColor(
                candidate.get("preferredCommentColor").scalar(),
            ),
            preferredIndex = parseColor(
                candidate.get("preferredIndexColor").scalar(),
            ),
            separator = parseColor(candidate.get("separatorColor").scalar()),
            borderColor = borderOf(charGeo),
            altBorderColor = borderOf(sysGeo),
            accentBorderColor = enterGeo?.let {
                parseColor(it.get("normalBorderColor").scalar())
            } ?: borderOf(sysGeo),
            cornerRadius = geoNum(allGeo, "cornerRadius")
                ?: if (allGeo.any {
                    it.get("cornerRadius").scalar() == "half"
                }) 20.0 else null,
            borderWidth = geoNum(allGeo, "borderSize"),
            hMargin = insetNum(allGeo, "left"),
            vMargin = insetNum(allGeo, "top"),
        )
    }

    private fun themeJson(
        name: String,
        isDark: Boolean,
        doc: YMap,
        soundRefs: Map<String, String>,
        soundActions: Map<String, String>,
        issues: Issues,
    ): ByteArray {
        val p = derivePalette(doc, isDark, issues)
        val colors = linkedMapOf<String, Int>(
            "backgroundColor" to p.bg,
            "barColor" to p.bg,
            "keyboardColor" to p.bg,
            "keyBackgroundColor" to p.keyBg,
            "keyTextColor" to p.keyText,
            "candidateTextColor" to p.candidateText,
            "candidateLabelColor" to p.candidateLabel,
            "candidateCommentColor" to p.candidateComment,
            "altKeyBackgroundColor" to p.altBg,
            "altKeyTextColor" to p.altText,
            "accentKeyBackgroundColor" to p.accentBg,
            "accentKeyTextColor" to p.accentText,
            "keyPressHighlightColor" to p.press,
            "keyShadowColor" to p.shadow,
            "popupBackgroundColor" to p.keyBg,
            "popupTextColor" to p.keyText,
            "spaceBarColor" to (p.spaceBg ?: p.keyBg),
            "dividerColor" to p.divider,
            "clipboardEntryColor" to p.altBg,
            "genericActiveBackgroundColor" to p.accentBg,
            "genericActiveForegroundColor" to p.accentText,
        )
        p.preferredText?.let { colors["preferredCandidateTextColor"] = it }
        p.altTextColor?.let { colors["keyAltTextColor"] = it }
        p.iconColor?.let {
            colors["keyIconColor"] = it
            colors["altKeyIconColor"] = it
            colors["backspaceKeyIconColor"] = it
        }
        colors["accentKeyIconColor"] = p.accentIconColor ?: p.accentText
        p.enterNeutralBg?.let { colors["enterKeyNeutralBackgroundColor"] = it }
        p.enterNeutralText?.let { colors["enterKeyNeutralTextColor"] = it }
        colors["enterKeyAccentBackgroundColor"] = p.accentBg
        colors["enterKeyAccentTextColor"] = p.accentText
        // 工具栏/候选细色/边框角色（投影见 ThemePack.EXTRA_COLOR_ROLES）。
        p.toolbarIconColor?.let { colors["toolbarIconColor"] = it }
        p.candidateBg?.let { colors["candidateBackgroundColor"] = it }
        p.candidatePressed?.let { colors["candidatePressedColor"] = it }
        p.preferredBg?.let {
            colors["preferredCandidateBackgroundColor"] = it
        }
        p.preferredComment?.let {
            colors["preferredCandidateCommentColor"] = it
        }
        p.preferredIndex?.let {
            colors["preferredCandidateIndexColor"] = it
        }
        p.separator?.let { colors["candidateSeparatorColor"] = it }
        p.borderColor?.let { colors["keyBorderColor"] = it }
        p.altBorderColor?.let { colors["altKeyBorderColor"] = it }
        p.accentBorderColor?.let { colors["accentKeyBorderColor"] = it }

        val root = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
        root["name"] = JsonPrimitive(name)
        root["isDark"] = JsonPrimitive(isDark)
        root["version"] = JsonPrimitive("2.1")
        for ((k, v) in colors) root[k] = JsonPrimitive(v)
        p.candidateTextSize?.takeIf { it in 8.0..28.0 }?.let {
            root["candidateTextSize"] = JsonPrimitive(it)
        }
        val heightTiers = linkedMapOf<String, JsonPrimitive>()
        heightPercent(doc, landscape = false)?.let {
            heightTiers["heightPercent"] = JsonPrimitive(it)
        }
        heightPercent(doc, landscape = true)?.let {
            heightTiers["heightPercentLandscape"] = JsonPrimitive(it)
        }
        if (heightTiers.isNotEmpty()) root["keyboardHeight"] = JsonObject(heightTiers)
        // 皮肤指定几何（圆角/边框宽/键距，dp；pt 与 dp 同量级直用）。
        val geometry = LinkedHashMap<String, JsonPrimitive>()
        p.cornerRadius?.let { geometry["cornerRadius"] = JsonPrimitive(it) }
        p.borderWidth?.let { geometry["borderWidth"] = JsonPrimitive(it) }
        p.hMargin?.let { geometry["keyHMargin"] = JsonPrimitive(it) }
        p.vMargin?.let { geometry["keyVMargin"] = JsonPrimitive(it) }
        if (geometry.isNotEmpty()) root["geometry"] = JsonObject(geometry)
        if (soundRefs.isNotEmpty() || soundActions.isNotEmpty()) {
            val keySounds = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>()
            keySounds.putAll(soundRefs.mapValues { JsonPrimitive(it.value) })
            if (soundActions.isNotEmpty()) {
                keySounds["actions"] = JsonObject(
                    soundActions.mapValues { JsonPrimitive(it.value) },
                )
            }
            root["keySounds"] = JsonObject(keySounds)
        }
        return JsonObject(root).toString().toByteArray(Charsets.UTF_8)
    }

    /**
     * 声明高度 pt → 屏高百分比。Hime 高度百分比以整屏高为基准
     * （contentHeight = 屏高 × percent/100，App 默认 24、竖屏
     * 滑杆 20–50）；旧换算以 216pt 为 100 写出约 97，键盘铺满
     * 全屏。总高 = 键盘面 + 工具栏 + 预编辑（声明三件套），以
     * 参考屏高 844pt 换算；横屏使用 390pt 短边参考。vh 声明本身
     * 即屏高占比近似（1vh = 屏高 1% 的十分之一口径见样本，
     * 23.7vh≈整键盘高），同理按总高比例折算。结果按方向钳制在
     * 竖屏 20–50、横屏 20–70 域内。
     */
    private fun heightPercent(doc: YMap, landscape: Boolean = false): Double? {
        fun pt(field: String): Double? {
            val raw = doc.get(field).scalar() ?: return null
            val num = raw.removeSuffix("vh").removeSuffix("pt")
                .toDoubleOrNull() ?: return null
            return if (raw.endsWith("vh")) num / 23.7 * 216.0 else num
        }
        val keyboard = pt("keyboardHeight") ?: return null
        val total = keyboard + (pt("toolbarHeight") ?: 0.0) +
            (pt("preeditHeight") ?: 0.0)
        // External .cskin heights are points. Hime consumes a percentage of
        // the current window height, so landscape uses the 390pt short edge
        // reference instead of the portrait 844pt canvas.
        val referenceHeight = if (landscape) 390.0 else 844.0
        val max = if (landscape) 70.0 else 50.0
        val pct = total / referenceHeight * 100.0
        return pct.takeIf { it.isFinite() }?.coerceIn(20.0, max)
    }

    /** v1 notification + v2 states 归一为覆盖对象列表。 */
    private fun stateOverrides(button: YMap): List<YMap> {
        val out = ArrayList<YMap>()
        for (n in button.get("notification").asList()) n.asMap()?.let { out += it }
        button.get("notification").asMap()?.let { out += it }
        for (n in button.get("states").asList()) n.asMap()?.let { out += it }
        return out
    }

    // ---- Cskin 模型复用（解析器 + 状态求值器） ---------------------

    /** LayoutImport.YamlNode → 纯 Map/List/Scalar，喂 CskinConfigParser。 */
    private fun LayoutImport.YamlNode?.toPlainValue(): Any? = when (this) {
        null -> null
        is LayoutImport.Scalar -> text
        is LayoutImport.ListNode -> items.map { it.toPlainValue() }
        is LayoutImport.MapNode -> {
            val out = LinkedHashMap<String, Any?>(entries.size)
            for ((k, v) in entries) out[k] = v.toPlainValue()
            out
        }
    }

    /** 纯 Map/List/Scalar → LayoutImport.YamlNode，回喂 convertAction。 */
    private fun Any?.toYamlNode(): LayoutImport.YamlNode? = when (this) {
        null -> null
        is Map<*, *> -> LayoutImport.MapNode(
            entries.mapNotNull { (k, v) ->
                val key = k?.toString() ?: return@mapNotNull null
                key to (v.toYamlNode() ?: LayoutImport.Scalar(""))
            },
        )
        is List<*> -> LayoutImport.ListNode(mapNotNull { it.toYamlNode() })
        is Boolean -> LayoutImport.Scalar(if (this) "true" else "false")
        else -> LayoutImport.Scalar(toString())
    }

    private fun YMap.toPlainMap(): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>(size)
        for ((k, v) in this) out[k] = v.toPlainValue()
        return out
    }

    /**
     * 把当前按键交给 CskinConfigParser 解析成 [CskinButtonDef]，
     * 供状态求值器补齐 v2 键级 `uppercased` / `capsLocked` / `preediting`
     * 与 `states` 内的动作覆盖；解析失败返回 null（不阻断转换）。
     */
    private fun cskinButtonDef(doc: YMap, cell: String, button: YMap): CskinButtonDef? {
        return runCatching {
            val notifications = LinkedHashMap<String, Map<String, Any?>>()
            for ((k, v) in doc.toPlainMap()) {
                @Suppress("UNCHECKED_CAST")
                val map = v as? Map<String, Any?> ?: continue
                if (map.containsKey("notificationType")) notifications[k] = map
            }
            val plain = button.toPlainMap()
            val schema = if (plain.containsKey("notification")) 1 else 2
            CskinConfigParser.parseButton(cell, plain, notifications, schema)
        }.getOrNull()
    }

    /** 状态求值后的动作节点：仅当状态覆盖真的改写了基础动作时返回。 */
    private fun stateActionNode(
        def: CskinButtonDef?,
        baseAction: Any?,
        state: CskinInputState,
    ): LayoutImport.YamlNode? {
        if (def == null) return null
        val effective = runCatching {
            CskinStateEvaluator.effectiveOverride(def, state).action
        }.getOrNull() ?: return null
        return effective.takeIf { it != baseAction }?.toYamlNode()
    }

    // ---- 布局转换 -------------------------------------------------

    private class LayoutResult(
        val model: LayoutModel,
        val icons: Map<String, String>,
    )

    /** 主布局全部 Cell 名（行式与列式都收）。 */
    private fun mainCells(doc: YMap): List<String> {
        val out = ArrayList<String>()
        fun walk(node: LayoutImport.YamlNode?) {
            when (node) {
                is LayoutImport.ListNode -> node.items.forEach { walk(it) }
                is LayoutImport.MapNode -> {
                    val m = node.asMap() ?: return
                    m.get("Cell").scalar()?.let { out += it }
                    for (key in listOf("HStack", "VStack")) {
                        m.get(key).asMap().get("subviews").asList()
                            .forEach { walk(it) }
                    }
                }
                else -> Unit
            }
        }
        walk(doc.get("keyboardLayout"))
        return out
    }

    private data class Placed(
        val cell: String,
        val width: Double,
        val rowSpan: Int = 1,
        val spanCol: Int? = null,
        val spanColEnd: Int? = null,
        /** Absolute normalized x origin for a source column span. */
        val spanStart: Double? = null,
        val alignSpanEnd: Boolean = false,
    )

    private data class ConvertedRows(
        val rows: List<List<Placed>>,
        /** Normalized model-row height; null means the source declares no useful row sizing. */
        val rowHeightWeights: List<Double>? = null,
    )

    /**
     * 布局树 → 行矩阵。两种实测形态：
     * - 行式：顶层 HStack 列表（26 键等），每栈一行；
     * - 列式：顶层 VStack 列表（九键），每栈一列，列内 Cell/HStack
     *   按高度分数转 rowSpan 拼回行矩阵。
     * 嵌套 stack 递归拍平；悬空 Cell 占位保留几何。
     */
    private fun layoutRows(doc: YMap, issues: Issues): ConvertedRows {
        // A generated skin can wrap the complete keyboard in one root stack object.
        // Strip only structural full-keyboard wrappers; keep the actual row/column stacks.
        var top = doc.get("keyboardLayout").asList().ifEmpty {
            listOfNotNull(doc.get("keyboardLayout").takeIf { it.asMap() != null })
        }
        repeat(8) {
            if (top.size == 1) {
                val root = top.single().asMap()
                val vertical = root.get("VStack").asMap().get("subviews").asList()
                val horizontal = root.get("HStack").asMap().get("subviews").asList()
                val wrappedColumns = vertical.singleOrNull()?.asMap()?.let { nested ->
                    val columns = stackSubviews(nested, "HStack")
                    columns.takeIf { items ->
                        items.isNotEmpty() && items.all { it.asMap()?.get("VStack") != null }
                    }
                }
                when {
                    // Numeric layouts may wrap one HStack of vertical columns in
                    // a full-keyboard VStack. Keep the columns as columns so
                    // their independent segment heights can be aligned globally.
                    wrappedColumns != null -> top = wrappedColumns
                    vertical.isNotEmpty() && vertical.all { it.asMap()?.get("Cell") == null } -> top = vertical
                    horizontal.isNotEmpty() && horizontal.all { it.asMap()?.get("VStack") != null } -> top = horizontal
                }
            }
        }
        if (top.isEmpty()) {
            issues.add("keyboardLayout 缺失或为空")
            return ConvertedRows(emptyList())
        }
        val stacks = top.mapNotNull { it.asMap() }
        val allV = stacks.isNotEmpty() && stacks.all { it.get("VStack") != null }
        return if (allV) columnRows(doc, stacks, issues) else rowRows(doc, top, issues)
    }

    private fun stackSubviews(stack: YMap, kind: String): List<LayoutImport.YamlNode> =
        stack.get(kind).asMap().get("subviews").asList()

    private fun rowRows(
        doc: YMap,
        top: List<LayoutImport.YamlNode>,
        issues: Issues,
    ): ConvertedRows {
        val rows = ArrayList<List<Placed>>()
        val rowHeights = ArrayList<Double?>()
        fun appendRow(cells: List<String>, rowStack: LayoutImport.YamlNode? = null) {
            if (cells.isEmpty()) return
            rows += rowStack?.let { measureTree(doc, it, 1.0) }?.takeIf { it.isNotEmpty() }
                ?: placedRow(doc, cells)
            val row = rowStack.asMap()
            val hstack = row.get("HStack").asMap()
            val styleName = hstack.get("style").scalar()
            rowHeights += sizeFraction(styleOf(doc, styleName).get("size").asMap(), "height")
        }
        fun cellsOf(node: LayoutImport.YamlNode): List<String> {
            val out = ArrayList<String>()
            val m = node.asMap() ?: return out
            m.get("Cell").scalar()?.let { out += it }
            for (kind in listOf("HStack", "VStack")) {
                if (m.get(kind) != null) {
                    for (sub in stackSubviews(m, kind)) out += cellsOf(sub)
                }
            }
            return out
        }
        for (node in top) {
            val m = node.asMap() ?: continue
            when {
                m.get("HStack") != null -> {
                    val cells = stackSubviews(m, "HStack").flatMap { cellsOf(it) }
                    appendRow(cells, node)
                }
                m.get("VStack") != null -> {
                    // 行式中的列栈：逐子项成行拍平登记。
                    issues.add("布局嵌套 VStack 拍平为行")
                    for (sub in stackSubviews(m, "VStack")) {
                        val cells = cellsOf(sub)
                        appendRow(cells, sub)
                    }
                }
                m.get("Cell") != null -> appendRow(cellsOf(node), null)
            }
        }
        return ConvertedRows(rows, normalizeRowHeights(rowHeights))
    }

    /** Source HStack height proportions are per row; missing entries share unclaimed height. */
    private fun normalizeRowHeights(raw: List<Double?>): List<Double>? {
        if (raw.isEmpty()) return null
        val known = raw.filterNotNull().filter { it.isFinite() && it > 0.0 }
        if (known.isEmpty()) return null
        val knownTotal = known.sum()
        val unknownCount = raw.count { it == null }
        val values = if (unknownCount > 0 && knownTotal < 1.0) {
            val remainder = 1.0 - knownTotal
            raw.map { value -> value ?: remainder / unknownCount }
        } else if (unknownCount > 0) {
            // Conflicting/overfull declarations cannot identify the missing row heights.
            // Uniform fallback preserves a usable keyboard and avoids zero-height rows.
            return List(raw.size) { 1.0 / raw.size }
        } else {
            raw.map { it ?: return null }
        }
        val total = values.sum().takeIf { it.isFinite() && it > 0.0 } ?: return null
        return values.map { it / total }
    }

    private fun columnRows(
        doc: YMap,
        columns: List<YMap>,
        issues: Issues,
    ): ConvertedRows {
        // 每列：(行段列表, 列宽分数)。行段 = (cells, 高度分数)。
        data class Segment(val cells: List<String>, val height: Double?)
        val colSegments = ArrayList<List<Segment>>()
        val colWidths = ArrayList<Double?>()
        for (col in columns) {
            val styleName = col.get("VStack").asMap().get("style").scalar()
            colWidths += sizeFraction(styleOf(doc, styleName).get("size").asMap(), "width")
            val segments = ArrayList<Segment>()
            for (sub in stackSubviews(col, "VStack")) {
                val m = sub.asMap() ?: continue
                when {
                    m.get("Cell") != null -> {
                        val cell = m.get("Cell").scalar() ?: continue
                        val h = sizeFraction(
                            doc.get(cell).asMap().get("size").asMap(), "height",
                        )
                        segments += Segment(listOf(cell), h)
                    }
                    m.get("HStack") != null -> {
                        val cells = stackSubviews(m, "HStack")
                            .mapNotNull { it.asMap().get("Cell").scalar() }
                        if (cells.isNotEmpty()) segments += Segment(cells, null)
                    }
                    m.get("VStack") != null -> {
                        issues.add("列式布局内嵌 VStack 拍平")
                        for (inner in stackSubviews(m, "VStack")) {
                            inner.asMap().get("Cell").scalar()?.let {
                                segments += Segment(listOf(it), null)
                            }
                        }
                    }
                }
            }
            colSegments += segments
        }
        // Resolve every column in the same 0..1 vertical space first. A local
        // minimum is not a row unit: [3/4, unspecified] must occupy [3, 1]
        // rows beside four equal cells, rather than two one-row cells.
        fun heightsOf(segments: List<Segment>): List<Double> {
            val known = segments.mapNotNull { it.height }.filter { it > 0 }
            val remaining = (1.0 - known.sum()).coerceAtLeast(0.0)
            val unknownCount = segments.count { it.height == null }
            val heights = segments.map { seg ->
                seg.height ?: if (remaining > 0.0 && unknownCount > 0) {
                    remaining / unknownCount
                } else {
                    1.0 / segments.size.coerceAtLeast(1)
                }
            }
            val total = heights.sum().takeIf { it > 0.0 } ?: 1.0
            return heights.map { it / total }
        }
        val boundaries = colSegments.map { segments ->
            var position = 0.0
            listOf(0.0) + heightsOf(segments).map { height ->
                position += height
                position.coerceAtMost(1.0)
            }
        }
        val cuts = boundaries.flatten().sorted().fold(ArrayList<Double>()) { out, value ->
            if (out.isEmpty() || kotlin.math.abs(out.last() - value) > 0.000001) out += value
            out
        }
        val totalRows = cuts.size - 1
        if (totalRows <= 0) return ConvertedRows(emptyList())
        if (totalRows > 64) {
            issues.add("列式布局垂直分段超过 64，保留前 64 行")
        }
        fun rowFor(boundary: Double): Int = cuts.indices.minByOrNull {
            kotlin.math.abs(cuts[it] - boundary)
        } ?: 0
        // 列宽：声明分数优先，余量均分给未声明列。
        val knownWidth = colWidths.filterNotNull().sum()
        val unknownCols = colWidths.count { it == null }
        val widths = colWidths.map {
            it ?: if (unknownCols > 0) {
                (1.0 - knownWidth).coerceAtLeast(0.1) / unknownCols
            } else {
                1.0 / columns.size
            }
        }
        val rows = Array(totalRows) { ArrayList<Placed>() }
        // Keep the source's absolute column origins.  spanCol counts ordinary
        // keys in the destination row and cannot distinguish two columns when
        // every key in that row spans multiple rows.  Widths may be overfull
        // (some cskin files use design-space fractions which sum above 1), so
        // normalize against the actual resolved total rather than clipping the
        // individual declarations.
        val columnStarts = widths.runningFold(0.0) { acc, width -> acc + width }
        for ((ci, segments) in colSegments.withIndex()) {
            for ((si, seg) in segments.withIndex()) {
                val row = rowFor(boundaries[ci][si])
                val span = (rowFor(boundaries[ci][si + 1]) - row).coerceAtLeast(1)
                if (row >= totalRows) break
                val cellWidths = seg.cells.map { cell ->
                    sizeFraction(doc.get(cell).asMap().get("size").asMap(), "width")
                }
                val known = cellWidths.filterNotNull().sum()
                val unknown = cellWidths.count { it == null }
                val fallbackCellWidth = if (unknown > 0) {
                    (1.0 - known).coerceAtLeast(0.05) / unknown
                } else {
                    1.0 / seg.cells.size.coerceAtLeast(1)
                }
                val resolvedCellWidths = cellWidths.map { it ?: fallbackCellWidth }
                for ((ki, cell) in seg.cells.withIndex()) {
                    val frac = resolvedCellWidths[ki]
                    rows[row] += Placed(
                        cell = cell,
                        width = widths[ci] * frac,
                        rowSpan = span,
                        // BaseKeyboard inserts a spacer before this many ordinary
                        // keys; explicit end alignment follows rows whose key
                        // counts differ (for example a tall right-hand return key).
                        spanCol = if (span > 1) rows[row].count { it.rowSpan <= 1 } else null,
                        spanColEnd = if (span > 1) rows[row].count { it.rowSpan <= 1 } + 1 else null,
                        spanStart = if (span > 1) {
                            val cellPrefix = resolvedCellWidths.take(ki).sum()
                            (columnStarts[ci] + widths[ci] * cellPrefix)
                                .takeIf { it.isFinite() }
                        } else {
                            null
                        },
                        alignSpanEnd = span > 1 && ci == columns.lastIndex && ki == seg.cells.lastIndex,
                    )
                }
            }
        }
        val normalizedRows = rows.map { row ->
            // Mirror LayoutKeyDefBuilder: weights below one keep their absolute
            // board fractions; an overfull row is divided by its total. Use
            // the converter's final per-key clamp while calculating that total.
            val rowDivisor = row.sumOf { it.width.coerceIn(0.01, 1.0) }.coerceAtLeast(1.0)
            row.map { placed ->
                placed.copy(
                    spanCol = if (placed.alignSpanEnd) null else placed.spanCol,
                    spanColEnd = if (placed.alignSpanEnd) null else placed.spanColEnd,
                    spanStart = placed.spanStart?.div(rowDivisor)?.coerceIn(0.0, 1.0),
                )
            }
        }.filter { it.isNotEmpty() }
        val intervalWeights = cuts.zipWithNext { start, end -> end - start }
            .take(normalizedRows.size)
        val weightTotal = intervalWeights.sum()
        return ConvertedRows(
            rows = normalizedRows,
            rowHeightWeights = intervalWeights.takeIf { it.size == normalizedRows.size && weightTotal > 0.0 }
                ?.map { it / weightTotal },
        )
    }

    /** size.width/height 分数：{percentage:x} / "a/b" / 数值(≤1 分数，>1 为 pt 忽略)。 */
    private fun sizeFraction(size: YMap?, field: String): Double? {
        val node = size.get(field) ?: return null
        node.asMap().get("percentage").scalar()?.toDoubleOrNull()?.let {
            return it.takeIf { v -> v.isFinite() && v > 0 }
        }
        val s = node.scalar() ?: return null
        if (s.contains('/')) {
            val parts = s.split('/')
            val a = parts.getOrNull(0)?.toDoubleOrNull()
            val b = parts.getOrNull(1)?.toDoubleOrNull()
            if (a != null && b != null && b != 0.0) {
                return (a / b).takeIf { it.isFinite() && it > 0 }
            }
            return null
        }
        val v = s.toDoubleOrNull() ?: return null
        return v.takeIf { it.isFinite() && it > 0 && it <= 1.0 }
    }

    /**
     * True recursive measure of a layout tree: nested stacks share their
     * parent's width by declared size fractions, remainder split equally.
     * Depth and node count are bounded; leaves keep absolute fractions.
     */
    private fun measureTree(
        doc: YMap, node: LayoutImport.YamlNode, total: Double, depth: Int = 0,
    ): List<Placed> {
        if (depth > 32 || total <= 0.0) return emptyList()
        val m = node.asMap() ?: return emptyList()
        m.get("Cell").scalar()?.let { return listOf(Placed(it, total)) }
        for (kind in listOf("HStack", "VStack")) {
            val stack = m.get(kind).asMap() ?: continue
            val subs = stack.get("subviews").asList()
            if (subs.isEmpty()) return emptyList()
            fun declared(sub: LayoutImport.YamlNode): Double? {
                val sm = sub.asMap() ?: return null
                sm.get("Cell").scalar()?.let { cell ->
                    return sizeFraction(doc.get(cell).asMap().get("size").asMap(), "width")
                }
                for (k in listOf("HStack", "VStack")) {
                    val styleName = sm.get(k).asMap().get("style").scalar()
                    sizeFraction(styleOf(doc, styleName).get("size").asMap(), "width")
                        ?.let { return it }
                }
                return null
            }
            val widths = subs.map(::declared)
            val known = widths.filterNotNull().sum()
            val unknown = widths.count { it == null }
            val out = ArrayList<Placed>()
            for ((i, sub) in subs.withIndex()) {
                val share = widths[i] ?: if (unknown > 0) {
                    (1.0 - known).coerceAtLeast(0.02) / unknown
                } else {
                    1.0 / subs.size
                }
                out += measureTree(doc, sub, total * share, depth + 1)
                if (out.size > 128) break
            }
            return out.take(128)
        }
        return emptyList()
    }

    private fun placedRow(doc: YMap, cells: List<String>): List<Placed> {
        val widths = cells.map { cell ->
            sizeFraction(doc.get(cell).asMap().get("size").asMap(), "width")
        }
        val known = widths.filterNotNull().sum()
        val unknown = widths.count { it == null }
        val placed = cells.mapIndexed { i, cell ->
            val w = widths[i] ?: if (unknown > 0) {
                (1.0 - known).coerceAtLeast(0.02) / unknown
            } else {
                1.0 / cells.size
            }
            Placed(cell, w)
        }
        // 行宽归一到 ≤1（布局模型口径），比例不变。
        val sum = placed.sumOf { it.width }
        return if (sum > 1.0) {
            placed.map { it.copy(width = it.width / sum) }
        } else {
            placed
        }
    }

    /** 工具栏声明条目：动作节点 + 前景样式名列表。 */
    private data class ToolbarEntry(
        val action: LayoutImport.YamlNode?,
        val foregroundNames: List<String>,
    )

    /**
     * 工具栏声明收集：toolbarLayout 单元格（集合单元格读其
     * dataSource 条目：action + label/styleName）优先；无声明时
     * 退到文档内 toolbar*Button 对象。工具栏按钮集/顺序仍走
     * Hime 固定池，声明只供图标与图标色（见 [toolbarSlotFor]）。
     */
    private fun toolbarEntries(doc: YMap): List<ToolbarEntry> {
        val out = ArrayList<ToolbarEntry>()
        val issues = Issues()
        fun entryOf(button: YMap?) {
            if (button == null) return
            val type = button.get("type").scalar()
            if (type != null && button.get("action") == null) {
                // 集合单元格：数据源条目逐项（滑动工具栏等）。
                val sourceName = button.get("dataSource").scalar()
                for (node in doc.get(sourceName ?: "").asList()) {
                    val item = node.asMap() ?: continue
                    val styleName = item.get("styleName").scalar()
                    val labelButton = item.get("label").scalar()
                        ?.let { doc.get(it).asMap() }
                    val fg = foregroundNames(
                        styleOf(doc, styleName).get("foregroundStyle"),
                        issues,
                    ).ifEmpty {
                        foregroundNames(
                            labelButton.get("foregroundStyle"), issues,
                        )
                    }
                    out += ToolbarEntry(item.get("action"), fg)
                }
                return
            }
            out += ToolbarEntry(
                button.get("action"),
                foregroundNames(button.get("foregroundStyle"), issues),
            )
        }
        fun walk(node: LayoutImport.YamlNode?) {
            when (node) {
                is LayoutImport.ListNode -> node.items.forEach { walk(it) }
                is LayoutImport.MapNode -> {
                    val m = node.asMap() ?: return
                    m.get("Cell").scalar()?.let { entryOf(doc.get(it).asMap()) }
                    for (key in listOf("HStack", "VStack")) {
                        m.get(key).asMap().get("subviews").asList()
                            .forEach { walk(it) }
                    }
                }
                else -> Unit
            }
        }
        walk(doc.get("toolbarLayout"))
        if (out.isEmpty()) {
            for ((key, node) in doc) {
                if (key.startsWith("toolbar") && key.endsWith("Button")) {
                    entryOf(node.asMap())
                }
            }
        }
        return out
    }

    /** 工具栏动作 → Hime 图标槽位（固定池/固定槽候选表同名）。 */
    private fun toolbarSlotFor(action: LayoutImport.YamlNode?): String? {
        action.scalar()?.let { name ->
            return when (name) {
                "dismissKeyboard" -> "system.hide_keyboard"
                "settings" -> "toolbar.settings_ime"
                "nextKeyboard" -> "toolbar.switch_input_method"
                else -> null
            }
        }
        val m = action.asMap() ?: return null
        m.get("keyboardType").scalar()?.let { type ->
            return when (type) {
                "emojis", "emoji" -> "keys.emoji"
                "symbolic", "symbolics" -> "keys.symbols"
                "numeric" -> "keys.numpad"
                "panel" -> "toolbar.more"
                else -> null
            }
        }
        if (m.get("floatKeyboardType") != null) return "toolbar.more"
        val shortcut = m.get("shortcut").scalar()
            ?: m.get("shortcutCommand").scalar()
        return when (shortcut) {
            "#copy" -> "text_editor.copy"
            "#paste" -> "text_editor.paste"
            "#cut" -> "text_editor.cut"
            "#selectText" -> "text_editor.select_all"
            "#showPasteboardView" -> "toolbar.clipboard"
            "#showPhraseView" -> "keys.quickphrase"
            "#RimeSwitcher", "#方案切换" -> "toolbar.rime_schema_menu"
            "#undo" -> "toolbar.undo"
            "#redo" -> "toolbar.redo"
            "#keyboardMenu" -> "toolbar.more"
            "#toggleScriptView", "#toggleCommandView" -> "toolbar.js_tools"
            "#简繁切换" -> "toolbar.chinese_conversion.traditional"
            else -> null
        }
    }

    /**
     * 工具栏声明图标并入图标主题：systemImage 经映射表、fileImage
     * 转 data URI；槽位已占不覆盖（键面标准槽优先）。返回映射数。
     */
    private fun mergeToolbarIcons(
        doc: YMap,
        pack: Pack,
        icons: MutableMap<String, String>,
        issues: Issues,
    ): Int {
        var mapped = 0
        for (entry in toolbarEntries(doc)) {
            val slot = toolbarSlotFor(entry.action) ?: continue
            if (slot in icons) continue
            for (name in entry.foregroundNames) {
                val style = styleOf(doc, name) ?: continue
                val value = when (style.get("buttonStyleType").scalar()) {
                    "systemImage" -> systemImageName(
                        style.get("systemImageName"),
                    )?.let { mapSystemImage(it) }
                    "fileImage" -> {
                        val file = style.get("normalImage").asMap()
                            .get("file").scalar()
                            ?: style.get("normalImage").scalar()
                        val data = file?.let {
                            pack.bytes("light/resources/$it.png")
                                ?: pack.bytes("dark/resources/$it.png")
                        }
                        data?.let {
                            runCatching {
                                "data:image/png;base64," +
                                    AndroidBase64Codec.encodeToString(it)
                            }.getOrNull()
                        }?.takeIf { it.length <= HimeIconTheme.MAX_VALUE_CHARS }
                    }
                    else -> null
                }
                if (value != null) {
                    icons[slot] = value
                    mapped++
                    break
                }
            }
        }
        if (mapped == 0 && toolbarEntries(doc).isNotEmpty()) {
            issues.add("工具栏声明图标无可映射槽位，工具栏保持默认图标")
        }
        return mapped
    }

    private fun convertLayout(
        name: String,
        doc: YMap,
        pack: Pack,
        issues: Issues,
    ): LayoutResult {
        val icons = LinkedHashMap<String, String>()
        val convertedRows = layoutRows(doc, issues)
        val rows = convertedRows.rows.take(64).map { row ->
            row.take(128).map { placed ->
                convertKey(placed, doc, pack, icons, issues)
            }
        }.filter { it.isNotEmpty() }
        mergeToolbarIcons(doc, pack, icons, issues)
        val model = LayoutModel(
            layoutId = "external-main",
            name = name,
            rows = rows,
            heightPercent = heightPercent(doc, landscape = false),
            heightPercentLandscape = heightPercent(doc, landscape = true),
            rowHeightWeights = convertedRows.rowHeightWeights?.take(rows.size)
                ?.takeIf { it.size == rows.size },
        )
        return LayoutResult(model, icons)
    }

    private fun convertKey(
        placed: Placed,
        doc: YMap,
        pack: Pack,
        icons: MutableMap<String, String>,
        issues: Issues,
    ): LayoutKeyModel {
        val button = doc.get(placed.cell).asMap()
        if (button == null) {
            issues.add("悬空按键引用占位：${placed.cell}")
            return LayoutKeyModel(
                stableId = stableId(placed.cell), label = "",
                widthWeight = placed.width, rowSpan = placed.rowSpan,
                alignSpanEnd = placed.alignSpanEnd,
                spanCol = placed.spanCol, spanColEnd = placed.spanColEnd,
                spanStart = placed.spanStart,
                tap = SkinAction.Command(WhitelistAction.NONE),
                swipeUp = null, swipeDown = null, longPress = null,
            )
        }
        if (button.get("type") != null && button.get("action") == null) {
            // 符号集合（九键/数字左竖栏）写规范 stableId，运行时
            // 按此识别并建成侧栏喂符号项；其余集合类占位登记。
            val collectionId = when (button.get("type").scalar()) {
                "t9Symbols" -> "t9SymbolsCollection"
                "numericSymbols" -> "numericSymbolsCollection"
                else -> null
            }
            if (collectionId == null) {
                issues.add("集合类单元格无对应消费，占位：${placed.cell}（${button.get("type").scalar()}）")
            }
            return LayoutKeyModel(
                stableId = collectionId ?: stableId(placed.cell), label = "",
                widthWeight = placed.width, rowSpan = placed.rowSpan,
                alignSpanEnd = placed.alignSpanEnd,
                spanCol = placed.spanCol, spanColEnd = placed.spanColEnd,
                spanStart = placed.spanStart,
                tap = SkinAction.Command(WhitelistAction.NONE),
                swipeUp = null, swipeDown = null, longPress = null,
            )
        }
        val styles = foregroundStyles(doc, button, issues)
        // 状态求值（v2 键级 uppercased / capsLocked / preediting 与 states 内动作覆盖）
        val cskinDef = cskinButtonDef(doc, placed.cell, button)
        val baseActionPlain = button.get("action").toPlainValue()
        val uppercasedStateAction = stateActionNode(
            cskinDef, baseActionPlain, CskinInputState(uppercased = true, hasText = true),
        )
        val capsLockedStateAction = stateActionNode(
            cskinDef, baseActionPlain, CskinInputState(capsLocked = true, hasText = true),
        )
        val preeditStateAction = stateActionNode(
            cskinDef, baseActionPlain, CskinInputState(preediting = true, hasText = true),
        )
        val textStyles = styles.filter {
            it.get("buttonStyleType").scalar() == "text" &&
                !it.get("text").scalar().isNullOrBlank() &&
                it.get("text").scalar() != "\$returnKeyType"
        }
        // 主字 = 字号最大 text；副字 = 其余最小字号 text。
        val mainText = textStyles.maxByOrNull {
            it.get("fontSize").scalar()?.toDoubleOrNull() ?: 0.0
        }
        // 下角标多文本不丢：其余 text 按字号升序拼接进单槽。
        val secondary = textStyles.filter { it !== mainText }
            .sortedBy { it.get("fontSize").scalar()?.toDoubleOrNull() ?: 99.0 }
            .mapNotNull { it.get("text").scalar()?.takeIf { t -> t.isNotBlank() } }
            .distinct().joinToString(" ").ifBlank { null }
        val tap = convertAction(button.get("action"), issues)
            ?: SkinAction.Command(WhitelistAction.NONE)
        var label = mainText?.get("text").scalar() ?: ""
        if (label.isEmpty()) {
            label = when (tap) {
                is SkinAction.Text -> tap.value
                is SkinAction.Command ->
                    if (tap.action == WhitelistAction.SYMBOL) tap.value ?: "" else ""
                else -> ""
            }
        }
        // 图标：systemImage/fileImage/assetImage 前景 → 槽位。
        var iconSlot: String? = null
        for (style in styles) {
            when (style.get("buttonStyleType").scalar()) {
                "systemImage" -> {
                    val rawName = systemImageName(style.get("systemImageName"))
                    val mapped = rawName?.let { mapSystemImage(it) }
                    if (rawName != null && mapped == null) {
                        issues.add("系统图标名未映射：$rawName")
                    }
                    if (mapped != null) {
                        iconSlot = assignIconSlot(
                            placed.cell, tap, mapped, icons,
                        )
                    }
                }
                "fileImage" -> {
                    // Atlas frames are retained by ExternalKeyboardSkinBuilder.
                    // Encoding the complete atlas per key is both wrong visually
                    // and expensive for large skins with hundreds of image keys.
                    val image = style.get("normalImage").asMap()
                    val frame = image.get("image").scalar()
                    if (frame != null && frame != "default") continue
                    val file = style.get("normalImage").asMap().get("file").scalar()
                        ?: style.get("normalImage").scalar()
                    val data = file?.let {
                        pack.bytes("light/resources/$it.png")
                            ?: pack.bytes("dark/resources/$it.png")
                    }
                    if (file != null && data == null) {
                        issues.add("图片前景文件缺失或超限：$file")
                    }
                    if (data != null && data.size <= MAX_ICON_IMAGE_BYTES) {
                        val uri = runCatching {
                            "data:image/png;base64," +
                                AndroidBase64Codec.encodeToString(data)
                        }.getOrNull()
                        if (uri != null && uri.length <= HimeIconTheme.MAX_VALUE_CHARS) {
                            iconSlot = assignIconSlot(
                                placed.cell, tap, uri, icons,
                            )
                        } else {
                            // Complete page rendering owns this image even when
                            // the optional legacy icon representation is too big.
                        }
                    }
                }
                "assetImage" -> {
                    val asset = style.get("assetImageName").scalar()
                    // 内置中英状态图 → 文字标签回落。
                    if (label.isEmpty()) {
                        label = when {
                            asset?.contains("english", true) == true -> "En"
                            asset?.contains("chinese", true) == true -> "中"
                            else -> label
                        }
                    }
                    issues.add("assetImage 内置图以文字回落：$asset")
                }
                "geometry" -> Unit // 前景几何层（玻璃/高光）归并登记见主题
            }
        }
        // 长按：hintSymbolsStyle 的 symbolStyles 文本 → symbol 动作列表。
        val longPress = longPressActions(doc, button, issues)
        // 大写态：v2 uppercased / capsLocked / v1 uppercasedStateAction。
        val uppercasedTap = convertAction(
            button.get("uppercased").asMap().get("action")
                ?: button.get("uppercasedStateAction")
                ?: button.get("capsLocked").asMap().get("action")
                ?: uppercasedStateAction
                ?: capsLockedStateAction,
            issues,
        )
        // 预编辑态动作：whenPreeditChanged / preeditStateAction /
        // notification preeditChanged / v2 preediting / states 覆盖。
        var preeditTap = convertAction(
            button.get("whenPreeditChanged").asMap().get("action")
                ?: button.get("preeditStateAction")
                ?: button.get("preediting").asMap().get("action")
                ?: preeditStateAction,
            issues,
        )
        val variants = ArrayList<KeyVariant>()
        for (override in stateOverrides(button)) {
            val whenMap = override.get("when").asMap()
            val notifType = override.get("notificationType").scalar()
            val actionNode = override.get("action")
            when {
                notifType == "preeditChanged" -> {
                    if (preeditTap == null) {
                        preeditTap = convertAction(actionNode, issues)
                    }
                }
                whenMap?.get("rimeOption") != null -> {
                    val option = whenMap.get("rimeOption").scalar()
                    val value = whenMap.get("value").scalar()
                    if (option != null) {
                        val cond = if (value == "false") {
                            VariantCondition(noneOf = listOf("option:$option"))
                        } else {
                            VariantCondition(allOf = listOf("option:$option"))
                        }
                        val fgLabel = foregroundNames(
                            override.get("foregroundStyle"), issues,
                        ).firstNotNullOfOrNull { n ->
                            styleOf(doc, n).get("text").scalar()
                        }
                        if (fgLabel != null) {
                            variants += KeyVariant(cond, label = fgLabel)
                        } else {
                            issues.add("rimeOption 状态样式无文字面，登记：$option")
                        }
                    }
                }
                whenMap?.get("skinState") != null -> {
                    val key = whenMap.get("skinState").scalar()
                    val value = whenMap.get("value").scalar()
                    val fgLabel = foregroundNames(
                        override.get("foregroundStyle"), issues,
                    ).firstNotNullOfOrNull { n ->
                        styleOf(doc, n).get("text").scalar()
                    }
                    if (key != null && fgLabel != null) {
                        val token = if (value != null) "skin:$key=$value" else "skin:$key"
                        variants += KeyVariant(
                            VariantCondition(allOf = listOf(token)), label = fgLabel,
                        )
                    } else {
                        issues.add("皮肤自有状态位无文字面，登记：$key")
                    }
                }
                whenMap?.get("returnKeyType") != null || notifType == "returnKeyType" ->
                    Unit // 回车两档已进主题角色
                whenMap?.get("rimeSchema") != null ->
                    issues.add("rimeSchema 状态覆盖登记未生效")
                whenMap?.get("symbolicKeyboardLocked") != null ||
                    notifType == "symbolicKeyboardLockedState" ->
                    issues.add("符号板锁定状态覆盖登记未生效")
                notifType == "rime" ->
                    issues.add("rime 通知状态覆盖登记未生效")
                else -> issues.add("未知状态覆盖登记未生效")
            }
            if (override.get("swipeUpAction") != null ||
                override.get("swipeDownAction") != null
            ) {
                issues.add("状态内滑动动作覆盖登记未生效")
            }
        }
        if (button.get("animation") != null) {
            issues.add("按键动画进入页面样式（缩放/变换/逐帧/粒子）")
        }
        if (button.get("hintStyle") != null || button.get("hintSymbolsGridStyle") != null) {
            issues.add("长按气泡样式无对应，登记（动作面已转 longPress）")
        }
        return LayoutKeyModel(
            stableId = stableId(placed.cell),
            label = label,
            widthWeight = placed.width.coerceIn(0.01, 1.0),
            rowSpan = placed.rowSpan,
            alignSpanEnd = placed.alignSpanEnd,
            spanCol = placed.spanCol, spanColEnd = placed.spanColEnd,
            spanStart = placed.spanStart,
            tap = tap,
            swipeUp = convertAction(button.get("swipeUpAction"), issues),
            swipeDown = convertAction(button.get("swipeDownAction"), issues),
            longPress = longPress,
            preeditTap = preeditTap,
            uppercasedTap = uppercasedTap,
            repeat = convertAction(button.get("repeatAction"), issues),
            secondaryLabel = secondary,
            iconSlot = iconSlot,
            variants = variants,
            splitWidthWeight = sizeFraction(
                button.get("split").asMap().get("size").asMap(), "width",
            )?.coerceIn(0.001, 1.0),
        )
    }

    private fun stableId(cell: String): String =
        cell.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
            .ifBlank { "key" }

    private fun longPressActions(
        doc: YMap,
        button: YMap,
        issues: Issues,
    ): List<SkinAction>? {
        val hintName = button.get("hintSymbolsStyle").scalar() ?: return null
        val hint = styleOf(doc, hintName)
        if (hint == null) {
            issues.add("悬空长按样式引用：$hintName")
            return null
        }
        val actions = hint.get("symbolStyles").asList().mapNotNull { node ->
            val styleName = node.scalar()
            val text = styleName?.let { styleOf(doc, it).get("text").scalar() }
                ?: node.asMap().get("text").scalar()
            text?.takeIf { it.isNotBlank() }?.let {
                SkinAction.Command(WhitelistAction.SYMBOL, it)
            }
        }.take(16)
        return actions.takeIf { it.isNotEmpty() }
    }

    /** systemImageName：字符串或 {ios, android} 对象（优先 android 名）。 */
    private fun systemImageName(node: LayoutImport.YamlNode?): String? {
        node.scalar()?.let { return it }
        val m = node.asMap() ?: return null
        m.get("android").scalar()?.let { return "android:$it" }
        m.get("ios").scalar()?.let { return "ios:$it" }
        return null
    }

    /**
     * 图标槽位：标准动作槽优先（退格/大写/回车/空格/语言），
     * 其余用 keys.custom.<键名> 专属槽 + 布局 iconSlot 点名，
     * 保证逐键图标不互相覆盖。
     */
    private fun assignIconSlot(
        cell: String,
        tap: SkinAction,
        value: String,
        icons: MutableMap<String, String>,
    ): String {
        val standard = when {
            tap is SkinAction.Command && tap.action == WhitelistAction.DELETE ->
                "keys.backspace"
            tap is SkinAction.Command && tap.action == WhitelistAction.CAPS ->
                "keys.capslock.none"
            tap is SkinAction.Command && tap.action == WhitelistAction.ENTER ->
                "keys.return.default"
            tap is SkinAction.Command && tap.action == WhitelistAction.SPACE ->
                "keys.space"
            tap is SkinAction.Command &&
                tap.action == WhitelistAction.TOGGLE_ASCII_MODE -> "keys.language_ascii"
            tap is SkinAction.KeyboardType && tap.type == "emojis" -> "keys.emoji"
            tap is SkinAction.KeyboardType && tap.type == "symbolic" -> "keys.symbols"
            tap is SkinAction.KeyboardType && tap.type == "numeric" -> "keys.numpad"
            else -> null
        }
        val slot = standard ?: "keys.custom.${stableId(cell)}"
        if (slot !in icons) icons[slot] = value
        return slot
    }

    private fun iconThemeJson(
        name: String,
        author: String,
        icons: Map<String, String>,
        issues: Issues,
    ): ByteArray? {
        if (icons.isEmpty()) {
            issues.add("主面无系统图标，图标主题省略")
            return null
        }
        val capped = icons.entries.take(HimeIconTheme.MAX_ICONS)
            .associate { it.key to it.value }
        if (capped.size < icons.size) {
            issues.add("图标槽超上限截断：${icons.size} → ${capped.size}")
        }
        val theme = HimeIconTheme(
            name = name.take(HimeIconTheme.MAX_NAME_CHARS),
            author = author,
            icons = capped,
        )
        return JsonUtil.lenient.encodeToString(theme).toByteArray(Charsets.UTF_8)
    }

    // ---- 动作转换 -------------------------------------------------

    /**
     * 动作逐项对应：12 字符串枚举 + 13 类对象动作 + shortcut
     * 指令集。不可直译项剔除登记（返回 null 或 NONE）。
     */
    internal fun convertAction(
        node: LayoutImport.YamlNode?,
        issues: Issues,
    ): SkinAction? {
        if (node == null) return null
        node.scalar()?.let { return stringAction(it, issues) }
        val m = node.asMap() ?: return null
        val (kind, valueNode) = m.entries.firstOrNull() ?: return null
        val value = valueNode.scalar()
        return when (kind) {
            "character" -> value?.let { SkinAction.Text(it) }
            "symbol" -> value?.let {
                SkinAction.Command(WhitelistAction.SYMBOL, it)
            }
            "shortcut", "shortcutCommand" -> {
                val action = value?.let { WhitelistAction.fromFormatName(it) }
                if (action == null) {
                    issues.add("shortcut 无对应白名单，剔除：$value")
                    SkinAction.Command(WhitelistAction.NONE)
                } else {
                    SkinAction.Command(action)
                }
            }
            "keyboardType" -> value?.let {
                val type = normalizeKeyboardType(it)
                if (type == null) {
                    issues.add("keyboardType 无对应类型，剔除：$it")
                    SkinAction.Command(WhitelistAction.NONE)
                } else {
                    SkinAction.KeyboardType(type)
                }
            }
            "combine" -> {
                val parts = valueNode.asList().mapNotNull { part ->
                    val pm = part.asMap()
                    val delay = pm.get("delay").scalar()?.toIntOrNull()
                    if (delay != null) {
                        SkinAction.Delay(delay.coerceIn(0, 1000))
                    } else {
                        convertAction(part, issues)
                    }
                }
                if (parts.isEmpty()) null else SkinAction.Combine(parts)
            }
            "sendKeys" -> value?.let { sendKeysAction(it, issues) }
            "openURL" -> {
                // https-only 收口：http 与其它 scheme 一律剔除，
                // 与 CSKIN 宿主 isAllowedCskinOpenUrl 同口径。
                if (value != null && value.startsWith("https://", ignoreCase = true) &&
                    value.length <= 2048 &&
                    value.substringAfter("://", "").let {
                        it.isNotEmpty() && !it.startsWith("/") && !it.startsWith("?")
                    }
                ) {
                    SkinAction.Command(WhitelistAction.OPEN_URL, value)
                } else {
                    issues.add("openURL 深链非 https，剔除登记")
                    SkinAction.Command(WhitelistAction.NONE)
                }
            }
            "switchRimeSchema" -> value?.let {
                SkinAction.Command(WhitelistAction.SWITCH_SCHEMA, it)
            }
            "floatKeyboardType" -> when (value) {
                "panel" -> SkinAction.Command(WhitelistAction.HASH_KEYBOARD_MENU)
                else -> SkinAction.Command(WhitelistAction.TOGGLE_FLOATING)
            }
            "toggleFloatingKeyboard", "floatingKeyboardToggle" ->
                SkinAction.Command(WhitelistAction.TOGGLE_FLOATING)
            "toggleSplitKeyboard", "splitKeyboardToggle" ->
                SkinAction.Command(WhitelistAction.TOGGLE_SPLIT)
            "phrase" -> {
                issues.add("phrase 短语名引用无短语库对应，剔除登记：$value")
                SkinAction.Command(WhitelistAction.NONE)
            }
            "runScriptSilently" -> {
                issues.add("runScriptSilently 脚本名引用无对应，剔除登记：$value")
                SkinAction.Command(WhitelistAction.NONE)
            }
            "setSkinState", "toggleSkinState" -> {
                val stateValue = when {
                    value != null -> value
                    valueNode.asMap() != null -> {
                        val m = valueNode.asMap()!!
                        val key = m.get("key").scalar() ?: m.get("name").scalar()
                        val v = m.get("value").scalar()
                        if (key == null) null else if (v == null) key else "$key=$v"
                    }
                    else -> null
                }
                if (stateValue.isNullOrBlank()) {
                    issues.add("setSkinState 缺状态名，剔除登记")
                    SkinAction.Command(WhitelistAction.NONE)
                } else {
                    SkinAction.Command(WhitelistAction.SET_SKIN_STATE, stateValue.take(128))
                }
            }
            "delay" -> value?.toIntOrNull()?.let {
                SkinAction.Delay(it.coerceIn(0, 1000))
            }
            else -> {
                issues.add("未知动作类型，剔除登记：$kind")
                SkinAction.Command(WhitelistAction.NONE)
            }
        }
    }

    private fun stringAction(name: String, issues: Issues): SkinAction? =
        when (name) {
            "backspace" -> SkinAction.Command(WhitelistAction.DELETE)
            "enter" -> SkinAction.Command(WhitelistAction.ENTER)
            "space" -> SkinAction.Command(WhitelistAction.SPACE)
            "shift" -> SkinAction.Command(WhitelistAction.CAPS)
            "tab" -> SkinAction.Command(WhitelistAction.TAB)
            "dismissKeyboard" -> SkinAction.Command(WhitelistAction.DISMISS_KEYBOARD)
            "nextKeyboard" -> SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)
            "returnLastKeyboard" ->
                SkinAction.Command(WhitelistAction.RETURN_LAST_KEYBOARD)
            "returnPrimaryKeyboard" ->
                SkinAction.Command(WhitelistAction.RETURN_PRIMARY_KEYBOARD)
            "settings" -> SkinAction.Command(WhitelistAction.SETTINGS)
            "none" -> SkinAction.Command(WhitelistAction.NONE)
            "symbolicKeyboardLockStateToggle" -> {
                issues.add("符号板锁定切换无对应（板锁已删），登记为无操作")
                SkinAction.Command(WhitelistAction.NONE)
            }
            else -> {
                issues.add("未知字符串动作，剔除登记：$name")
                SkinAction.Command(WhitelistAction.NONE)
            }
        }

    private fun normalizeKeyboardType(raw: String): String? = when (raw) {
        "pinyin", "pinyin26", "pinyin_fixed26", "pinyin9" -> "pinyin"
        "alphabetic", "alphabetic26" -> "alphabetic"
        "numeric", "calculator" -> "numeric"
        "symbolic", "symbolics", "fuhao" -> "symbolic"
        "emoji", "emojis", "kaomoji" -> "emojis"
        "panel" -> null
        else -> null
    }

    /**
     * sendKeys：组合键（Control+t）/ 功能键名（Tab）/ 裸字母串
     * （orq 等引擎指令串，逐字母送键）三形态。
     */
    private fun sendKeysAction(value: String, issues: Issues): SkinAction? {
        val v = value.trim()
        if (v.isEmpty()) {
            issues.add("sendKeys 空值剔除")
            return SkinAction.Command(WhitelistAction.NONE)
        }
        fun keyCode(token: String): Int? {
            val t = token.lowercase()
            return when {
                t.length == 1 && t[0] in 'a'..'z' -> 29 + (t[0] - 'a')
                t.length == 1 && t[0] in '0'..'9' -> 7 + (t[0] - '0')
                else -> mapOf(
                    "tab" to 61, "enter" to 66, "return" to 66,
                    "space" to 62, "del" to 67, "backspace" to 67,
                    "esc" to 111, "escape" to 111, "home" to 122,
                    "end" to 123, "left" to 21, "right" to 22,
                    "up" to 19, "down" to 20,
                )[t]
            }
        }
        val combos = ArrayList<KeyboardAction.SendKeyCombo>()
        if (v.contains('+')) {
            val tokens = v.split('+').map { it.trim() }
            val code = tokens.lastOrNull()?.let { keyCode(it) }
            if (code == null) {
                issues.add("sendKeys 组合键无法解析，剔除：$v")
                return SkinAction.Command(WhitelistAction.NONE)
            }
            var mods = KeyModifiers.Empty
            for (mod in tokens.dropLast(1)) {
                mods += when (mod.lowercase()) {
                    "control", "ctrl" -> KeyModifier.Control
                    "shift" -> KeyModifier.Shift
                    "alt", "option" -> KeyModifier.Alt
                    "command", "meta", "super" -> KeyModifier.Meta
                    else -> {
                        issues.add("sendKeys 未知修饰键登记：$mod")
                        KeyModifier.None
                    }
                }
            }
            combos += KeyboardAction.SendKeyCombo(code, mods)
        } else if (keyCode(v) != null && v.length > 1) {
            combos += KeyboardAction.SendKeyCombo(keyCode(v)!!)
        } else {
            for (c in v) {
                val code = keyCode(c.toString())
                if (code == null) {
                    issues.add("sendKeys 字符无法解析登记：$c")
                } else {
                    combos += KeyboardAction.SendKeyCombo(code)
                }
            }
        }
        if (combos.isEmpty()) return SkinAction.Command(WhitelistAction.NONE)
        return SkinAction.SendKeys(combos.take(32))
    }

    // ---- 系统图标映射表 -------------------------------------------
    // 样本实测 149 个系统图标名（含 ios:/android: 前缀变体）
    // → 自有 Material 图标名（注册表内）。语义近似者登记在
    // 报告映射表；映射不到的未来新名返回 null 由调用方登记。

    fun knownSystemImageNames(): Set<String> = SYSTEM_IMAGE_MAP.keys

    fun mapSystemImage(name: String): String? {
        SYSTEM_IMAGE_MAP[name]?.let { return it }
        val base = name.substringAfter(':', name)
        return SYSTEM_IMAGE_MAP[base]
            ?: SYSTEM_IMAGE_MAP["ios:$base"]
            ?: SYSTEM_IMAGE_MAP["android:$base"]
    }

    private val SYSTEM_IMAGE_MAP: Map<String, String> = mapOf(
        "android:apparel" to "palette",
        "android:arrow_back" to "arrow_back",
        "android:arrow_circle_down" to "expand_more",
        "android:chevron_forward" to "chevron_right",
        "android:content_copy" to "content_copy",
        "android:content_cut" to "content_cut",
        "android:content_paste" to "content_paste",
        "android:content_paste_search" to "search",
        "android:description" to "edit",
        "android:eco" to "star",
        "android:edit_square" to "edit",
        "android:favorite" to "favorite",
        "android:folder" to "menu",
        "android:handyman" to "settings",
        "android:hexagon" to "grid_view",
        "android:keyboard" to "keyboard",
        "android:keyboard_arrow_down" to "keyboard_arrow_down",
        "android:keyboard_external_input" to "keyboard",
        "android:keyboard_return" to "keyboard_return",
        "android:keyboard_tab" to "arrow_forward",
        "android:mobile_hand" to "menu",
        "android:mobile_hand_left" to "chevron_left",
        "android:mobile_vibrate" to "volume_up",
        "android:numbers" to "numbers",
        "android:orbit" to "history",
        "android:palette" to "palette",
        "android:refresh" to "history",
        "android:select_all" to "select_all",
        "android:set_meal" to "star",
        "android:shift_lock" to "keyboard_arrow_up",
        "android:space_bar" to "space_bar",
        "android:split_scene" to "grid_view",
        "android:swap_driving_apps_wheel" to "history",
        "android:swap_horiz" to "arrow_forward",
        "android:terminal" to "abc",
        "android:toggle_on" to "check",
        "android:undo" to "undo",
        "android:upload" to "upload",
        "android:wifi" to "share",
        "arrow.backward" to "arrow_back",
        "arrow.down.circle" to "expand_more",
        "arrow.left" to "arrow_back",
        "arrow.right" to "arrow_forward",
        "arrow.triangle.2.circlepath" to "history",
        "arrow.turn.down.left" to "subdirectory_arrow_left",
        "arrow.up" to "arrow_upward",
        "arrow.up.and.down.and.arrow.left.and.right" to "grid_view",
        "arrow.up.circle" to "expand_less",
        "arrow.uturn.backward" to "undo",
        "arrow.uturn.left" to "undo",
        "atom" to "star",
        "button.horizontal.top.press" to "keyboard",
        "capslock.fill" to "keyboard_arrow_up",
        "capsule.fill" to "space_bar",
        "checkmark.icloud" to "check",
        "chevron.down" to "expand_more",
        "chevron.forward" to "chevron_right",
        "chevron.left.forwardslash.chevron.right" to "abc",
        "chevron.up" to "expand_less",
        "chevron.up.circle" to "expand_less",
        "circle.fill" to "check",
        "circle.grid.3x3.fill" to "grid_view",
        "clipboard" to "content_paste",
        "command" to "keyboard",
        "delete.left" to "backspace",
        "doc.on.clipboard" to "content_paste",
        "doc.on.doc" to "content_copy",
        "ellipsis.circle" to "more_horiz",
        "face.dashed" to "mood",
        "face.smiling" to "sentiment_satisfied",
        "folder" to "menu",
        "function" to "abc",
        "gearshape" to "settings",
        "globe" to "language",
        "hand.draw" to "edit",
        "hexagon.righthalf.filled" to "grid_view",
        "ios:arrow.backward" to "arrow_back",
        "ios:arrow.down.circle" to "expand_more",
        "ios:arrow.left.and.right" to "arrow_forward",
        "ios:arrow.right.to.line" to "arrow_forward",
        "ios:arrow.uturn.left" to "undo",
        "ios:atom" to "star",
        "ios:capslock.fill" to "keyboard_arrow_up",
        "ios:chevron.down" to "expand_more",
        "ios:chevron.forward" to "chevron_right",
        "ios:clipboard" to "content_paste",
        "ios:command.circle" to "keyboard",
        "ios:doc.on.clipboard" to "content_paste",
        "ios:doc.on.doc" to "content_copy",
        "ios:fish" to "star",
        "ios:folder" to "menu",
        "ios:heart" to "favorite",
        "ios:hexagon.righthalf.filled" to "grid_view",
        "ios:icloud" to "upload",
        "ios:iphone.radiowaves.left.and.right" to "share",
        "ios:keyboard" to "keyboard",
        "ios:keyboard.badge.ellipsis" to "more_horiz",
        "ios:keyboard.onehanded.left" to "chevron_left",
        "ios:keyboard.onehanded.right" to "chevron_right",
        "ios:leaf" to "star",
        "ios:number" to "numbers",
        "ios:return" to "keyboard_return",
        "ios:scissors" to "content_cut",
        "ios:selection.pin.in.out" to "select_all",
        "ios:space" to "space_bar",
        "ios:speedometer" to "tune",
        "ios:square.and.line.vertical.and.square" to "grid_view",
        "ios:square.and.pencil" to "edit",
        "ios:switch.2" to "tune",
        "ios:terminal" to "abc",
        "ios:tshirt" to "palette",
        "ios:wifi" to "share",
        "ios:wrench.and.screwdriver" to "settings",
        "iphone.radiowaves.left.and.right" to "share",
        "keyboard" to "keyboard",
        "keyboard.badge.ellipsis" to "more_horiz",
        "keyboard.chevron.compact.down" to "keyboard_hide",
        "keyboard.onehanded.left" to "chevron_left",
        "keyboard.onehanded.right" to "chevron_right",
        "link" to "share",
        "list.bullet" to "menu",
        "lock" to "check",
        "lock.open" to "visibility",
        "magnifyingglass" to "search",
        "memorychip" to "settings",
        "menubar.rectangle" to "menu",
        "number" to "numbers",
        "paintpalette" to "palette",
        "quote.bubble" to "edit",
        "rectangle.2.swap" to "arrow_forward",
        "return" to "keyboard_return",
        "scissors" to "content_cut",
        "selection.pin.in.out" to "select_all",
        "shift" to "keyboard_arrow_up",
        "shift.fill" to "keyboard_arrow_up",
        "slider.horizontal.3" to "tune",
        "space" to "space_bar",
        "speedometer" to "tune",
        "square.and.line.vertical.and.square" to "grid_view",
        "square.and.pencil" to "edit",
        "square.grid.2x2" to "grid_view",
        "square.stack.3d.up" to "grid_view",
        "switch.2" to "tune",
        "terminal" to "abc",
        "hexagon" to "grid_view",
        "numbers" to "numbers",
        "toggle_on" to "check",
        "favorite" to "favorite",
        "content_paste_search" to "search",
        "keyboard_arrow_down" to "keyboard_arrow_down",
        "swap_driving_apps_wheel" to "history",
        "mobile_hand" to "menu",
        "arrow_back" to "arrow_back",
        "text.bubble" to "edit",
        "textformat.size" to "abc",
        "trash.fill" to "delete",
        "tshirt" to "palette",
        "wrench.and.screwdriver" to "settings",
    )
}
