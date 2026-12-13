// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.data.App
import com.jobeen.hime.skin.store.AtomicFiles
import java.io.File
import java.security.MessageDigest

/**
 * C3 用户自选背景图：纯逻辑（魔数嗅探、导入校验、内容寻址资产 id）。
 * 不触 Android 运行时，主机单测直测。
 *
 * 资产 id 口径：`user_background/background_<sha256 前 12 位>.<ext>`。
 * 内容寻址——同字节同 id（缓存命中仍有效），不同字节必不同 id
 * （重选图不复用旧位图）；id 全部字符均过
 * [SkinImageStoreLogic.isSafeAssetId]，且落在
 * [SkinImageStore] 供给路 1（皮肤库 `assets/`）的解析范围内。
 */
object UserBackgroundStoreLogic {

    /** 用户背景图在皮肤库内的子目录（SkinImageStore 供给路 1 的 assets/ 下）。 */
    const val ASSET_DIR = "user_background"

    const val FILE_PREFIX = "background_"

    /** PNG 魔数（8 字节）。 */
    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    /** JPEG 魔数（前 3 字节）。 */
    private val JPEG_MAGIC = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

    private val GIF87_MAGIC = "GIF87a".toByteArray(Charsets.US_ASCII)
    private val GIF89_MAGIC = "GIF89a".toByteArray(Charsets.US_ASCII)

    /**
     * 魔数嗅探图片类型；未知／截断返回 null（拒绝落盘）。
     * 只读头，不解像素；像素预算由解码层（SkinImageStore）守。
     */
    fun detectExtension(bytes: ByteArray): String? {
        if (bytes.startsWith(PNG_MAGIC)) return "png"
        if (bytes.startsWith(JPEG_MAGIC)) return "jpg"
        if (bytes.startsWith(GIF87_MAGIC) || bytes.startsWith(GIF89_MAGIC)) return "gif"
        // WebP：RIFF + 4 字节长度 + WEBP。
        if (bytes.size >= 12 &&
            bytes.startsWith("RIFF".toByteArray(Charsets.US_ASCII)) &&
            bytes.sliceArray(8..11).contentEquals("WEBP".toByteArray(Charsets.US_ASCII))
        ) {
            return "webp"
        }
        return null
    }

    /**
     * 导入校验（与 BdsSkinParser 同层口径）：单文件 ≤ [SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES]、
     * 可识别图片，且界限解码通过（M-I8：魔数合法但像素损坏的图片在
     * 落盘前拒收，不分配像素，只读头结构与尺寸）。
     */
    fun isValidImage(bytes: ByteArray): Boolean =
        bytes.size.toLong() <= SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES &&
            detectExtension(bytes) != null &&
            decodeBounds(bytes) != null

    /**
     * M-I8 界限解码（纯 JVM，不分配像素）：按图片格式读头结构与尺寸，
     * 结构非法（魔数后随机字节、截断头）返回 null；尺寸须落在解码预算
     * （[SkinImageStoreLogic.MAX_DECODE_PIXELS]）内。像素体不校验——
     * 与 BitmapFactory `inJustDecodeBounds` 同口径（头合法、体截断的
     * 文件在此层仍通过，渲染层解码失败回落纯色）。
     */
    fun decodeBounds(bytes: ByteArray): Pair<Int, Int>? {
        val dims = when (detectExtension(bytes)) {
            "png" -> pngBounds(bytes)
            "jpg" -> jpegBounds(bytes)
            "gif" -> gifBounds(bytes)
            "webp" -> webpBounds(bytes)
            else -> null
        } ?: return null
        val (w, h) = dims
        if (w < 1 || h < 1) return null
        if (w.toLong() * h > SkinImageStoreLogic.MAX_DECODE_PIXELS) return null
        return dims
    }

