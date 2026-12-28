package com.jobeen.hime.skin.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/**
 * 图像描述机制（审计 D 项）：对端 fileImage / assetImage 的 Hime 模型。
 *
 * 本文件只做纯模型与纯几何（无 Android 依赖，可直接单测）：
 * - 精灵图（sprite sheet）：一张位图 + 一张子图名 → 矩形／9-patch
 *   内边距映射表。对端资源文件即此形（`<sheet>.yaml`：名 →
 *   `{rect: {x, y, width, height}, insets: {top, bottom, left, right}}`，
 *   单位皆源图像素）；Hime 皮肤 JSON 顶层 `sprites` 节点承载同表
 *   （sheet 资产逻辑 id → 子图名 → 帧）。
 * - 样式描述：`{buttonStyleType: "fileImage", normalImage: {file, image},
 *   highlightImage?, contentMode?, insets?}`；`file` = 精灵图资产
 *   逻辑 id，`image` = 子图名。`insets`（样式层）存在时优先于
 *   精灵表层帧 insets（实测：工具栏圆图的拉伸边 19 由样式层给，
 *   其精灵表无 insets；浮层图的 63 由精灵表给，样式层无 insets）。
 * - 9-patch 内边距语义：四边为不拉伸的边框宽（源图像素）；中间
 *   与四边中段拉伸，角部保持源尺寸。样式层 insets 与帧 insets
 *   皆按此解；单边超边长时解析期记 issue 并钳制到边长。
 * - contentMode（对端同名）：scaleToFill 拉伸铺满、scaleAspectFit
 *   等比适应（留空）、scaleAspectFill 等比铺满（裁剪）、center
 *   原尺寸居中；缺失默认 scaleToFill（背景图语义：无模式即铺满）。
 *   [ImageContentMode.scaleTypeName] 为对应的 Android ScaleType
 *   名（字符串，避免纯层引入 Android 类型；渲染层按名转 ScaleType）。
 * - assetImage（对端同名）：App 内置图（非包内资产），名由调用
 *   方提供的内置图解析回调映射；无映射时渲染回退（不画背景），
 *   解析层不判定名是否有效。
 * - 变体选择规则（渲染层执行，此处定口径）：按压态优先用
 *   highlight（子图／资产）；highlight 缺失或解析失败时回退
 *   normal；normal 缺失或失败时整描述失效（不画，不崩溃）。
 * - 子图查无的回退：帧查无 = 整张精灵图（rect = 全图，insets = 0），
 *   而非失效——与旧整图口径一致；样式层 insets 若存在仍生效。
 * - 点九 chunk 解析（§3.1-23，新增能力）：编译后 .9.png 内嵌的
 *   npTc 块（AOSP Res_png_9patch 布局）可解析为 [NinePatchChunk]，
 *   分段 → cap 边框（[NinePatchChunk.toCapInsets]）、padding →
 *   内容区（[NinePatchChunk.contentRect]，滑动副标签只许落在
 *   内容区内）。解析失败／超限一律返回 null，调用方回退旧口径
 *   （样式／帧 insets 的切片绘制），不崩溃、不丢图。
 */

/** 点九图单边上限（px）与文件上限（字节），与来源口径一致。 */
const val NINE_PATCH_MAX_SIDE_PX = 2048
const val NINE_PATCH_MAX_BYTES = 16 * 1024 * 1024

/** 精灵图子图矩形（源图像素；x/y 为左上角）。 */
data class SpriteRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {
    val isEmpty: Boolean get() = width <= 0 || height <= 0
}

/** 9-patch 不拉伸边框（源图像素；left/right 钳制到宽，top/bottom 钳制到高）。 */
data class SpriteInsets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val isZero: Boolean get() = left == 0 && top == 0 && right == 0 && bottom == 0

    /** 按给定边长钳制各边（负值归 0，超边长钳到边长）。 */
    fun clampedTo(width: Int, height: Int): SpriteInsets = SpriteInsets(
        left = left.coerceIn(0, width.coerceAtLeast(0)),
        top = top.coerceIn(0, height.coerceAtLeast(0)),
        right = right.coerceIn(0, width.coerceAtLeast(0)),
        bottom = bottom.coerceIn(0, height.coerceAtLeast(0)),
    )

    companion object {
        val ZERO = SpriteInsets()
    }
}

