package com.jobeen.hime.skin.image

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.jobeen.hime.data.App
import com.jobeen.hime.base.log.DiagLog
import com.jobeen.hime.skin.model.NINE_PATCH_MAX_BYTES
import com.jobeen.hime.skin.model.NinePatchChunk
import com.jobeen.hime.skin.model.parseNinePatchPng
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 皮肤图片资产纯逻辑（无 Android 依赖，主机单测直测）：
 * 资产 id 安全校验、降采样倍数、候选文件名生成。
 */
internal object SkinImageStoreLogic {

    const val MAX_ASSET_ID_LENGTH = 200

    /**
     * 解码后的位图缓存总字节红线（32 MiB LRU 上限）。
     * 淘汰不 recycle（见 [SkinImageStore] 的 S10 结论），靠 GC + 本上限兜底。
     */
    const val MAX_CACHE_BYTES = 32 * 1024 * 1024

    /** 无请求尺寸时的解码最长边上限，避免超大图打爆内存。 */
    const val MAX_DECODE_DIMENSION = 1024

    /**
     * 解码层像素预算（2400 万像素）：bounds 乘积超限直接拒解，不读像素。
     * 与导入校验层（[MAX_IMPORT_IMAGE_BYTES] / [MAX_IMPORT_IMAGE_SIDE_PX]）
     * 分层：导入层拦文件，解码层拦像素，两层数字各司其职。
     */
    const val MAX_DECODE_PIXELS = 24_000_000L

    /**
     * 导入校验层上限（皮肤包图片落盘前检查，只读文件头/字节数，
     * 绝不先解像素）：单文件 1 MiB，单边 4096 px。
     */
    const val MAX_IMPORT_IMAGE_BYTES = 1_048_576L
    const val MAX_IMPORT_IMAGE_SIDE_PX = 4096

    val IMAGE_EXTENSIONS: List<String> = listOf("png", "jpg", "jpeg", "webp", "gif")

    /** 资产 id 安全校验：拒绝绝对路径、穿越、空白与超长。 */
    fun isSafeAssetId(id: String): Boolean {
        if (id.isBlank() || id.length > MAX_ASSET_ID_LENGTH) return false
        if (id.startsWith("/") || id.contains("..")) return false
        if (id.any { it.isWhitespace() || it == '\\' }) return false
        return id.all { it.isLetterOrDigit() || it in "_-./" }
    }

    /** 是否 GIF 动图资产（背景动图播放判定；无扩展名不猜）。 */
    fun isGifAsset(id: String): Boolean =
        id.endsWith(".gif", ignoreCase = true)

    /** 是否已带图片扩展名。 */
    fun hasImageExtension(id: String): Boolean =
        IMAGE_EXTENSIONS.any { id.endsWith(".$it", ignoreCase = true) }

    /** 由资产 id 生成候选文件名列表（带扩展名时只返回自身）。 */
    fun candidateNames(id: String): List<String> =
        if (hasImageExtension(id)) {
            listOf(id)
        } else {
            IMAGE_EXTENSIONS.map { "$id.$it" }
        }

    /**
     * 降采样倍数（2 的幂）。reqW/reqH<=0 时按 [MAX_DECODE_DIMENSION] 封顶。
     * cover 口径：倍数只在两边减半后仍不小于请求尺寸时才翻倍，解出图
     * 在两边都不小于请求尺寸（源图本身小于请求尺寸时原样解出，不放大）。
     */
    fun sampleSizeFor(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
        if (srcW <= 0 || srcH <= 0) return 1
        val w = if (reqW > 0) reqW else MAX_DECODE_DIMENSION
        val h = if (reqH > 0) reqH else MAX_DECODE_DIMENSION
        var size = 1
        while (srcW / (size * 2) >= w && srcH / (size * 2) >= h) {
            size *= 2
        }
        return size
    }

    /** 位图字节估算（宽*高*4）。 */
    fun bitmapBytes(width: Int, height: Int): Int = width * height * 4
}

