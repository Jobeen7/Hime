// SPDX-License-Identifier: GPL-3.0-only
package com.jobeen.hime.skin.pack

import com.jobeen.hime.base.util.AtomicFiles
import com.jobeen.hime.skin.store.SkinCatalog
import java.io.File
import java.io.IOException
import java.util.UUID

/** Persistence boundary for a keyboard skin document and its immutable-at-runtime images. */
object KeyboardSkinStore {
    private const val DOCUMENT_NAME = "keyboard-skin.json"
    private const val ASSET_DIR_NAME = "keyboard-assets"
    const val IMAGE_ASSET_PREFIX = "keyboard-skins/"

    private data class DocumentCache(val modified: Long, val length: Long, val value: KeyboardSkinDocument)
    private data class AssetFileStamp(val path: String, val modified: Long, val length: Long)
    private data class AssetCache(val stamp: List<AssetFileStamp>, val value: Map<String, ByteArray>)

    private val lock = Any()

    /** 文档世代：save/invalidate 后 +1，运行时缓存键带世代，
     * 同 skinId 覆盖更新后旧 active 缓存自动失效（Q3）。 */
    @Volatile
    var generation: Long = 0L
        private set
    private val documents = mutableMapOf<String, DocumentCache>()
    private val assetCache = mutableMapOf<String, AssetCache>()

    fun assetDir(root: File, skinId: String): File = File(skinDir(root, skinId), ASSET_DIR_NAME)

    /** The image-loader namespace uses ASCII hex, while persisted skin IDs keep their identity. */
    fun assetId(skinId: String, ref: String): String {
        require(SkinCatalog.isSafeSkinId(skinId)) { "unsafe skin id" }
        require(KeyboardSkinDocument.isSafeAssetPath(ref)) { "unsafe image path" }
        val encodedId = skinId.toByteArray(Charsets.UTF_8).joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
        return "$IMAGE_ASSET_PREFIX$encodedId/$ref"
    }

    /** Decode only this namespace, then resolve beneath the owning skin's asset directory. */
    fun resolveAsset(root: File, assetId: String): File? = runCatching {
        if (!com.jobeen.hime.skin.image.SkinImageStoreLogic.isSafeAssetId(assetId) ||
            !assetId.startsWith(IMAGE_ASSET_PREFIX)
        ) return null
        val remainder = assetId.removePrefix(IMAGE_ASSET_PREFIX)
        val encodedId = remainder.substringBefore('/')
        val ref = remainder.substringAfter('/', "")
        if (encodedId.length !in 2..128 || encodedId.length % 2 != 0 ||
            encodedId.any { it !in '0'..'9' && it !in 'a'..'f' }
        ) return null
        val skinId = ByteArray(encodedId.length / 2) { index ->
            encodedId.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }.toString(Charsets.UTF_8)
        if (!SkinCatalog.isSafeSkinId(skinId) || !KeyboardSkinDocument.isSafeAssetPath(ref)) return null
        safeAssetFile(assetDir(root, skinId), ref)
    }.getOrNull()

    fun load(root: File, skinId: String): KeyboardSkinDocument? = synchronized(lock) {
        val skin = runCatching { skinDir(root, skinId) }.getOrNull() ?: return null
        val file = File(skin, DOCUMENT_NAME)
        if (!file.isFile || file.length() > KeyboardSkinDocument.MAX_DOCUMENT_BYTES) {
            documents.remove(cacheKey(root, skinId))
            return null
        }
        val key = cacheKey(root, skinId)
        val modified = file.lastModified()
        val length = file.length()
        documents[key]?.takeIf { it.modified == modified && it.length == length }?.let {
            return it.value
        }
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val parsed = KeyboardSkinDocument.decode(bytes) ?: run {
            documents.remove(key)
            return null
        }
        if (documents.size >= 4 && key !in documents) documents.remove(documents.keys.first())
        documents[key] = DocumentCache(modified, length, parsed)
        parsed
    }