/** 精灵图一帧：子图矩形 + 该帧的 9-patch 边框（缺失为 0）。 */
data class SpriteFrame(
    val rect: SpriteRect,
    val insets: SpriteInsets = SpriteInsets.ZERO,
)

/** 精灵图引用：sheet 资产逻辑 id + 子图名。 */
@Serializable
data class SkinImageRef(
    val file: String,
    val image: String,
)

/** 内容模式（对端同名）与对应的 Android ScaleType 名。 */
@Serializable
enum class ImageContentMode(val jsonName: String, val scaleTypeName: String) {
    SCALE_TO_FILL("scaleToFill", "FIT_XY"),
    SCALE_ASPECT_FIT("scaleAspectFit", "FIT_CENTER"),
    SCALE_ASPECT_FILL("scaleAspectFill", "CENTER_CROP"),
    CENTER("center", "CENTER"),
    ;

    companion object {
        fun byJsonName(name: String?): ImageContentMode? =
            entries.firstOrNull { it.jsonName == name }
    }
}

/** 图像描述：包内精灵图（fileImage）。 */
sealed interface SkinImageDescriptor {
    /** 包内精灵图描述：常态子图必备，高亮子图可选，样式层 insets 可选。 */
    data class File(
        val normal: SkinImageRef,
        val highlight: SkinImageRef?,
        val contentMode: ImageContentMode,
        /** 样式层 9-patch 边框；null = 用帧 insets。 */
        val insets: SpriteInsets?,
    ) : SkinImageDescriptor

}

/** 查帧：描述常态／高亮子图在映射表中的帧；查无返回 null（调用方按整图计）。 */
fun lookupSpriteFrame(
    descriptor: SkinImageDescriptor.File,
    spriteMaps: Map<String, Map<String, SpriteFrame>>,
    highlight: Boolean,
): SpriteFrame? {
    val ref = if (highlight) descriptor.highlight ?: descriptor.normal else descriptor.normal
    return spriteMaps[ref.file]?.get(ref.image)
}

/**
 * 解析皮肤 JSON 顶层 `sprites` 节点（M-R2，纯函数，供单测与
 * AppearanceJsonReader 共用）：sheet 资产逻辑 id → 子图名 →
 * `{rect: {x, y, width, height}, insets?: {left, top, right, bottom}}`。
 * 错型条目只跳过该帧／该表（M-F1 口径：安全取型，不拒整包）：
 * 非对象、缺 rect、边长非正、坐标为负一律跳过；insets 缺边为 0，
 * 非法边归 0。null／非对象返回空表。
 */
fun parseSpriteMaps(element: JsonElement?): Map<String, Map<String, SpriteFrame>> {
    val root = element as? JsonObject ?: return emptyMap()
    val out = mutableMapOf<String, Map<String, SpriteFrame>>()
    for ((sheetId, sheetElement) in root) {
        val sheet = sheetElement as? JsonObject ?: continue
        val frames = mutableMapOf<String, SpriteFrame>()
        for ((name, frameElement) in sheet) {
            parseSpriteFrame(frameElement)?.let { frames[name] = it }
        }
        if (frames.isNotEmpty()) out[sheetId] = frames
    }
    return out
}

private fun parseSpriteFrame(element: JsonElement): SpriteFrame? {
    val obj = element as? JsonObject ?: return null
    val rect = obj["rect"] as? JsonObject ?: return null
    fun num(key: String): Int? = (rect[key] as? JsonPrimitive)?.intOrNull
    val x = num("x") ?: return null
    val y = num("y") ?: return null
    val width = num("width") ?: return null
    val height = num("height") ?: return null
    if (x < 0 || y < 0 || width <= 0 || height <= 0) return null
    val insetsObj = obj["insets"] as? JsonObject
    fun inset(key: String): Int =
        (insetsObj?.get(key) as? JsonPrimitive)?.intOrNull?.coerceAtLeast(0) ?: 0
    return SpriteFrame(
        SpriteRect(x, y, width, height),
        SpriteInsets(
            left = inset("left"),
            top = inset("top"),
            right = inset("right"),
            bottom = inset("bottom"),
        ),
    )
}

/**
 * 合并两份精灵图表（M-R2，纯函数）：[over] 逐帧覆盖 [base]；
 * 同 sheet 不同子图名并存，同名帧取 [over]。样式文件优先于布局文件。
 */
