// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.input.keyboard.key

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.jobeen.hime.skin.store.CskinSafeArchiveImporter
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Asynchronous bitmap decoder for `ASSET_IMAGE` and `FILE_IMAGE` Cskin layers.
 *
 * Enforces canonical `withinBase` directory containment for file references,
 * downsamples large images to target pixel bounds, and caches decoded bitmaps
 * in a bounded LRU cache so scrolling and key presses stay smooth.
 */
object CskinAssetImageDecoder {

    private const val MAX_CACHE_KB = 8 * 1024 // 8 MB ceiling

    private val mainHandler = Handler(Looper.getMainLooper())
    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "cskin-image-decode").apply { isDaemon = true }
    }

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            max(1, value.byteCount / 1024)
    }

    fun clearCache() {
        cache.evictAll()
    }

    /**
     * Resolves and decodes [ref] relative to [skinBaseDir] (for file images) or
     * APK assets (when prefixed with `asset:` or when [isAsset] is true).
     */
    fun loadAsync(
        context: Context,
        skinBaseDir: File?,
        ref: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        isAsset: Boolean = false,
        callback: (Bitmap?) -> Unit,
    ) {
        val cleanRef = ref.substringBefore('#').trim()
        if (cleanRef.isEmpty()) {
            callback(null)
            return
        }
        val cacheKey = "${skinBaseDir?.absolutePath.orEmpty()}|$isAsset|$cleanRef|${targetWidthPx}x${targetHeightPx}"
        cache.get(cacheKey)?.let { cached ->
            if (!cached.isRecycled) {
                callback(cached)
                return
            }
        }

        val appContext = context.applicationContext
        decodeExecutor.execute {
            val bitmap = runCatching {
                decodeInternal(
                    context = appContext,
                    skinBaseDir = skinBaseDir,
                    rawRef = cleanRef,
                    reqWidth = targetWidthPx.coerceAtLeast(16),
                    reqHeight = targetHeightPx.coerceAtLeast(16),
                    isAsset = isAsset,
                )
            }.getOrNull()
            if (bitmap != null) {
                cache.put(cacheKey, bitmap)
            }
            mainHandler.post { callback(bitmap) }
        }
    }

    private fun decodeInternal(
        context: Context,
        skinBaseDir: File?,
        rawRef: String,
        reqWidth: Int,
        reqHeight: Int,
        isAsset: Boolean,
    ): Bitmap? {
        if (isAsset || rawRef.startsWith("asset:")) {
            val assetPath = rawRef.removePrefix("asset:").trimStart('/')
            if (assetPath.contains("..")) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, bounds) }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(bounds, reqWidth, reqHeight)
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            return context.assets.open(assetPath).use { BitmapFactory.decodeStream(it, null, opts) }
        }

        if (skinBaseDir == null) return null
        val normalized = rawRef.replace('\\', '/').trimStart('/')
        if (normalized.contains("..")) return null

        val candidate = File(skinBaseDir, normalized)
        if (!CskinSafeArchiveImporter.withinBase(skinBaseDir, candidate) || !candidate.isFile) {
            return null
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(candidate.absolutePath, bounds)
        val opts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds, reqWidth, reqHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(candidate.absolutePath, opts)
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int,
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