/**
 * 皮肤图片资产供给（原生实现）：接回 v3 死壳删除后断掉的图片链。
 *
 * 供给优先级：皮肤库目录 skins/assets → 内置 assets（skin/native 优先）。
 * 自定义路与内置路同一口径：同一缓存、同一采样、同一像素预算，
 * 不分两路（快照背景图也走本供给，不再另起同步解码）。
 * 解码在专用后台单线程执行，回调切回主线程；失败一律回 null，
 * 调用方以颜色键面回落。解码不在按键热路径同步执行。
 *
 * S10 结论——淘汰/清空时不 recycle：回调出去的 Bitmap 会被调用方
 * 挂成视图背景或画进 Drawable，正在绘制的帧仍可能引用它；此时
 * recycle 会让绘制崩溃。淘汰只清缓存引用，靠 GC 回收 + 32 MiB
 * LRU 上限兜底（与通用异步图片管线的通行做法一致；只有“转存后
 * 源位图确定无人用”的点才可 recycle，本供给没有这种点）。
 *
 * 线程生命周期：解码线程是进程级守护单线程（`hime-skin-image`），
 * 随应用进程走，无显式关闭；主题切换只靠 [invalidate] 的世代号
 * 作废在途任务，不停线程、不重建线程。
 */
object SkinImageStore {


    private data class CacheKey(val assetId: String, val reqW: Int, val reqH: Int)

    private val lock = Any()
    private val cachedBytes = AtomicInteger(0)
    private val cache = LinkedHashMap<CacheKey, Bitmap>(16, 0.75f, true)

    /** 世代号：[invalidate] 时 +1，在途解码任务凭它判定是否已过期。 */
    @Volatile
    private var generation = 0