fun mergeSpriteMaps(
    base: Map<String, Map<String, SpriteFrame>>,
    over: Map<String, Map<String, SpriteFrame>>,
): Map<String, Map<String, SpriteFrame>> {
    if (base.isEmpty()) return over
    if (over.isEmpty()) return base
    val out = base.toMutableMap()
    for ((sheetId, frames) in over) {
        out[sheetId] = (out[sheetId] ?: emptyMap()) + frames
    }
    return out
}

/** 生效 9-patch 边框：样式层优先，次为帧，皆无为 0（按帧边长钳制）。 */
fun effectiveCapInsets(
    descriptor: SkinImageDescriptor.File,
    frame: SpriteFrame?,
): SpriteInsets {
    if (descriptor.insets != null) {
        val size = frame?.rect
        return if (size != null) {
            descriptor.insets.clampedTo(size.width, size.height)
        } else {
            descriptor.insets
        }
    }
    return frame?.insets ?: SpriteInsets.ZERO
}

/**
 * 帧裁剪矩形（按 sheet 尺寸钳制）：帧与 sheet 无交集返回 null
 * （调用方按整描述失效计）；否则返回交集矩形。
 */
fun SpriteFrame.cropRect(sheetWidth: Int, sheetHeight: Int): SpriteRect? {
    if (sheetWidth <= 0 || sheetHeight <= 0) return null
    val left = rect.x.coerceIn(0, sheetWidth)
    val top = rect.y.coerceIn(0, sheetHeight)
    val right = (rect.x + rect.width).coerceIn(0, sheetWidth)
    val bottom = (rect.y + rect.height).coerceIn(0, sheetHeight)
    if (right <= left || bottom <= top) return null
    return SpriteRect(left, top, right - left, bottom - top)
}

/** 查帧结果的裁剪口径：帧缺失 = 整图；帧存在但与 sheet 无交集 = null（脏数据，整描述失效）。 */
fun cropOrFull(frame: SpriteFrame?, sheetWidth: Int, sheetHeight: Int): SpriteRect? {
    if (frame == null) {
        if (sheetWidth <= 0 || sheetHeight <= 0) return null
        return SpriteRect(0, 0, sheetWidth, sheetHeight)
    }
    return frame.cropRect(sheetWidth, sheetHeight)
}

/**
 * 9-patch 切片几何（纯函数；渲染层按此切图绘制）。
 * 源空间为 sheet 像素，目标空间为绘制 bounds 像素；cap 边框在
 * 目标空间按源像素等量取（调用方在需要时先按 density 缩放）。
 * 边框为 0 的行／列不产生切片；拉伸区不存在（边框盖满）时
 * 返回空表（调用方回退整图 contentMode 绘制）。
 */
data class NinePatchSlice(
    val srcLeft: Int,
    val srcTop: Int,
    val srcRight: Int,
    val srcBottom: Int,
    val dstLeft: Float,
    val dstTop: Float,
    val dstRight: Float,
    val dstBottom: Float,
)

fun ninePatchSlices(
    sheetWidth: Int,
    sheetHeight: Int,
    frame: SpriteRect,
    insets: SpriteInsets,
    dstWidth: Float,
    dstHeight: Float,
): List<NinePatchSlice> {
    if (sheetWidth <= 0 || sheetHeight <= 0 || dstWidth <= 0f || dstHeight <= 0f) {
        return emptyList()
    }
    val caps = insets.clampedTo(frame.width, frame.height)
    val stretchW = frame.width - caps.left - caps.right
    val stretchH = frame.height - caps.top - caps.bottom
    if (stretchW <= 0 && stretchH <= 0) return emptyList()
    // 源切分点（帧内坐标 → sheet 绝对坐标）。
    val srcX = listOf(0, caps.left, caps.left + stretchW, frame.width)
    val srcY = listOf(0, caps.top, caps.top + stretchH, frame.height)
    // 目标切分点：边框段保持源像素宽，拉伸段吃剩余目标宽。
    fun dstCuts(total: Float, capA: Int, stretch: Int, capB: Int): List<Float> {
        val a = capA.toFloat()
        val b = capB.toFloat()
        return if (stretch > 0) {
            listOf(0f, a, (total - b).coerceAtLeast(a), total)
        } else {
            // 无拉伸段：两边框按比例压入目标宽（不溢出）。
            val sum = (capA + capB).toFloat()
            if (sum <= 0f) {
                listOf(0f, 0f, total, total)
            } else {
                val mid = total * capA / sum
                listOf(0f, mid, mid, total)
            }
        }
    }
    val dstX = dstCuts(dstWidth, caps.left, stretchW, caps.right)
    val dstY = dstCuts(dstHeight, caps.top, stretchH, caps.bottom)
    val slices = ArrayList<NinePatchSlice>()
    for (row in 0 until 3) {
        for (col in 0 until 3) {
            val sLeft = frame.x + srcX[col]
            val sTop = frame.y + srcY[row]
            val sRight = frame.x + srcX[col + 1]
            val sBottom = frame.y + srcY[row + 1]
            val dLeft = dstX[col]
            val dTop = dstY[row]
            val dRight = dstX[col + 1]
            val dBottom = dstY[row + 1]
            if (sRight <= sLeft || sBottom <= sTop) continue
            if (dRight <= dLeft || dBottom <= dTop) continue
            slices += NinePatchSlice(sLeft, sTop, sRight, sBottom, dLeft, dTop, dRight, dBottom)
        }
    }
    return slices
}