    /** Validate the complete asset set before writing; stale unreferenced files are removed. */
    fun save(
        root: File,
        skinId: String,
        document: KeyboardSkinDocument,
        assets: Map<String, ByteArray>,
    ): Boolean = synchronized(lock) {
        if (document.validateAssets(assets).not()) return false
        val encoded = document.encode()
        if (encoded.size > KeyboardSkinDocument.MAX_DOCUMENT_BYTES) return false
        val skin = runCatching { skinDir(root, skinId) }.getOrNull() ?: return false
        val assetRoot = File(skin, ASSET_DIR_NAME)
        if (!isContained(skin, assetRoot) || assetRoot.exists() && !assetRoot.isDirectory) return false
        val staging = File(skin, "$ASSET_DIR_NAME.tmp-${UUID.randomUUID()}")
        val backup = File(skin, "$ASSET_DIR_NAME.backup-${UUID.randomUUID()}")
        var movedOld = false
        var installedNew = false
        try {
            if (!staging.mkdirs()) return false
            for ((relative, bytes) in assets) {
                val target = safeAssetFile(staging, relative) ?: throw IOException("unsafe asset")
                AtomicFiles.write(target, bytes)
            }
            if (assetRoot.exists()) {
                if (!assetRoot.renameTo(backup)) throw IOException("cannot back up assets")
                movedOld = true
            }
            if (!staging.renameTo(assetRoot)) throw IOException("cannot install assets")
            installedNew = true
            writeDocument(File(skin, DOCUMENT_NAME), encoded)
        } catch (_: Exception) {
            if (installedNew) deleteTree(skin, assetRoot)
            if (movedOld) backup.renameTo(assetRoot)
            deleteTree(skin, staging)
            invalidateLocked(root, skinId)
            return false
        }
        deleteTree(skin, backup)
        invalidateLocked(root, skinId)
        true
    }

    /** Load a complete, validated set once; callers should hand this map to the renderer. */
    fun assets(
        root: File,
        skinId: String,
        document: KeyboardSkinDocument,
    ): Map<String, ByteArray>? = synchronized(lock) {
        if (document.validate().isNotEmpty()) return null
        val dir = runCatching { assetDir(root, skinId) }.getOrNull() ?: return null
        if (!dir.exists()) return if (document.assetReferences().isEmpty()) emptyMap() else null
        if (!dir.isDirectory) return null
        val wanted = document.assetReferences()
        val onDisk = collectAssets(dir) ?: return null
        if (onDisk != wanted) return null
        val files = wanted.map { rel ->
            val file = safeAssetFile(dir, rel) ?: return null
            if (!file.isFile || file.length() > KeyboardSkinDocument.MAX_ASSET_BYTES) return null
            AssetFileStamp(rel, file.lastModified(), file.length()) to file
        }
        val stamp = files.map { it.first }.sortedBy { it.path }
        val key = cacheKey(root, skinId)
        assetCache[key]?.takeIf { it.stamp == stamp }?.let { return copyAssets(it.value) }
        val result = LinkedHashMap<String, ByteArray>()
        var total = 0L
        for ((fileStamp, file) in files) {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
            total += bytes.size
            if (total > KeyboardSkinDocument.MAX_TOTAL_ASSET_BYTES ||
                bytes.size.toLong() != fileStamp.length ||
                !(if (KeyboardSkinDocument.isSafeFontAssetPath(fileStamp.path)) {
                    KeyboardSkinDocument.isValidFont(fileStamp.path, bytes)
                } else KeyboardSkinDocument.isValidImage(fileStamp.path, bytes))
            ) return null
            result[fileStamp.path] = bytes
        }
        val value = result.mapValues { (_, bytes) -> bytes.copyOf() }
        // A keyboard can activate one skin at a time; do not retain every imported image set.
        assetCache.clear()
        assetCache[key] = AssetCache(stamp, value)
        copyAssets(value)
    }

