// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.compat

import com.jobeen.hime.R
import com.jobeen.hime.base.util.JsonUtil
import com.jobeen.hime.skin.layout.LayoutKeyModel
import com.jobeen.hime.skin.layout.LayoutModel
import com.jobeen.hime.skin.model.SkinAction
import com.jobeen.hime.skin.model.SkinIssue
import com.jobeen.hime.skin.model.skinReadIssue
import com.jobeen.hime.skin.model.SkinStyle
import com.jobeen.hime.skin.model.SkinBackgroundGradient
import com.jobeen.hime.skin.model.SpriteFrame
import com.jobeen.hime.skin.model.parseSpriteMaps
import com.jobeen.hime.skin.model.WhitelistAction
import com.jobeen.hime.skin.model.formatSkinHexColor
import com.jobeen.hime.skin.model.parseSkinHexColor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import com.jobeen.hime.base.util.asSafePrimitive
import com.jobeen.hime.skin.image.SkinImageStoreLogic
import com.jobeen.hime.skin.image.UserBackgroundStoreLogic

/**
 * rgbaAppearance/布局 JSON 直读（kotlinx.serialization，字段子集，`ignoreUnknownKeys = true`）：
 * - 布局文档：`{id, name, input, rows[]}`（行/键/动作/长按）；
 * - 外观文档：`{formatVersion, id, name, appearance, skin, candidateBar}`；
 * - 皮肤文档：`{formatVersion, id, name, variants{light,dark}, typography, keycap, spacing}`。
 * 按内容嗅探识别，不以扩展名识别；布局与外观按 id 配对（外观先到则暂存样式，
 * 布局后到时合并；反之亦然）。字节预算：布局 1 MB；外观无图 256 KB、带图 2 MB——
 * “带图”按解析后的 `background.image` 节点判定（浅/深任一变体有非空 image 即
 * 带图），不按 `"image"` 子串扫全文（子串会把键 label/作者名里的 image 也算成图）。
 * 未知字段丢弃不报错，但记一条 `unknown_keys_dropped` issue（丢了哪些键可查）；
 * 非法值（空 id、空行、宽 ≤0、颜色角色/取值非法、数值越界）拒绝整文件并记 issue，
 * 绝不静默回落。
 *
 * 往返有损点（F10 直读口径，解码即丢、编码找不回；跨端往返见 [CrossDeviceJson]）：
 * 1. 双语 literal 的 `asciiValue`：不消费（记 `ascii_value_ignored`）；
 * 2. 合并键 `codes`：不消费，只用 action 的码（记 `merged_codes_skipped`）；
 * 3. `candidateBar` 缺失：按默认候选栏；存在时转换受检静态候选布局，未映射项记 issue；
 * 4. Hime 图片背景只记引用；显式 rgbaAppearance 来源会验证 data URL、提取资源并交导入器安装；
 * 5. 未知字段：丢弃并记 `unknown_keys_dropped`（本文件级）；跨端编解码器保留未知节点；
 * 6. 无等价物的动作种（模式切换/假名等）：落空操作（记 `action_unsupported`）；
 * 7. `keyStyles`：Hime 自有扩展字段（M-I7），wire 皮肤文档可带；
 *    跨端编码时保留，解码时解析；缺失 = 无单键样式。
 * 8. 布局的 `longPressDelay`：不消费（记 `long_press_delay_ignored`）——
 *    FMT-m19 定夺：长按时延走全局手势设置（见 BaseKeyboard 的
 *    Gesture.getLongPressTimeoutMs / CustomGestureView 常量 250ms），
 *    不设 LayoutModel 字段（无消费方，设了也是死数据）；跨端编解码器
 *    仍原样透传该字段（见 CrossDeviceJson）。
 */
object AppearanceJsonReader {

    const val MAX_LAYOUT_BYTES = 1024 * 1024
    private const val SNIFF_PARSE_LIMIT = 2 * 1024 * 1024
    const val MAX_APPEARANCE_BYTES = 256 * 1024
    const val MAX_APPEARANCE_BYTES_WITH_IMAGE = 2 * 1024 * 1024
    private const val MAX_ROWS = 16
    private const val MAX_KEYS_TOTAL = 256
    private const val MAX_LONG_PRESS = 16

    private val json = JsonUtil.lenient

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