/** contentMode 绘制矩形（纯函数；渲染层按此在 bounds 内放位图）。 */
data class ContentModeRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/** 按 contentMode 算位图在 bounds 内的目标矩形（center 不缩放）。 */
fun contentModeDstRect(
    mode: ImageContentMode,
    bitmapWidth: Int,
    bitmapHeight: Int,
    boundsWidth: Float,
    boundsHeight: Float,
): ContentModeRect {
    if (bitmapWidth <= 0 || bitmapHeight <= 0 || boundsWidth <= 0f || boundsHeight <= 0f) {
        return ContentModeRect(0f, 0f, boundsWidth.coerceAtLeast(0f), boundsHeight.coerceAtLeast(0f))
    }
    return when (mode) {
        ImageContentMode.SCALE_TO_FILL -> ContentModeRect(0f, 0f, boundsWidth, boundsHeight)
        ImageContentMode.CENTER -> {
            val w = bitmapWidth.toFloat()
            val h = bitmapHeight.toFloat()
            ContentModeRect(
                (boundsWidth - w) / 2f, (boundsHeight - h) / 2f,
                (boundsWidth + w) / 2f, (boundsHeight + h) / 2f,
            )
        }
        ImageContentMode.SCALE_ASPECT_FIT -> {
            val scale = minOf(boundsWidth / bitmapWidth, boundsHeight / bitmapHeight)
            val w = bitmapWidth * scale
            val h = bitmapHeight * scale
            ContentModeRect(
                (boundsWidth - w) / 2f, (boundsHeight - h) / 2f,
                (boundsWidth + w) / 2f, (boundsHeight + h) / 2f,
            )
        }
        ImageContentMode.SCALE_ASPECT_FILL -> {
            val scale = maxOf(boundsWidth / bitmapWidth, boundsHeight / bitmapHeight)
            val w = bitmapWidth * scale
            val h = bitmapHeight * scale
            ContentModeRect(
                (boundsWidth - w) / 2f, (boundsHeight - h) / 2f,
                (boundsWidth + w) / 2f, (boundsHeight + h) / 2f,
            )
        }
    }
}

/**
 * 点九 chunk（§3.1-23）：编译后 .9.png 内嵌 npTc 块的解析结果。
 *
 * 字节布局（AOSP `Res_png_9patch` 序列化口径，int32 小端）：
 * `wasDeserialized(1B) numXDivs(1B) numYDivs(1B) numColors(1B)
 * xDivs[numXDivs] yDivs[numYDivs] colors[numColors]
 * paddingLeft paddingRight paddingTop paddingBottom`。
 * xDivs/yDivs 成对出现（每对 = 一段拉伸区的起／止）；colors 为
 * 区域实色提示，绘制不用、解析保留；padding 为内容区内边距
 * （源图像素），缺失时为 0。
 */