    /** PNG：签名 + IHDR 块（长度 13、宽高、位深／色彩类型合法、CRC 匹配）。 */
    private fun pngBounds(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 8 + 4 + 4 + 13 + 4) return null
        val length = bytes.intBE(8)
        if (length != 13) return null
        if (!bytes.sliceArray(12..15).contentEquals("IHDR".toByteArray(Charsets.US_ASCII))) return null
        val width = bytes.intBE(16)
        val height = bytes.intBE(20)
        val bitDepth = bytes[24].toInt() and 0xFF
        val colorType = bytes[25].toInt() and 0xFF
        if (bitDepth !in setOf(1, 2, 4, 8, 16)) return null
        if (colorType !in setOf(0, 2, 3, 4, 6)) return null
        if (bytes[26].toInt() != 0 || bytes[27].toInt() != 0) return null
        if (bytes[28].toInt() !in 0..1) return null
        val crc = java.util.zip.CRC32().apply {
            update(bytes, 12, 4 + 13)
        }.value
        if (crc != (bytes.intBE(29).toLong() and 0xFFFFFFFFL)) return null
        return width to height
    }

    /** JPEG：SOI 后走段表找 SOF0/1/2（宽高在段内）；遇 SOS 前无 SOF 即非法。 */
    private fun jpegBounds(bytes: ByteArray): Pair<Int, Int>? {
        var pos = 2
        while (pos + 3 < bytes.size) {
            if (bytes[pos].toInt() and 0xFF != 0xFF) return null
            var marker = bytes[pos + 1].toInt() and 0xFF
            // 填充 0xFF 与 0x00（ stuffed ）跳过。
            while (marker == 0xFF) {
                pos++
                if (pos + 1 >= bytes.size) return null
                marker = bytes[pos + 1].toInt() and 0xFF
            }
            if (marker == 0x00) return null
            if (marker == 0xD8) {
                pos += 2
                continue
            }
            if (marker in 0xD0..0xD9 || marker == 0x01) {
                pos += 2
                continue
            }
            if (pos + 4 > bytes.size) return null
            val length = bytes.intBE16(pos + 2)
            if (length < 2 || pos + 2 + length > bytes.size) return null
            if (marker == 0xDA) return null // SOS：头已扫完仍无 SOF。
            if (marker in listOf(0xC0, 0xC1, 0xC2)) {
                if (length < 8) return null
                val height = bytes.intBE16(pos + 5)
                val width = bytes.intBE16(pos + 7)
                return width to height
            }
            pos += 2 + length
        }
        return null
    }

    /** GIF：头 + 逻辑屏幕描述符（宽高 LE16）。 */
    private fun gifBounds(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 13) return null
        val width = bytes.intLE(6) and 0xFFFF
        val height = bytes.intLE(8) and 0xFFFF
        return width to height
    }

    /** WebP：RIFF/WEBP 后走块表，VP8X／VP8L／VP8（有损）三路读画布尺寸。 */
    private fun webpBounds(bytes: ByteArray): Pair<Int, Int>? {
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val type = bytes.sliceArray(pos until pos + 4).toString(Charsets.US_ASCII)
            val size = bytes.intLE(pos + 4)
            // 减法判界防 pos+8+size 整数溢出绕过检查。
            if (size < 0 || size > bytes.size - (pos + 8)) return null
            val data = pos + 8
            val dims = when (type) {
                "VP8X" -> if (size >= 10) {
                    val w = bytes.intLE24(data + 4) + 1
                    val h = bytes.intLE24(data + 7) + 1
                    w to h
                } else {
                    null
                }
                "VP8L" -> if (size >= 5 && bytes[data].toInt() == 0x2F) {
                    val b1 = bytes[data + 1].toInt() and 0xFF
                    val b2 = bytes[data + 2].toInt() and 0xFF
                    val b3 = bytes[data + 3].toInt() and 0xFF
                    val b4 = bytes[data + 4].toInt() and 0xFF
                    val w = (b1 or ((b2 and 0x3F) shl 8)) + 1
                    val h = ((b2 shr 6) or (b3 shl 2) or ((b4 and 0x0F) shl 10)) + 1
                    w to h
                } else {
                    null
                }
                "VP8 " -> if (size >= 10 &&
                    (bytes[data + 3].toInt() and 0xFF) == 0x9D &&
                    (bytes[data + 4].toInt() and 0xFF) == 0x01 &&
                    (bytes[data + 5].toInt() and 0xFF) == 0x2A
                ) {
                    val w = (bytes.intLE(data + 6) and 0xFFFF) and 0x3FFF
                    val h = (bytes.intLE(data + 8) and 0xFFFF) and 0x3FFF
                    w to h
                } else {
                    null
                }
                else -> null
            }
            if (dims != null) return dims
            pos += 8 + size + (size and 1)
        }
        return null
    }

    private fun ByteArray.intBE(at: Int): Int =
        ((this[at].toInt() and 0xFF) shl 24) or
            ((this[at + 1].toInt() and 0xFF) shl 16) or
            ((this[at + 2].toInt() and 0xFF) shl 8) or
            (this[at + 3].toInt() and 0xFF)

    private fun ByteArray.intBE16(at: Int): Int =
        ((this[at].toInt() and 0xFF) shl 8) or
            (this[at + 1].toInt() and 0xFF)

    private fun ByteArray.intLE(at: Int): Int =
        (this[at].toInt() and 0xFF) or
            ((this[at + 1].toInt() and 0xFF) shl 8) or
            ((this[at + 2].toInt() and 0xFF) shl 16) or
            ((this[at + 3].toInt() and 0xFF) shl 24)

    private fun ByteArray.intLE24(at: Int): Int =
        (this[at].toInt() and 0xFF) or
            ((this[at + 1].toInt() and 0xFF) shl 8) or
            ((this[at + 2].toInt() and 0xFF) shl 16)

    /** 内容寻址资产 id；非图片返回 null。 */
    fun assetIdFor(bytes: ByteArray): String? {
        val ext = detectExtension(bytes) ?: return null
        return "$ASSET_DIR/$FILE_PREFIX${sha256Hex(bytes).take(12)}.$ext"
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }
}