    private data class BackgroundProjection(
        val color: String? = null,
        val image: String? = null,
        val align: String? = null,
        val gradient: SkinBackgroundGradient? = null,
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
        // SK-N2 按键动效（皮肤顶层）：keyAnimation 全部键默认规格、
        // spaceAnimation 仅空格键（出现即整体取代通用规格）、
        // animations 动效表（名 → 定义 JSON；键样式名单经表解析）。
        // 解析见 decodeSkin（parseKeyAnimationSpec / parseKeyAnimationDef）。
        val keyAnimation: JsonObject? = null,
        val spaceAnimation: JsonObject? = null,
        val animations: Map<String, JsonObject> = emptyMap(),
        /** 单键样式（M-I7，Hime 自有扩展字段；缺失 = 无单键样式）。 */
        val keyStyles: Map<String, SkinStyle.KeyFaceStyle> = emptyMap(),
        /** Hime extension preserving independent variant backgrounds after source normalization. */
        val explicitBackgroundVariants: Boolean = false,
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
        /** 精灵图表（M-R2）：皮肤 JSON 顶层 `sprites` 节点解析结果。 */
        val spriteMaps: Map<String, Map<String, SpriteFrame>> = emptyMap(),
        /** Validated data-URL image bytes keyed by the relative asset id in the style. */
        val embeddedAssets: Map<String, ByteArray> = emptyMap(),
        /** Persisted source dialect so ambiguous RGBA values are interpreted consistently on reload. */
        val sourceFormat: String? = null,
    )

    /** 内容嗅探：外观文档（含 skin）/ 布局文档（含 rows + input）/ 裸皮肤文档（含 variants）/ 其他。 */
    enum class Sniffed { APPEARANCE, LAYOUT, SKIN, OTHER }

    fun sniff(text: String): Sniffed {
        val t = text.trimStart()
        if (!t.startsWith("{")) return Sniffed.OTHER
        // 嗅探先限大小：超大文本不整棵解析，只扫顶层键名特征。
        if (t.length > SNIFF_PARSE_LIMIT) {
            return when {
                "\"skin\"" in t -> Sniffed.APPEARANCE
                "\"rows\"" in t && "\"input\"" in t -> Sniffed.LAYOUT
                "\"variants\"" in t && "\"id\"" in t -> Sniffed.SKIN
                else -> Sniffed.OTHER
            }
        }
        val tree = runCatching { json.parseToJsonElement(t) as? JsonObject }
            .getOrNull() ?: return Sniffed.OTHER
        return sniff(tree)
    }

    private fun sniff(tree: JsonObject): Sniffed = when {
        "skin" in tree -> Sniffed.APPEARANCE
        "rows" in tree && "input" in tree -> Sniffed.LAYOUT
        "variants" in tree && "id" in tree -> Sniffed.SKIN
        else -> Sniffed.OTHER
    }

    /**
     * 解析后的 `background.image` 节点判定：rgbaAppearance/裸皮肤文档浅/深任一变体的
     * background.image 非空即带图。只看该节点，不扫全文子串。
     */
    internal fun backgroundImagePresent(tree: JsonObject): Boolean {
        val skin = (tree["skin"] as? JsonObject) ?: tree
        val variants = skin["variants"] as? JsonObject ?: return false
        for (key in listOf("light", "dark")) {
            val bg = (variants[key] as? JsonObject)?.get("background") as? JsonObject
                ?: continue
            if (!bg["image"]?.asSafePrimitive()?.contentOrNull.isNullOrEmpty()) return true
        }
        return false
    }

    private fun appearanceLimit(tree: JsonObject): Int =
        if (backgroundImagePresent(tree)) MAX_APPEARANCE_BYTES_WITH_IMAGE else MAX_APPEARANCE_BYTES

    fun decode(text: String, skinIdHint: String? = null): Decoded? =
        decodeInternal(text, skinIdHint, forceRgbaAppearance = false)

    /** Decode an explicitly named `*.rgbaAppearanceskin.json` file using rgbaAppearance's RGBA wire colors. */
    fun decodeRgbaAppearance(text: String, skinIdHint: String? = null): Decoded? =
        decodeInternal(text, skinIdHint, forceRgbaAppearance = true)

    /** A JSON document with this rgbaAppearance-only discriminant uses the rgbaAppearance color/background rules. */
    fun hasGradientAppearance(text: String): Boolean {
        val tree = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return false
        return hasGradientAppearance(tree)
    }