data class NinePatchChunk(
    val xDivs: List<Int>,
    val yDivs: List<Int>,
    val colors: List<Int>,
    /** 内容区内边距（源图像素；左／上／右／下）。 */
    val padding: SpriteInsets = SpriteInsets.ZERO,
) {
    /**
     * cap 边框（源图像素）：左 = 首个 xDiv，右 = 宽 − 末个 xDiv，
     * 上／下同理；无分段时全为 0。任一分段越界返回 null（脏数据，
     * 调用方按整描述失效计，不静默钳制）。
     */
    fun toCapInsets(imageWidth: Int, imageHeight: Int): SpriteInsets? {
        if (imageWidth <= 0 || imageHeight <= 0) return null
        if (xDivs.any { it < 0 || it > imageWidth }) return null
        if (yDivs.any { it < 0 || it > imageHeight }) return null
        return SpriteInsets(
            left = xDivs.firstOrNull() ?: 0,
            top = yDivs.firstOrNull() ?: 0,
            right = imageWidth - (xDivs.lastOrNull() ?: imageWidth),
            bottom = imageHeight - (yDivs.lastOrNull() ?: imageHeight),
        )
    }

    /**
     * 内容区（源图像素）：padding 内缩后的矩形；padding 盖满
     * 整图（退化）返回 null（调用方按无约束计，不造空区）。
     */
    fun contentRect(imageWidth: Int, imageHeight: Int): SpriteRect? {
        if (imageWidth <= 0 || imageHeight <= 0) return null
        val w = imageWidth - padding.left - padding.right
        val h = imageHeight - padding.top - padding.bottom
        if (w <= 0 || h <= 0) return null
        return SpriteRect(padding.left, padding.top, w, h)
    }

    /**
     * 内容区映射到键面像素：源像素按每轴均匀缩放（与平台
     * NinePatchDrawable 取 padding 的口径一致：padding 只按
     * density 缩放，不随拉伸段二次缩放）。退化／尺寸非法返回 null。
     */
    fun contentRectPx(
        imageWidth: Int,
        imageHeight: Int,
        boundsWidth: Float,
        boundsHeight: Float,
    ): ContentModeRect? =
        ninePatchContentRectPx(padding, imageWidth, imageHeight, boundsWidth, boundsHeight)
}

/**
 * 内容区（padding 内缩）映射到键面像素：源像素按每轴均匀缩放
 * （与平台 NinePatchDrawable 取 padding 的口径一致：padding 只按
 * density 缩放，不随拉伸段二次缩放）。退化／尺寸非法返回 null。
 */
fun ninePatchContentRectPx(
    padding: SpriteInsets,
    imageWidth: Int,
    imageHeight: Int,
    boundsWidth: Float,
    boundsHeight: Float,
): ContentModeRect? {
    if (boundsWidth <= 0f || boundsHeight <= 0f) return null
    if (imageWidth <= 0 || imageHeight <= 0) return null
    val w = imageWidth - padding.left - padding.right
    val h = imageHeight - padding.top - padding.bottom
    if (w <= 0 || h <= 0) return null
    val scaleX = boundsWidth / imageWidth
    val scaleY = boundsHeight / imageHeight
    return ContentModeRect(
        padding.left * scaleX,
        padding.top * scaleY,
        (padding.left + w) * scaleX,
        (padding.top + h) * scaleY,
    )
}

/** 点九图上限：单边 ≤ [NINE_PATCH_MAX_SIDE_PX]、文件 ≤ [NINE_PATCH_MAX_BYTES]。 */
fun isWithinNinePatchLimits(byteSize: Long, width: Int, height: Int): Boolean {
    if (byteSize < 0 || byteSize > NINE_PATCH_MAX_BYTES) return false
    if (width <= 0 || height <= 0) return false
    return width <= NINE_PATCH_MAX_SIDE_PX && height <= NINE_PATCH_MAX_SIDE_PX
}

private fun List<Int>.isStrictlyIncreasingNonNegative(): Boolean {
    var prev = -1
    for (v in this) {
        if (v <= prev) return false
        prev = v
    }
    return true
}

/**
 * 解析 npTc 块载荷（不含 PNG 外壳）。任一脏数据返回 null：
 * wasDeserialized != 1、分段不成对、长度不足、分段不严格递增
 * 或为负、padding 为负、padding 残尾 1–15 字节。
 * padding 须整 16 字节才认；无尾字节 = 无 padding（全 0）。
 */