/**
 * C3 用户自选背景图存储：用户图落盘到皮肤库 `assets/user_background/`，
 * 覆盖资产 id 记 `skin_library` 偏好（与 SkinLibraryPrefs／SkinColorMode
 * 同一偏好文件——服务侧已监听该文件，键变化经 onConfigChanged 进
 * 窗口刷新，无须另起监听）。
 *
 * 渲染消费在 [com.jobeen.hime.input.keyboard.window.KeyboardWindowView]：
 * 有效资产 id = 用户覆盖 ?: 主题自带图，走同一条 SkinImageStore 解码／
 * 挂载路径（C1+C2 的模糊／亮度也对其生效）。风景包（#256 的 7 套包）
 * 不动；不碰 ThemePack.kt、KeyboardColors.kt。
 *
 * 可注入的 dir＋prefs 核心（saveTo／clearIn／overrideAssetId）供单测；
 * Context 便捷口是薄代理。
 */
object UserBackgroundStore {

    /** 与 SkinLibraryPrefs／SkinColorMode 同一偏好文件（见类注）。 */
    const val PREFS_NAME = "skin_library"

    /** 生效的用户背景覆盖资产 id（null／缺失＝未设置，回落主题图）。 */
    const val KEY_OVERRIDE_ASSET = "user_background_asset"

    /** 资产 id 对应的落盘文件（皮肤库 assets/ 下）。 */
    fun resolveFile(libraryDir: File, assetId: String): File =
        File(libraryDir, "assets/$assetId")

    /** 背景图保存失败原因（F-22：UI 按码分流提示，不再一律“保存失败”）。 */
    enum class SaveFailure { OVER_LIMIT, UNSUPPORTED_FORMAT, IO_ERROR }

    /** 带原因码的保存结果；[saveTo] 为兼容口（失败返回 null）。 */
    sealed interface SaveResult {
        data class Ok(val assetId: String) : SaveResult
        data class Failed(val reason: SaveFailure) : SaveResult
    }