    private fun hasGradientAppearance(tree: JsonObject): Boolean {
        val skin = tree["skin"] as? JsonObject ?: tree
        val variants = skin["variants"] as? JsonObject ?: return false
        return listOf("light", "dark").any { mode ->
            val background = ((variants[mode] as? JsonObject)?.get("background") as? JsonObject)
            background?.get("type")?.asSafePrimitive()?.contentOrNull == "linearGradient"
        }
    }

    private fun decodeInternal(text: String, skinIdHint: String?, forceRgbaAppearance: Boolean): Decoded? {
        val bytes = text.toByteArray(Charsets.UTF_8)
        // FMT-m38：上限检查移到解析之前——先按三档上限的最大值（带图 2 MB）
        // 粗限，超限直接拒收，不再先付全量解析成本；通过后再按嗅探结果
        // 查精确上限（布局 1 MB / 外观无图 256 KB / 带图 2 MB）。
        // 粗限不能取 256 KB：布局档上限是 1 MB，档种未知时不能先拒。
        if (bytes.size > MAX_APPEARANCE_BYTES_WITH_IMAGE) return null
        // 嗅探与精确上限判定都按树上节点做，不按全文子串。
        val tree = runCatching { json.parseToJsonElement(text) as? JsonObject }
            .getOrNull() ?: return null
        // `linearGradient` is not a Hime skin type and is definitive evidence of rgbaAppearance.
        // Explicit .rgbaAppearanceskin.json files also need this path for otherwise-overlapping solid skins.
        val rgbaAppearance = forceRgbaAppearance || hasGradientAppearance(tree)
        if (rgbaAppearance && bytes.size > 128 * 1024 && !backgroundImagePresent(tree)) return null
        val embeddedAssets = linkedMapOf<String, ByteArray>()
        // M-R2：顶层 sprites 节点一次解析，三种文档共用（布局／rgbaAppearance／裸皮肤）。
        val spriteMaps = parseSpriteMaps(tree["sprites"])
        val decoded = when (sniff(tree)) {
            Sniffed.LAYOUT -> {
                if (bytes.size > MAX_LAYOUT_BYTES) return null
                val doc = runCatching { json.decodeFromJsonElement(LayoutDoc.serializer(), tree) }.getOrNull()
                    ?: return null
                decodeLayout(doc, skinIdHint)?.withUnknownKeys(tree, Sniffed.LAYOUT)
            }
            Sniffed.APPEARANCE -> {
                if (bytes.size > appearanceLimit(tree)) return null
                val doc = runCatching { json.decodeFromJsonElement(AppearanceDoc.serializer(), tree) }.getOrNull()
                    ?: return null
                decodeAppearance(doc, skinIdHint, rgbaAppearance, embeddedAssets)?.withUnknownKeys(tree, Sniffed.APPEARANCE)
            }
            Sniffed.SKIN -> {
                if (bytes.size > appearanceLimit(tree)) return null
                val doc = runCatching { json.decodeFromJsonElement(SkinDoc.serializer(), tree) }.getOrNull()
                    ?: return null
                // SK-N2 返修（#338 第五轮 CI 红）：decodeSkin 的 issue（丢弃的
                // 动效定义、未解析的图片背景）须随 Decoded 返回；此前调
                // decodeSkin(doc) 用默认 fresh 列表、Decoded 写
                // issues = emptyList()，issue 全丢，与 APPEARANCE 路
                //（decodeAppearance 传表并返回）不一致。
                val issues = mutableListOf<SkinIssue>()
                val style = decodeSkin(doc, issues, rgbaAppearance, embeddedAssets) ?: return null
                Decoded(
                    skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: doc.id,
                    name = doc.name,
                    layout = null,
                    style = style,
                    issues = issues,
                    sourceFormat = sourceFormat(doc.formatVersion, rgbaAppearance),
                ).withUnknownKeys(tree, Sniffed.SKIN)
            }
            Sniffed.OTHER -> null
        }
        return decoded?.copy(
            spriteMaps = spriteMaps,
            embeddedAssets = embeddedAssets,
            sourceFormat = decoded.sourceFormat ?: sourceFormat(
                (tree["skin"] as? JsonObject ?: tree)["formatVersion"]
                    ?.asSafePrimitive()?.contentOrNull?.toIntOrNull() ?: 1,
                rgbaAppearance,
            ),
        )
    }