fun parseNinePatchChunk(bytes: ByteArray): NinePatchChunk? {
    if (bytes.size < 4) return null
    if (bytes[0] != 1.toByte()) return null
    val numXDivs = bytes[1].toInt() and 0xFF
    val numYDivs = bytes[2].toInt() and 0xFF
    val numColors = bytes[3].toInt() and 0xFF
    if (numXDivs % 2 != 0 || numYDivs % 2 != 0) return null
    val need = 4 + 4 * (numXDivs + numYDivs + numColors)
    if (bytes.size < need) return null
    var at = 4
    fun intLE(): Int {
        val v = (bytes[at].toInt() and 0xFF) or
            ((bytes[at + 1].toInt() and 0xFF) shl 8) or
            ((bytes[at + 2].toInt() and 0xFF) shl 16) or
            ((bytes[at + 3].toInt() and 0xFF) shl 24)
        at += 4
        return v
    }
    val xDivs = List(numXDivs) { intLE() }
    val yDivs = List(numYDivs) { intLE() }
    val colors = List(numColors) { intLE() }
    if (!xDivs.isStrictlyIncreasingNonNegative()) return null
    if (!yDivs.isStrictlyIncreasingNonNegative()) return null
    val padding = when (val rest = bytes.size - at) {
        0 -> SpriteInsets.ZERO
        in 16..Int.MAX_VALUE -> {
            val left = intLE()
            val right = intLE()
            val top = intLE()
            val bottom = intLE()
            if (left < 0 || right < 0 || top < 0 || bottom < 0) return null
            SpriteInsets(left = left, top = top, right = right, bottom = bottom)
        }
        else -> return null
    }
    return NinePatchChunk(xDivs, yDivs, colors, padding)
}

/**
 * 在 PNG 字节里找 npTc 块并返回其载荷（拷贝）。CRC 不校验
 * （只找块，不验图完整性；解码层另有像素预算）。
 * 非 PNG、无 npTc、块长度越界、输入超 [NINE_PATCH_MAX_BYTES]
 * 一律返回 null。
 */
fun findNinePatchChunk(pngBytes: ByteArray): ByteArray? {
    if (pngBytes.size > NINE_PATCH_MAX_BYTES) return null
    val signature = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )
    if (pngBytes.size < signature.size) return null
    if (!signature.indices.all { pngBytes[it] == signature[it] }) return null
    var at = signature.size
    while (at + 8 <= pngBytes.size) {
        val length = ((pngBytes[at].toLong() and 0xFF) shl 24) or
            ((pngBytes[at + 1].toLong() and 0xFF) shl 16) or
            ((pngBytes[at + 2].toLong() and 0xFF) shl 8) or
            (pngBytes[at + 3].toLong() and 0xFF)
        val type = String(pngBytes, at + 4, 4, Charsets.US_ASCII)
        val dataStart = at + 8
        // 数据 + CRC 须完整落在输入内，否则不越界读。
        if (length > (pngBytes.size - dataStart - 4).toLong()) return null
        if (type == "npTc") {
            return pngBytes.copyOfRange(dataStart, dataStart + length.toInt())
        }
        if (type == "IEND") return null
        at = dataStart + length.toInt() + 4
    }
    return null
}

/**
 * PNG 字节 + 图尺寸 → chunk：先过上限门（2048px／16MB），再找
 * npTc 块解析；分段越界返回 null（坐标与解出位图对不上）。
 * padding 退化（盖满整图）不拒：内容区只在副标签钳制时用，
 * 退化按无约束计。
 */
fun parseNinePatchPng(
    pngBytes: ByteArray,
    imageWidth: Int,
    imageHeight: Int,
): NinePatchChunk? {
    if (!isWithinNinePatchLimits(pngBytes.size.toLong(), imageWidth, imageHeight)) {
        return null
    }
    val payload = findNinePatchChunk(pngBytes) ?: return null
    val chunk = parseNinePatchChunk(payload) ?: return null
    if (chunk.toCapInsets(imageWidth, imageHeight) == null) return null
    return chunk
}

fun scaleSpriteFrame(frame: SpriteFrame, scaleX: Double, scaleY: Double): SpriteFrame {
    if (!scaleX.isFinite() || !scaleY.isFinite() || scaleX <= 0 || scaleY <= 0) return frame
    val left = kotlin.math.floor(frame.rect.x * scaleX).toInt()
    val top = kotlin.math.floor(frame.rect.y * scaleY).toInt()
    val right = kotlin.math.ceil((frame.rect.x.toLong() + frame.rect.width) * scaleX).toInt()
    val bottom = kotlin.math.ceil((frame.rect.y.toLong() + frame.rect.height) * scaleY).toInt()
    return SpriteFrame(
        SpriteRect(left, top, (right - left).coerceAtLeast(1), (bottom - top).coerceAtLeast(1)),
        SpriteInsets(
            left = (frame.insets.left * scaleX).toInt(), right = (frame.insets.right * scaleX).toInt(),
            top = (frame.insets.top * scaleY).toInt(), bottom = (frame.insets.bottom * scaleY).toInt(),
        ),
    )
}