    /**
     * 落盘：校验 → 写文件 → 删旧文件 → 记 prefs；任一步失败返回
     * [SaveResult.Failed] 且 prefs 不动（旧覆盖仍有效）。同字节重选
     * 返回同一 id，不重复写盘。
     */
    fun saveToWithReason(
        libraryDir: File,
        prefs: SharedPreferences,
        bytes: ByteArray,
    ): SaveResult {
        if (bytes.size.toLong() > SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES) {
            return SaveResult.Failed(SaveFailure.OVER_LIMIT)
        }
        // M-I8（staging 守门）：魔数合法但像素损坏的图不得“保存成功”——
        // assetIdFor 只认魔数，须再做一次界限解码，失败即拒收（prefs 不动）。
        if (!UserBackgroundStoreLogic.isValidImage(bytes)) {
            return SaveResult.Failed(SaveFailure.UNSUPPORTED_FORMAT)
        }
        val assetId = UserBackgroundStoreLogic.assetIdFor(bytes)
            ?: return SaveResult.Failed(SaveFailure.UNSUPPORTED_FORMAT)
        val previous = prefs.getString(KEY_OVERRIDE_ASSET, null)
        if (previous == assetId) {
            // 同字节重选：文件在且哈希与 id 一致才信任。原子写保证
            // 任一时刻文件要么完整要么不存在；但旧直接写时代可能留下
            // 截断文件（中途被杀），外部截断同理——不验哈希就直接返回
            // 会让截断图一直生效。哈希不符时掉到下面重写。
            val existing = resolveFile(libraryDir, assetId)
            val intact = existing.isFile &&
                runCatching {
                    UserBackgroundStoreLogic.assetIdFor(existing.readBytes())
                }.getOrNull() == assetId
            if (intact) return SaveResult.Ok(assetId)
        }
        val file = resolveFile(libraryDir, assetId)
        // M-I11：原子写（临时文件＋重命名）。旧实现直接写目标文件：
        // 进程在写一半时被杀会留截断文件；原子写下目标文件在任一
        // 时刻要么完整要么不存在，失败时目标不受影响。
        val written = runCatching {
            AtomicFiles.write(file, bytes)
            true
        }.getOrDefault(false)
        if (!written) {
            runCatching { file.delete() }
            return SaveResult.Failed(SaveFailure.IO_ERROR)
        }
        prefs.edit { putString(KEY_OVERRIDE_ASSET, assetId) }
        if (previous != null && previous != assetId) {
            deleteStoredAsset(libraryDir, previous)
        }
        return SaveResult.Ok(assetId)
    }

    fun saveTo(libraryDir: File, prefs: SharedPreferences, bytes: ByteArray): String? =
        when (val result = saveToWithReason(libraryDir, prefs, bytes)) {
            is SaveResult.Ok -> result.assetId
            is SaveResult.Failed -> null
        }

    /** 清除覆盖：清 prefs＋删文件（文件已丢时只清 prefs）。 */
    fun clearIn(libraryDir: File, prefs: SharedPreferences) {
        val current = prefs.getString(KEY_OVERRIDE_ASSET, null)
        prefs.edit { remove(KEY_OVERRIDE_ASSET) }
        if (current != null) {
            deleteStoredAsset(libraryDir, current)
        }
    }

    /**
     * 生效的覆盖资产 id：prefs 有值且文件仍在才返回，否则 null
     * （根切换／文件丢失时自愈回主题图，不留悬空覆盖）。
     * m13 余项：悬空值（非法 id 或文件已丢）返回 null 的同时清掉
     * prefs 里的残留值——此前只返回 null 不清，下次 saveTo 仍要
     * 处理不存在的旧文件，prefs 残留越积越多。
     */
    fun overrideAssetId(prefs: SharedPreferences, libraryDir: File): String? {
        val assetId = prefs.getString(KEY_OVERRIDE_ASSET, null)
            ?.takeIf { it.isNotBlank() } ?: return null
        if (!SkinImageStoreLogic.isSafeAssetId(assetId) ||
            !resolveFile(libraryDir, assetId).isFile
        ) {
            prefs.edit { remove(KEY_OVERRIDE_ASSET) }
            return null
        }
        return assetId
    }

    /** 只删 assets/ 内安全 id 对应的文件，防 prefs 残留值路径穿越删除。 */
    internal fun deleteStoredAsset(libraryDir: File, assetId: String): Boolean {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return false
        val assetsDir = File(libraryDir, "assets").canonicalFile
        val target = resolveFile(libraryDir, assetId).canonicalFile
        if (!target.path.startsWith(assetsDir.path + File.separator)) return false
        return runCatching { target.delete() }.getOrDefault(false)
    }

    // ---- Context 便捷口（薄代理） ----

    private fun prefsOf(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(context: Context, bytes: ByteArray): String? =
        saveTo(App.skinLibraryDir, prefsOf(context), bytes)

    /** 带原因码的 Context 便捷口（F-22：失败 Toast 分流用）。 */
    fun saveWithReason(context: Context, bytes: ByteArray): SaveResult =
        saveToWithReason(App.skinLibraryDir, prefsOf(context), bytes)

    fun clear(context: Context) = clearIn(App.skinLibraryDir, prefsOf(context))

    fun getOverrideAssetId(context: Context): String? =
        overrideAssetId(prefsOf(context), App.skinLibraryDir)

    /** 覆盖图落盘文件（缩略图解码用；未设置／文件丢失返回 null）。 */
    fun fileFor(context: Context, assetId: String): File? {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return null
        return resolveFile(App.skinLibraryDir, assetId).takeIf { it.isFile }
    }
}