    private fun sourceFormat(version: Int, rgbaAppearance: Boolean): String? =
        if (rgbaAppearance) "rgba-appearance-v${version.coerceIn(1, 2)}" else null

    // ---- 已知字段表（未知键丢弃时记 issue 用） ----

    private val appearanceKeys = setOf(
        "formatVersion", "id", "name", "author", "appearance", "skin", "candidateBar", "sprites",
    )
    private val skinKeys = setOf(
        "formatVersion", "id", "name", "author", "variants", "typography", "keycap", "spacing", "sprites",
        // SK-N2 按键动效（见 SkinDoc；丢弃的定义在 decodeSkin 记 issue）。
        "keyAnimation", "spaceAnimation", "animations", "explicitBackgroundVariants",
    )
    private val variantKeys = setOf("colors", "background")
    private val backgroundKeys = setOf(
        "type", "color", "from", "to", "direction", "colors", "image", "align",
    )
    private val typographyKeys = setOf("family", "weight", "keySize", "secondarySize", "candidateSize")
    private val keycapKeys = setOf("cornerRadius", "borderWidth", "shadow")
    private val spacingKeys = setOf("visualInsetX", "visualInsetY")
    private val layoutKeys = setOf("id", "name", "input", "rows", "longPressDelay", "sprites")
    private val layoutInputKeys = setOf("schemaID", "builtinLayout")
    private val rowKeys = setOf("keys")
    private val layoutKeyKeys = setOf(
        "label", "secondaryLabel", "width", "action", "longPress", "titleMode", "codes",
    )
    private val actionKeys = setOf("type", "value", "asciiValue")
    private val optionKeys = setOf("label", "action")
    private val RGBA_COLOR_ROLES = setOf(
        "panel", "key", "control", "accent", "text", "secondaryText",
        "accentText", "pressed", "selected", "border",
    )