    private val decoder = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "hime-skin-image").apply { isDaemon = true }
    }
    // M-R8 补记：主线程 Handler 须懒加载——类加载即触 Looper 会让纯 JVM
    // 单测在首次触及 SkinImageStore 时即抛 ExceptionInInitializerError
    //（invalidate/peek 路径根本不发回调，不应为建 Handler 付出代价）。
    // 真机上首次 request() 回调时才建，与之前行为一致。
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    /**
     * P-04 在途请求表（Coil 模式，不引依赖）：同 [CacheKey] + 同世代只解一次，
     * 多回调共享结果。世代已变的新请求不加入旧任务（否则切换后新请求会被
     * 旧任务带偏回 null），而是另起自己的解码任务。
     */
    private data class InFlightEntry(
        val generation: Int,
        val callbacks: MutableList<(Bitmap?) -> Unit>,
    )

    private val inFlight = mutableMapOf<CacheKey, InFlightEntry>()

    /**
     * m8/m-12：解码失败统一记诊断日志（只记资产 id 与失败原因元数据，
     * 不记位图内容）。每个失败点只在最低层记一次，避免双记：
     * decode/decodeBytes/decodeNinePatchSheet/readAssetBytes 的
     * null 返回点记原因；request/requestBytes/requestNinePatchSheet
     * 的 catch 只记 exception（解码中抛出的异常）。
     */
    private fun logDecodeFailure(assetId: String, reason: String) {
        DiagLog.w(
            "skin-image", "decode_failed",
            mapOf("assetId" to assetId, "reason" to reason),
        )
    }

    /** 同步取缓存（未命中返回 null）。 */
    fun peek(assetId: String, reqW: Int = 0, reqH: Int = 0): Bitmap? {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return null
        val key = CacheKey(assetId, reqW, reqH)
        synchronized(lock) { return cache[key] }
    }

    /**
     * 异步请求位图：命中缓存直接主线程回调，未命中后台解码后再回调。
     * P-04：同资产同尺寸的并发请求合并为一次解码，多回调共享结果。
     * 回调恒在主线程触发；失败回调 null。请求时记下世代号，解完时
     * 世代已变（主题已切换）则丢弃结果、不进缓存、回调 null。
     */
    fun request(
        context: Context,
        assetId: String,
        reqW: Int = 0,
        reqH: Int = 0,
        onBitmap: (Bitmap?) -> Unit,
    ) {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) {
            logDecodeFailure(assetId, "unsafe_asset_id")
            // m14：与文档“回调恒在主线程”对齐——不安全 id 也经主线程
            // 回调，不在调用线程同步回调（调用方可能在后台线程）。
            mainHandler.post { onBitmap(null) }
            return
        }
        peek(assetId, reqW, reqH)?.let { cached ->
            // m14：缓存命中也不同步回调——统一经主线程投递，调用方
            // 不得依赖同步送达（KeyView/窗口回调均为异步安全）。
            mainHandler.post { onBitmap(cached) }
            return
        }
        val appContext = context.applicationContext
        val requestedGeneration = generation
        val key = CacheKey(assetId, reqW, reqH)
        val entry = InFlightEntry(requestedGeneration, mutableListOf(onBitmap))
        synchronized(lock) {
            val existing = inFlight[key]
            if (existing != null && existing.generation == requestedGeneration) {
                existing.callbacks += onBitmap
                return
            }
            inFlight[key] = entry
        }
        decoder.execute {
            val bitmap = try {
                decode(appContext, assetId, reqW, reqH)
            } catch (t: Throwable) {
                logDecodeFailure(assetId, "exception")
                null
            }
            synchronized(lock) {
                // 只清自己的条目：新世代请求已替换时不动新条目。
                if (inFlight[key]?.generation == requestedGeneration) inFlight.remove(key)
            }
            if (bitmap != null && requestedGeneration == generation) {
                synchronized(lock) {
                    putLocked(CacheKey(assetId, reqW, reqH), bitmap)
                }
                mainHandler.post { entry.callbacks.forEach { it(bitmap) } }
            } else {
                if (bitmap != null) logDecodeFailure(assetId, "stale_generation")
                // 世代已变或解码失败：不进缓存；过期结果回调 null，
                // 调用方以颜色回落，不会把旧主题图贴到新主题上。
                mainHandler.post { entry.callbacks.forEach { it(null) } }
            }
        }
    }

    /**
     * 异步请求 GIF 动图（背景图专用）：Android 9+ 经 ImageDecoder
     * 解 AnimatedImageDrawable 无限循环；低版本/非动图/解码失败
     * 回 null，调用方保留首帧位图。字节上限与导入层同口径
     * （1 MiB 自选图上限的 8 倍容主题图），后台线程解码，
     * 回调恒主线程。不进位图缓存（动图帧由平台持有）。
     */
    @SuppressLint("NewApi") // 入口已守 SDK>=P，低版本直接回 null。
    fun requestAnimated(
        context: Context,
        assetId: String,
        onDrawable: (AnimatedImageDrawable?) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P ||
            !SkinImageStoreLogic.isSafeAssetId(assetId) ||
            !SkinImageStoreLogic.isGifAsset(assetId)
        ) {
            mainHandler.post { onDrawable(null) }
            return
        }
        val appContext = context.applicationContext
        val requestedGeneration = generation
        decoder.execute {
            val drawable = try {
                val stream = openStream(appContext, assetId)
                if (stream == null) {
                    null
                } else {
                    val bytes = stream.use { it.readBytes() }
                    if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) {
                        null
                    } else {
                        val source = ImageDecoder.createSource(
                            java.nio.ByteBuffer.wrap(bytes),
                        )
                        (ImageDecoder.decodeDrawable(source)
                            as? AnimatedImageDrawable)?.apply {
                            repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        }
                    }
                }
            } catch (t: Throwable) {
                logDecodeFailure(assetId, "animated_exception")
                null
            }
            if (requestedGeneration == generation) {
                mainHandler.post { onDrawable(drawable) }
            } else {
                mainHandler.post { onDrawable(null) }
            }
        }
    }

    /**
     * 异步请求已落盘字节解码（自创布局背景图，P2-12）：与 [request]
     * 同一解码线程、同一像素预算、同一采样口径；回调恒在主线程，
     * 失败回 null。字节无稳定资产 id，不进缓存——布局切换才建
     * 键盘，低频，不值得按字节哈希建缓存键。
     */
    fun requestBytes(
        bytes: ByteArray,
        reqW: Int = 0,
        reqH: Int = 0,
        onBitmap: (Bitmap?) -> Unit,
    ) {
        val requestedGeneration = generation
        decoder.execute {
            val bitmap = try {
                decodeBytes(bytes, reqW, reqH)
            } catch (t: Throwable) {
                logDecodeFailure("<bytes>", "exception")
                null
            }
            if (bitmap != null && requestedGeneration == generation) {
                mainHandler.post { onBitmap(bitmap) }
            } else {
                if (bitmap != null) logDecodeFailure("<bytes>", "stale_generation")
                mainHandler.post { onBitmap(null) }
            }
        }
    }

    /** 进缓存（须持 [lock]；与 [request] 同一 32 MiB 预算、同一 LRU）。 */
    private fun putLocked(key: CacheKey, bitmap: Bitmap) {
        val old = cache.put(key, bitmap)
        cachedBytes.addAndGet(
            SkinImageStoreLogic.bitmapBytes(bitmap.width, bitmap.height) -
                (old?.let { SkinImageStoreLogic.bitmapBytes(it.width, it.height) } ?: 0),
        )
        trimToBudgetLocked()
    }

    /** 点九表：解出位图 + 解析出的 chunk（无 npTc 块时 chunk 为 null）。 */
    data class NinePatchSheet(
        val bitmap: Bitmap,
        val chunk: NinePatchChunk?,
        /** chunk 解析时的图尺寸；与 bitmap 一致时 chunk 坐标才有效。 */
        val imageWidth: Int,
        val imageHeight: Int,
    )

    /**
     * 异步请求点九表（§3.1-23）：读原始字节 → 解析 npTc chunk →
     * 解码位图，同一解码线程、同一像素预算、同一 32 MiB 缓存
     * （缓存键按请求尺寸分：有 chunk 时按图尺寸足额解码、不降采样，
     * chunk 坐标才对得上；无 chunk 时走旧口径 1024 封顶）。
     * 回调恒在主线程；失败／世代已变回调 null，调用方回退
     * [request] 的纯位图路径。
     */
    fun requestNinePatchSheet(
        context: Context,
        assetId: String,
        onSheet: (NinePatchSheet?) -> Unit,
    ) {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) {
            logDecodeFailure(assetId, "unsafe_asset_id")
            // m14：与 request() 同口径——不安全 id 经主线程回调 null。
            mainHandler.post { onSheet(null) }
            return
        }
        val appContext = context.applicationContext
        val requestedGeneration = generation
        decoder.execute {
            val sheet = try {
                decodeNinePatchSheet(appContext, assetId)
            } catch (t: Throwable) {
                logDecodeFailure(assetId, "exception")
                null
            }
            if (sheet != null && requestedGeneration == generation) {
                mainHandler.post { onSheet(sheet) }
            } else {
                mainHandler.post { onSheet(null) }
            }
        }
    }

    /** 按 LRU 淘汰到预算内（须持 [lock]；淘汰只清引用，不 recycle，见类注）。 */
    private fun trimToBudgetLocked() {
        while (cachedBytes.get() > SkinImageStoreLogic.MAX_CACHE_BYTES && cache.isNotEmpty()) {
            val eldest = cache.entries.iterator().next()
            cachedBytes.addAndGet(
                -SkinImageStoreLogic.bitmapBytes(eldest.value.width, eldest.value.height),
            )
            cache.remove(eldest.key)
        }
    }

    /**
     * 世代失效：清缓存 + 世代号 +1，在途解码结果作废。
     * 主题切换/皮肤更换时调用；不 recycle（见类注）。
     */
    fun invalidate() {
        synchronized(lock) {
            cache.clear()
            cachedBytes.set(0)
            generation++
        }
    }

    /** 清缓存（主题切换/皮肤更换时调用，与 [invalidate] 同义）。 */
    fun clear() = invalidate()

    private fun decode(context: Context, assetId: String, reqW: Int, reqH: Int): Bitmap? {
        val first = openStream(context, assetId)
        if (first == null) {
            logDecodeFailure(assetId, "asset_not_found")
            return null
        }
        first.use { stream ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // m8 根因：inJustDecodeBounds 下 decodeStream 恒返回 null
            //（Android 文档：只填 out… 字段，不产位图），原 `== null`
            // 判空恒成立，decode() 恒返回 null——经 request() 的全部
            // 图片（窗口背景、单键图片）永远解不出。返回值须忽略，
            // 不可解由下方的 outWidth/outHeight <= 0 判定（失败时为 -1）。
            BitmapFactory.decodeStream(stream, null, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                logDecodeFailure(assetId, "invalid_dimensions")
                return null
            }
            if (bounds.outWidth.toLong() * bounds.outHeight > SkinImageStoreLogic.MAX_DECODE_PIXELS) {
                logDecodeFailure(assetId, "over_pixel_budget")
                return null
            }
            val sample = SkinImageStoreLogic.sampleSizeFor(bounds.outWidth, bounds.outHeight, reqW, reqH)
            val second = openStream(context, assetId)
            if (second == null) {
                logDecodeFailure(assetId, "asset_not_found")
                return null
            }
            val decoded = second.use { again ->
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                BitmapFactory.decodeStream(again, null, options)
            }
            if (decoded == null) logDecodeFailure(assetId, "decode_null")
            return decoded
        }
        return null
    }

    /** 字节解码：先 bounds 取尺寸＋像素预算，再采样解码（与 [decode] 同口径）。 */
    private fun decodeBytes(bytes: ByteArray, reqW: Int, reqH: Int, assetId: String? = null): Bitmap? {
        val id = assetId ?: "<bytes>"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            logDecodeFailure(id, "invalid_dimensions")
            return null
        }
        if (bounds.outWidth.toLong() * bounds.outHeight > SkinImageStoreLogic.MAX_DECODE_PIXELS) {
            logDecodeFailure(id, "over_pixel_budget")
            return null
        }
        val sample = SkinImageStoreLogic.sampleSizeFor(bounds.outWidth, bounds.outHeight, reqW, reqH)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        if (decoded == null) logDecodeFailure(id, "decode_null")
        return decoded
    }

    /**
     * 点九表解码（后台线程）：读原始字节 → bounds 取尺寸＋像素预算
     * → 上限门内解析 chunk → 足额／封顶解码 → 进同一 32 MiB 缓存。
     * 字节超 16MB、尺寸非法、像素超预算、解码失败一律返回 null。
     */
    private fun decodeNinePatchSheet(context: Context, assetId: String): NinePatchSheet? {
        val bytes = readAssetBytes(context, assetId) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // 注意：inJustDecodeBounds 下 decodeByteArray 恒返回 null，
        // 不可按返回值判不可解；尺寸非法由 outWidth/outHeight 判定。
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            logDecodeFailure(assetId, "invalid_dimensions")
            return null
        }
        if (bounds.outWidth.toLong() * bounds.outHeight > SkinImageStoreLogic.MAX_DECODE_PIXELS) {
            logDecodeFailure(assetId, "over_pixel_budget")
            return null
        }
        // chunk 在上限门内才解析；超限按无 chunk 计，不丢图。
        val chunk = parseNinePatchPng(bytes, bounds.outWidth, bounds.outHeight)
        val reqW = if (chunk != null) bounds.outWidth else 0
        val reqH = if (chunk != null) bounds.outHeight else 0
        val key = CacheKey(assetId, reqW, reqH)
        synchronized(lock) {
            cache[key]?.let { return NinePatchSheet(it, chunk, bounds.outWidth, bounds.outHeight) }
        }
        val bitmap = decodeBytes(bytes, reqW, reqH, assetId) ?: return null
        synchronized(lock) { putLocked(key, bitmap) }
        return NinePatchSheet(bitmap, chunk, bounds.outWidth, bounds.outHeight)
    }

    /**
     * 读资产原始字节（与 [openStream] 同一供给顺序；总量超
     * [NINE_PATCH_MAX_BYTES] 返回 null，不把超大文件读进内存）。
     */
    private fun readAssetBytes(context: Context, assetId: String): ByteArray? {
        val stream = openStream(context, assetId)
        if (stream == null) {
            logDecodeFailure(assetId, "asset_not_found")
            return null
        }
        stream.use {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0L
            while (true) {
                val n = stream.read(buf)
                if (n <= 0) break
                total += n
                if (total > NINE_PATCH_MAX_BYTES) {
                    logDecodeFailure(assetId, "asset_oversize")
                    return null
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun openStream(context: Context, assetId: String): InputStream? {
        // 风景整套素材懒安装：scenery/<套>/<名>.png 首次取图时解包
        // 只补缺失（后台解码线程内，不在按键热路径）；失败不拦供给，
        // 继续走库目录/内置资产回落。
        if (assetId.startsWith("scenery/") && assetId.count { it == '/' } >= 2) {
            runCatching { SceneryPack.installIfNeeded(context) }
        }
        val names = SkinImageStoreLogic.candidateNames(assetId)
        // 1. 皮肤库目录（用户皮肤资产）
        val library = runCatching { App.skinLibraryDir }.getOrNull()
        if (assetId.startsWith(com.jobeen.hime.skin.pack.KeyboardSkinStore.IMAGE_ASSET_PREFIX)) {
            val file = library?.let {
                com.jobeen.hime.skin.pack.KeyboardSkinStore.resolveAsset(it, assetId)
            } ?: return null
            if (!file.isFile || file.length() <= 0) return null
            return runCatching { FileInputStream(file) }.getOrNull()
        }
        if (library != null) {
            for (name in names) {
                for (dir in listOf("skins", "assets", "skins/assets")) {
                    val file = File(library, "$dir/$name")
                    if (file.isFile && file.length() > 0) {
                        runCatching { return FileInputStream(file) }
                    }
                }
            }
        }
        // 2. 内置资产（自带原生主题图，skin/native 优先）
        for (name in names) {
            for (prefix in listOf("skin/native", "skin", "")) {
                val path = if (prefix.isEmpty()) name else "$prefix/$name"
                runCatching { return context.assets.open(path) }
            }
        }
        return null
    }
}