    /** Drop memoized document and image bytes after external edits or a file watcher event. */
    fun invalidate(root: File, skinId: String) = synchronized(lock) {
        invalidateLocked(root, skinId)
    }

    private fun invalidateLocked(root: File, skinId: String) {
        val key = cacheKey(root, skinId)
        documents.remove(key)
        assetCache.remove(key)
        generation++
    }

    private fun skinDir(root: File, skinId: String): File {
        val skins = File(root, "skins")
        val skin = SkinCatalog.skinDir(root, skinId)
        require(isContained(root, skins) && isContained(skins, skin)) { "skin directory escapes root" }
        return skin
    }

    private fun cacheKey(root: File, skinId: String): String =
        runCatching { skinDir(root, skinId).canonicalPath }.getOrElse { "${root.absolutePath}/skins/$skinId" }

    private fun copyAssets(assets: Map<String, ByteArray>): Map<String, ByteArray> =
        assets.mapValues { (_, bytes) -> bytes.copyOf() }

    /** Android uses POSIX rename; Windows host verification needs explicit replace semantics. */
    @android.annotation.SuppressLint("NewApi")
    private fun writeDocument(target: File, bytes: ByteArray) {
        if (File.separatorChar != '\\') {
            AtomicFiles.write(target, bytes)
            return
        }
        val staged = File(target.parentFile, "${target.name}.host-${UUID.randomUUID()}")
        try {
            AtomicFiles.write(staged, bytes)
            java.nio.file.Files.move(
                staged.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            staged.delete()
        }
    }

    private fun safeAssetFile(base: File, relative: String): File? {
        if (!KeyboardSkinDocument.isSafeAssetPath(relative) && !KeyboardSkinDocument.isSafeFontAssetPath(relative)) return null
        val file = File(base, relative)
        return if (isContained(base, file)) file else null
    }

    private fun collectAssets(base: File): Set<String>? {
        if (base.listFiles()?.any { it.name !in setOf("resources", "fonts") } != false) return null
        val result = linkedSetOf<String>()
        val visited = mutableSetOf<String>()
        fun walk(directory: File, prefix: String): Boolean {
            if (!visited.add(directory.canonicalPath)) return false
            val children = directory.listFiles() ?: return false
            for (child in children) {
                if (!isContained(base, child)) return false
                val relative = "$prefix/${child.name}"
                if (child.isDirectory) {
                    if (!walk(child, relative)) return false
                } else {
                    if (!child.isFile || (!KeyboardSkinDocument.isSafeAssetPath(relative) &&
                            !KeyboardSkinDocument.isSafeFontAssetPath(relative))) return false
                    result += relative
                }
            }
            return true
        }
        for (name in listOf("resources", "fonts")) {
            val directory = File(base, name)
            if (!directory.exists()) continue
            if (!directory.isDirectory || !isContained(base, directory) || !walk(directory, name)) return null
        }
        return result
    }

    private fun isContained(base: File, child: File): Boolean = runCatching {
        val rootPath = base.canonicalFile.path.trimEnd(File.separatorChar) + File.separator
        val childPath = child.canonicalFile.path
        childPath.startsWith(rootPath) || childPath == base.canonicalPath
    }.getOrDefault(false)

    /** Cleanup stays inside the dedicated directory and never follows an escaping symlink. */
    private fun deleteTree(base: File, target: File) {
        if (!target.exists() || !isContained(base, target)) return
        val visited = mutableSetOf<String>()
        fun remove(file: File) {
            val canonical = runCatching { file.canonicalPath }.getOrNull() ?: return
            if (!isContained(base, file) || !visited.add(canonical)) {
                file.delete()
                return
            }
            if (file.isDirectory) file.listFiles()?.forEach { remove(it) }
            file.delete()
        }
        remove(target)
    }
}
