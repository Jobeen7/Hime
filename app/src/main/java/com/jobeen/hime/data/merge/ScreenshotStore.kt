// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.data.merge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/**
 * 键盘内截图（E02）落盘／复制：裁剪、存相册、复制到剪贴板。
 *
 * - 硬件位图（无障碍截屏回调常给 HARDWARE 配置）先拷成 ARGB_8888
 *   软件位图再裁剪／压缩，硬件位图不可直接读写像素；
 * - 保存走 MediaStore（API 29+ 分区存储，Pictures/Hime，无需存储权限；
 *   旧版走公共 Pictures/Hime 文件写盘）；
 * - 复制走 ClipData.newUri（内容 Uri，接收方经剪贴板取读权限）。
 * 失败返回 null／false，不抛、不静默吞原因——调用方如实提示。
 */
object ScreenshotStore {

    /** 按 [KbScreenshot.CropRect] 裁剪；框非法或位图已回收返回 null。 */
    fun crop(bitmap: Bitmap, rect: KbScreenshot.CropRect): Bitmap? {
        if (bitmap.isRecycled) return null
        val px = rect.toPixels(bitmap.width, bitmap.height)
        // HARDWARE 配置须 API 26+：低版本上该枚举值不存在，直接比对
        // 会触发 NewApi；先判版本再比对。
        val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
        } else {
            bitmap
        }
        return try {
            Bitmap.createBitmap(software, px.x, px.y, px.width, px.height)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /** 存到相册（Pictures/Hime/<fileName>，PNG）；失败返回 null。 */
    fun saveToGallery(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        if (bitmap.isRecycled) return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveViaMediaStore(context, bitmap, fileName)
            } else {
                saveViaLegacyFile(bitmap, fileName)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun saveViaMediaStore(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(
                MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/Hime",
            )
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null
        val written = try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: false
        } catch (_: Exception) {
            false
        }
        if (!written) {
            // 失败路径删掉 pending 条目，不在相册留半成品。
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    private fun saveViaLegacyFile(bitmap: Bitmap, fileName: String): Uri? {
        @Suppress("DEPRECATION")
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
            "Hime",
        )
        if (!dir.exists() && !dir.mkdirs()) return null
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return null
        }
        return Uri.fromFile(file)
    }

    /**
     * 复制专用：写应用私有 cache（FileProvider 的 shared/ 路径）供剪贴板
     * 取 Uri，不进相册。调用方复制流程应走这里而非 [saveToGallery]。
     */
    fun saveToCacheForClipboard(context: Context, bitmap: Bitmap, fileName: String): Uri? {
        if (bitmap.isRecycled) return null
        return try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, fileName.substringAfterLast('/').substringAfterLast('\\'))
            val ok = FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!ok) {
                file.delete()
                return null
            }
            androidx.core.content.FileProvider.getUriForFile(
                context, context.packageName + ".fileprovider", file,
            )
        } catch (_: Exception) {
            null
        }
    }

    /** 把图片 Uri 复制到剪贴板；失败返回 false。 */
    fun copyToClipboard(context: Context, uri: Uri, label: String): Boolean {
        return try {
            val manager =
                context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newUri(context.contentResolver, label, uri)
            manager.setPrimaryClip(clip)
            true
        } catch (_: Exception) {
            false
        }
    }
}