    private fun rgbaToArgbHex(value: String): String? {
        if (!value.startsWith('#')) return null
        val body = value.substring(1)
        if (body.length != 6 && body.length != 8) return null
        if (!body.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        return if (body.length == 8) "#${body.substring(6, 8)}${body.substring(0, 6)}" else value
    }

    private fun sourceColor(value: String, rgbaAppearance: Boolean): String? {
        val normalized = if (rgbaAppearance) rgbaToArgbHex(value) ?: return null else value
        val argb = parseSkinHexColor(normalized) ?: return null
        return formatSkinHexColor(argb)
    }

    private fun validRgbaBackground(bg: SkinBackgroundDoc): Boolean {
        fun valid(value: String?): Boolean = value?.let(::rgbaToArgbHex) != null
        return when (bg.type) {
            "solid" -> valid(bg.color) && bg.from == null && bg.to == null && bg.direction == null &&
                bg.colors == null && bg.image == null && bg.align == null
            "linearGradient" -> {
                if (bg.color != null || bg.image != null || bg.align != null) return false
                if (bg.colors != null) {
                    bg.from == null && bg.to == null && bg.colors.size in 2..4 &&
                        bg.colors.all(::valid) && bg.direction in setOf("vertical", "horizontal", "diagonal")
                } else {
                    valid(bg.from) && valid(bg.to) && bg.direction == "vertical"
                }
            }
            "image" -> bg.color == null && bg.from == null && bg.to == null && bg.direction == null &&
                bg.colors == null && bg.align in setOf("top", "center", "bottom") &&
                bg.image?.let(::decodeRgbaAppearanceImage) != null
            else -> false
        }
    }

    private fun hasRgbaV2Feature(doc: SkinDoc): Boolean {
        fun rgba(values: Map<String, String>?): Boolean = values?.values?.any { it.length == 9 } == true
        fun background(bg: SkinBackgroundDoc?): Boolean = bg != null && (
            bg.type == "image" || bg.colors != null ||
                listOf(bg.color, bg.from, bg.to).any { it?.length == 9 }
            )
        return rgba(doc.variants.light?.colors) || rgba(doc.variants.dark?.colors) ||
            background(doc.variants.light?.background) || background(doc.variants.dark?.background)
    }

    private fun decodeRgbaAppearanceImage(dataUrl: String): ByteArray? {
        val match = Regex("^data:image/(png|jpeg|webp);base64,([A-Za-z0-9+/]+={0,2})$").matchEntire(dataUrl)
            ?: return null
        val bytes = decodeImageBase64(match.groupValues[2]) ?: return null
        if (!UserBackgroundStoreLogic.isValidImage(bytes)) return null
        val expected = when (match.groupValues[1]) {
            "png" -> "png"
            "jpeg" -> "jpg"
            "webp" -> "webp"
            else -> return null
        }
        return bytes.takeIf { UserBackgroundStoreLogic.detectExtension(it) == expected }
    }

    /** Canonical padded Base64 without Java API 26 or Android SDK stubs. */
    private fun decodeImageBase64(value: String): ByteArray? {
        if (value.isEmpty() || value.length % 4 != 0) return null
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val padding = value.takeLast(2).count { it == '=' }
        val bytes = ByteArray(value.length / 4 * 3 - padding)
        var output = 0
        for (offset in value.indices step 4) {
            val a = alphabet.indexOf(value[offset]); val b = alphabet.indexOf(value[offset + 1])
            val c = if (value[offset + 2] == '=') 0 else alphabet.indexOf(value[offset + 2])
            val d = if (value[offset + 3] == '=') 0 else alphabet.indexOf(value[offset + 3])
            if (a < 0 || b < 0 || c < 0 || d < 0) return null
            if (offset == value.length - 4 &&
                (padding == 2 && (b and 15) != 0 || padding == 1 && (c and 3) != 0)) return null
            val packed = (a shl 18) or (b shl 12) or (c shl 6) or d
            if (output < bytes.size) bytes[output++] = (packed ushr 16).toByte()
            if (output < bytes.size) bytes[output++] = (packed ushr 8).toByte()
            if (output < bytes.size) bytes[output++] = packed.toByte()
        }
        return bytes
    }

    /**
     * 收集树上超出已知字段表的键（点分路径，如 `skin.variants.light.background.foo`）。
     * 解码器 `ignoreUnknownKeys` 丢弃它们时，调用方凭此记一条可查的 issue。
     */
    fun collectUnknownKeys(tree: JsonObject, sniffed: Sniffed): List<String> {
        val out = mutableListOf<String>()
        fun check(obj: JsonObject, known: Set<String>, path: String) {
            for (k in obj.keys) {
                if (k !in known) out += if (path.isEmpty()) k else "$path.$k"
            }
        }
        fun checkSkin(skin: JsonObject, path: String) {
            check(skin, skinKeys, path)
            val variants = skin["variants"] as? JsonObject ?: return
            for ((name, node) in variants) {
                val variant = node as? JsonObject ?: continue
                val vPath = "$path.variants.$name"
                check(variant, variantKeys, vPath)
                (variant["background"] as? JsonObject)?.let { check(it, backgroundKeys, "$vPath.background") }
            }
            (skin["typography"] as? JsonObject)?.let { check(it, typographyKeys, "$path.typography") }
            (skin["keycap"] as? JsonObject)?.let { check(it, keycapKeys, "$path.keycap") }
            (skin["spacing"] as? JsonObject)?.let { check(it, spacingKeys, "$path.spacing") }
        }
        when (sniffed) {
            Sniffed.APPEARANCE -> {
                check(tree, appearanceKeys, "")
                (tree["skin"] as? JsonObject)?.let { checkSkin(it, "skin") }
            }
            Sniffed.SKIN -> checkSkin(tree, "")
            Sniffed.LAYOUT -> {
                check(tree, layoutKeys, "")
                (tree["input"] as? JsonObject)?.let { check(it, layoutInputKeys, "input") }
                val rows = tree["rows"] as? JsonArray ?: return out
                for ((rowIdx, rowNode) in rows.withIndex()) {
                    val row = rowNode as? JsonObject ?: continue
                    check(row, rowKeys, "rows[$rowIdx]")
                    val keys = row["keys"] as? JsonArray ?: continue
                    for ((colIdx, keyNode) in keys.withIndex()) {
                        val key = keyNode as? JsonObject ?: continue
                        val kPath = "rows[$rowIdx].keys[$colIdx]"
                        check(key, layoutKeyKeys, kPath)
                        (key["action"] as? JsonObject)?.let { check(it, actionKeys, "$kPath.action") }
                        val longPress = key["longPress"] as? JsonArray ?: continue
                        for ((optIdx, optNode) in longPress.withIndex()) {
                            val opt = optNode as? JsonObject ?: continue
                            val oPath = "$kPath.longPress[$optIdx]"
                            check(opt, optionKeys, oPath)
                            (opt["action"] as? JsonObject)?.let { check(it, actionKeys, "$oPath.action") }
                        }
                    }
                }
            }
            Sniffed.OTHER -> Unit
        }
        return out
    }

    /** 未知键丢弃时补一条 issue（丢了哪些键写进 detail，可查；文件本身照常解码）。 */
    private fun Decoded.withUnknownKeys(tree: JsonObject, sniffed: Sniffed): Decoded {
        val unknown = collectUnknownKeys(tree, sniffed)
        if (unknown.isEmpty()) return this
        val shown = unknown.take(8).joinToString("、")
        return if (unknown.size > 8) {
            copy(issues = issues + skinReadIssue(
                "unknown_keys_dropped", "", skinId,
                template = R.string.skin_issue_unknown_keys_dropped_more, args = listOf(shown, unknown.size - 8),
            ))
        } else {
            copy(issues = issues + skinReadIssue(
                "unknown_keys_dropped", "", skinId,
                template = R.string.skin_issue_unknown_keys_dropped, args = listOf(shown),
            ))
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
        if (asciiIgnored) issues += skinReadIssue("ascii_value_ignored", "", doc.id, template = R.string.skin_issue_ascii_value_ignored)
        if (codesSkipped) issues += skinReadIssue("merged_codes_skipped", "", doc.id, template = R.string.skin_issue_merged_codes_skipped)
        // FMT-m19：longPressDelay 解码即丢，记一条 issue（见文件头损耗清单第 8 条）。
        if (doc.longPressDelay != null) {
            issues += skinReadIssue("long_press_delay_ignored", "", doc.id, template = R.string.skin_issue_long_press_delay_ignored)
        }
        return Decoded(
            skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: id,
            name = doc.name,
            layout = LayoutModel(layoutId = skinIdHint?.takeIf { it.isNotBlank() } ?: id, name = doc.name, rows = rows),
            style = null,
            issues = issues,
        )
    }

    private fun decodeAppearance(
        doc: AppearanceDoc,
        skinIdHint: String?,
        rgbaAppearance: Boolean,
        embeddedAssets: MutableMap<String, ByteArray>,
    ): Decoded? {
        val issues = mutableListOf<SkinIssue>()
        if (doc.formatVersion !in 1..2 || doc.id.isBlank() || doc.name.isBlank() || doc.id != doc.skin.id) return null
        if (doc.candidateBar == null) {
            issues += skinReadIssue("candidate_bar_missing", "", doc.id, template = R.string.skin_issue_candidate_bar_missing)
        }
        val skinStyle = decodeSkin(doc.skin, issues, rgbaAppearance, embeddedAssets) ?: return null
        val panel = doc.candidateBar?.let { AppearanceCandidateBarReader.decode(it, doc.skin.id, issues) ?: return null }
        val style = if (panel != null) skinStyle.copy(externalPanel = panel) else skinStyle
        return Decoded(
            skinId = skinIdHint?.takeIf { it.isNotBlank() } ?: doc.id,
            name = doc.name,
            layout = null,
            style = style,
            issues = issues,
        )
    }

    /** 皮肤文档 → SkinStyle：非法值拒绝整文件（与来源的“非法值仍拒绝”同口径）。 */
    fun decodeSkin(
        doc: SkinDoc,
        issues: MutableList<SkinIssue> = mutableListOf(),
        rgbaAppearance: Boolean = false,
        embeddedAssets: MutableMap<String, ByteArray> = mutableMapOf(),
    ): SkinStyle? {
        if (doc.formatVersion !in 1..2) return null
        if (doc.id.isEmpty() || !doc.id.all { it.isLetterOrDigit() || it == '-' || it == '_' }) return null
        if (doc.name.isBlank()) return null
        if (doc.typography.family !in setOf("system", "rounded", "serif", "monospaced")) return null
        if (doc.typography.weight !in setOf("regular", "medium", "semibold")) return null
        if (!doc.typography.keySize.isFinite() || doc.typography.keySize !in 16.0..28.0) return null
        if (!doc.typography.secondarySize.isFinite() || doc.typography.secondarySize !in 10.0..16.0) return null
        if (!doc.typography.candidateSize.isFinite() || doc.typography.candidateSize !in 8.0..30.0) return null
        if (rgbaAppearance && doc.typography.candidateSize !in 16.0..30.0) return null
        if (!doc.keycap.cornerRadius.isFinite() || doc.keycap.cornerRadius !in 0.0..16.0) return null
        if (!doc.keycap.borderWidth.isFinite() || doc.keycap.borderWidth !in 0.0..2.0) return null
        if (doc.keycap.shadow !in setOf("none", "subtle")) return null
        if (!doc.spacing.visualInsetX.isFinite() || doc.spacing.visualInsetX !in 0.0..6.0) return null
        if (!doc.spacing.visualInsetY.isFinite() || doc.spacing.visualInsetY !in 0.0..6.0) return null
        fun variantColors(variant: SkinVariantDoc?): Map<String, String>? {
            val colors = variant?.colors ?: return null
            val out = linkedMapOf<String, String>()
            for ((k, v) in colors) {
                if (k !in (if (rgbaAppearance) RGBA_COLOR_ROLES else SkinStyle.COLOR_ROLES)) return null
                val sourceValue = if (rgbaAppearance) rgbaToArgbHex(v) ?: return null else v
                val hex = parseSkinHexColor(sourceValue) ?: return null
                // FMT-m17：旧口径 `and 0xFFFFFF` 丢 alpha（半透明角色被写死
                // 不透明）——改用 formatSkinHexColor：FF 时 6 位，否则 8 位。
                out[k] = formatSkinHexColor(hex)
            }
            return out
        }
        val light = variantColors(doc.variants.light)
        val dark = variantColors(doc.variants.dark)
        if (doc.variants.light?.colors != null && light == null) return null
        if (doc.variants.dark?.colors != null && dark == null) return null
        // FMT-m18：未知 background.type 不再静默当无背景——非法值与本函数
        // “非法值拒绝整文件”同口径：记 issue 后拒收。
        for (variant in listOf(doc.variants.light, doc.variants.dark)) {
            val type = variant?.background?.type
            if (type != null && type !in setOf("solid", "gradient", "linearGradient", "image")) {
                issues += skinReadIssue(
                    "background_type_unknown", "", doc.id,
                    template = R.string.skin_issue_background_type_unknown, args = listOf(type),
                )
                return null
            }
        }
        fun background(variant: SkinVariantDoc?): BackgroundProjection? {
            val bg = variant?.background ?: return BackgroundProjection()
            if (rgbaAppearance && !validRgbaBackground(bg)) return null
            return when (bg.type) {
                "solid" -> {
                    val color = bg.color?.let { sourceColor(it, rgbaAppearance) } ?: return null
                    BackgroundProjection(color = color)
                }
                "gradient", "linearGradient" -> {
                    val rawColors = bg.colors ?: listOfNotNull(bg.from, bg.to)
                    if (rawColors.size !in 2..4) return null
                    val colors = rawColors.map { sourceColor(it, rgbaAppearance) ?: return null }
                    if (bg.type == "linearGradient" && bg.colors == null && bg.direction != "vertical") return null
                    val direction = bg.direction ?: "vertical"
                    if (direction !in setOf("vertical", "horizontal", "diagonal")) return null
                    BackgroundProjection(
                        gradient = SkinBackgroundGradient(colors, direction),
                        color = colors.first(),
                    )
                }
                "image" -> {
                    val image = bg.image ?: return null
                    val align = bg.align
                    if (rgbaAppearance && align !in setOf("top", "center", "bottom")) return null
                    val asset = if (rgbaAppearance && image.startsWith("data:image/")) {
                        val bytes = decodeRgbaAppearanceImage(image) ?: return null
                        val assetId = "appearance_bg_${UserBackgroundStoreLogic.sha256Hex(bytes).take(16)}.${UserBackgroundStoreLogic.detectExtension(bytes)}"
                        embeddedAssets[assetId] = bytes
                        assetId
                    } else image
                    BackgroundProjection(image = asset, align = align)
                }
                else -> return null
            }
        }
        if (rgbaAppearance && doc.formatVersion == 1 && hasRgbaV2Feature(doc)) return null
        val lightBg = background(doc.variants.light) ?: return null
        val darkBg = background(doc.variants.dark) ?: return null
        val lightBgColor = lightBg.color
        val lightBgImage = lightBg.image
        val darkBgColor = darkBg.color
        val darkBgImage = darkBg.image
        val unresolvedImage = listOf(doc.variants.light?.background, doc.variants.dark?.background)
            .any { it?.type == "image" && !it.image.orEmpty().startsWith("data:image/") }
        if (unresolvedImage) {
            issues += skinReadIssue("image_background_unresolved", "", doc.id, template = R.string.skin_issue_image_background_unresolved)
        }
        // SK-N2 按键动效：主题级规格与动效表（缺关键字段的定义整条
        // 丢弃并记一条 issue，不拒整包；非法规格字段已在解析内逐项回落）。
        val animations = mutableMapOf<String, com.jobeen.hime.skin.model.KeyAnimationDef>()
        for ((name, defJson) in doc.animations) {
            val def = com.jobeen.hime.skin.model.parseKeyAnimationDef(defJson)
            if (def == null) {
                issues += skinReadIssue("key_animation_dropped", name, doc.id)
            } else {
                animations[name] = def
            }
        }
        return SkinStyle(
            colors = light ?: emptyMap(),
            darkColors = dark ?: emptyMap(),
            backgroundImage = lightBgImage,
            darkBackgroundImage = darkBgImage,
            backgroundImageAlign = lightBg.align,
            darkBackgroundImageAlign = darkBg.align,
            backgroundColor = lightBgColor,
            darkBackgroundColor = darkBgColor,
            backgroundGradient = lightBg.gradient,
            darkBackgroundGradient = darkBg.gradient,
            explicitBackgroundVariants = rgbaAppearance || doc.explicitBackgroundVariants,
            typography = SkinStyle.Typography(
                keySize = doc.typography.keySize,
                secondarySize = doc.typography.secondarySize,
                candidateSize = doc.typography.candidateSize,
                family = doc.typography.family,
                weight = doc.typography.weight,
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
            keyAnimation = doc.keyAnimation?.let {
                com.jobeen.hime.skin.model.parseKeyAnimationSpec(it)
            },
            spaceAnimation = doc.spaceAnimation?.let {
                com.jobeen.hime.skin.model.parseKeyAnimationSpec(it)
            },
            animations = animations,
            // M-I7：单键样式随皮肤文档保留（Hime 自有扩展字段）。
            keyStyles = doc.keyStyles,
        )
    }

    /**
     * 布局动作种 → 强类型动作。无 Hime 等价物的种（跨布局页切换、日文假名、
     * 模式循环）记 issue 后落空操作，不编造目标。
     */
    /**
     * FMT-m34：本表只用于外观/布局 JSON 格式（动作种 → 动作），
     * 不保证跨格式同 token 同义（另四张表见 ThemeModelBuilder.mapClickAction、
     * LayoutYamlCodec.tokenToAction、BdsSkinParser.mapAction、
     * LayoutPackReader.mapKeyName 各表头注）。
     */
    fun mapAction(action: LayoutActionDoc, issues: MutableList<SkinIssue>): SkinAction? {
        return when (action.type) {
            "code", "literal" -> {
                val v = action.value
                if (v.isNullOrEmpty()) {
                    issues += skinReadIssue("action_missing_value", "", template = R.string.skin_issue_action_missing_value, args = listOf(action.type))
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
                    issues += skinReadIssue("unknown_page_target", "", template = R.string.skin_issue_unknown_page_target, args = listOf(action.value.orEmpty()))
                    null
                }
            }
            "languageSwitch" -> SkinAction.Command(WhitelistAction.SWITCH_SYSTEM_IME)
            "modeSwitch", "layoutPageSwitch", "symbolLock", "kana", "kanaModifier" -> {
                issues += skinReadIssue("action_unsupported", "", template = R.string.skin_issue_action_unsupported, args = listOf(action.type))
                SkinAction.Command(WhitelistAction.NONE)
            }
            // FMT-m20：未知动作种与已知无等价物同口径——记 issue 后落空操作，
            // 不再拒收整文件（单个未知键动作不该炸掉整套可用布局；空值、
            // 未知 pageSwitch 目标仍属畸形动作，保持拒收）。
            else -> {
                issues += skinReadIssue("unknown_action", "", template = R.string.skin_issue_unknown_action, args = listOf(action.type))
                SkinAction.Command(WhitelistAction.NONE)
            }
        }
    }
}
