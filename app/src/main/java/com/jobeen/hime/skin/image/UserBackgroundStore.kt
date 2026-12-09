// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.skin.image

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.jobeen.hime.data.App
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
     * 导入校验（与 BdsSkinParser 同层口径：只读头／字节数，绝不先解像素）：
     * 单文件 ≤ [SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES] 且可识别图片。
     */
    fun isValidImage(bytes: ByteArray): Boolean =
        bytes.size.toLong() <= SkinImageStoreLogic.MAX_IMPORT_IMAGE_BYTES &&
            detectExtension(bytes) != null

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

    /**
     * 落盘：校验 → 写文件 → 删旧文件 → 记 prefs；任一步失败返回 null
     * 且 prefs 不动（旧覆盖仍有效）。同字节重选返回同一 id，不重复写盘。
     */
    fun saveTo(libraryDir: File, prefs: SharedPreferences, bytes: ByteArray): String? {
        if (!UserBackgroundStoreLogic.isValidImage(bytes)) return null
        val assetId = UserBackgroundStoreLogic.assetIdFor(bytes) ?: return null
        val previous = prefs.getString(KEY_OVERRIDE_ASSET, null)
        if (previous == assetId) {
            // 同字节重选：文件已在，直接返回（不删不写）。
            return if (resolveFile(libraryDir, assetId).isFile) assetId else null
        }
        val file = resolveFile(libraryDir, assetId)
        val written = runCatching {
            file.parentFile?.mkdirs()
            file.outputStream().use { it.write(bytes) }
            true
        }.getOrDefault(false)
        if (!written) {
            runCatching { file.delete() }
            return null
        }
        prefs.edit { putString(KEY_OVERRIDE_ASSET, assetId) }
        if (previous != null && previous != assetId) {
            runCatching { resolveFile(libraryDir, previous).delete() }
        }
        return assetId
    }

    /** 清除覆盖：清 prefs＋删文件（文件已丢时只清 prefs）。 */
    fun clearIn(libraryDir: File, prefs: SharedPreferences) {
        val current = prefs.getString(KEY_OVERRIDE_ASSET, null)
        prefs.edit { remove(KEY_OVERRIDE_ASSET) }
        if (current != null) {
            runCatching { resolveFile(libraryDir, current).delete() }
        }
    }

    /**
     * 生效的覆盖资产 id：prefs 有值且文件仍在才返回，否则 null
     * （根切换／文件丢失时自愈回主题图，不留悬空覆盖）。
     */
    fun overrideAssetId(prefs: SharedPreferences, libraryDir: File): String? {
        val assetId = prefs.getString(KEY_OVERRIDE_ASSET, null)
            ?.takeIf { it.isNotBlank() } ?: return null
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return null
        return if (resolveFile(libraryDir, assetId).isFile) assetId else null
    }

    // ---- Context 便捷口（薄代理） ----

    private fun prefsOf(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun save(context: Context, bytes: ByteArray): String? =
        saveTo(App.skinLibraryDir, prefsOf(context), bytes)

    fun clear(context: Context) = clearIn(App.skinLibraryDir, prefsOf(context))

    fun getOverrideAssetId(context: Context): String? =
        overrideAssetId(prefsOf(context), App.skinLibraryDir)

    /** 覆盖图落盘文件（缩略图解码用；未设置／文件丢失返回 null）。 */
    fun fileFor(context: Context, assetId: String): File? {
        if (!SkinImageStoreLogic.isSafeAssetId(assetId)) return null
        return resolveFile(App.skinLibraryDir, assetId).takeIf { it.isFile }
    }
}
