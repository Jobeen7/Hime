package com.jobeen.hime.mieskin.hostdata

import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.jobeen.hime.mieskin.host.SkinHost
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Host SAF bridge replacing the jitpack storage library (repo policy:
 *  no jitpack). Same surface the transplanted sync code calls. */
data class StorageDocument(
    val uri: Uri,
    val isDir: Boolean = false,
    val length: Long = 0,
    val lastModified: Long = 0,
)

data class WalkEntry(val relativePath: String, val file: StorageDocument)
data class PersistedPermission(val uri: Uri, val read: Boolean, val write: Boolean)

object StorageAccess {
    private fun doc(uri: Uri): DocumentFile? =
        SkinHost.appContext?.let { DocumentFile.fromTreeUri(it, uri) }
            ?: SkinHost.appContext?.let { DocumentFile.fromSingleUri(it, uri) }

    fun persistedPermissions(): List<PersistedPermission> {
        val ctx = SkinHost.appContext ?: return emptyList()
        return ctx.contentResolver.persistedUriPermissions.map {
            PersistedPermission(it.uri, it.isReadPermission, it.isWritePermission)
        }
    }

    fun releasePersistedPermission(uri: Uri) {
        val ctx = SkinHost.appContext ?: return
        runCatching {
            ctx.contentResolver.releasePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    fun walk(root: Uri): Flow<WalkEntry> = flow {
        val base = doc(root) ?: return@flow
        suspend fun rec(dir: DocumentFile, prefix: String) {
            for (child in dir.listFiles()) {
                val rel = if (prefix.isEmpty()) child.name.orEmpty()
                    else "$prefix/${child.name.orEmpty()}"
                emit(WalkEntry(rel, StorageDocument(
                    child.uri, child.isDirectory, child.length(), child.lastModified(),
                )))
                if (child.isDirectory) rec(child, rel)
            }
        }
        rec(base, "")
    }

    suspend fun <T> readFile(uri: Uri, block: suspend (InputStream) -> T): T {
        val ctx = requireNotNull(SkinHost.appContext)
        val input = requireNotNull(ctx.contentResolver.openInputStream(uri))
        return input.use { block(it) }
    }

    fun delete(uri: Uri): Boolean = doc(uri)?.delete() ?: false

    fun mkdirp(root: Uri, vararg segments: String): StorageDocument {
        var cur = requireNotNull(doc(root))
        for (seg in segments) {
            cur = cur.findFile(seg)?.takeIf { it.isDirectory }
                ?: requireNotNull(cur.createDirectory(seg))
        }
        return StorageDocument(cur.uri, true)
    }

    suspend fun pasteLocalFile(
        path: String, dirUri: Uri, name: String, mime: String, overwrite: Boolean,
    ): StorageDocument {
        val ctx = requireNotNull(SkinHost.appContext)
        val dir = requireNotNull(doc(dirUri))
        if (overwrite) dir.findFile(name)?.delete()
        val target = requireNotNull(dir.createFile(mime, name))
        ctx.contentResolver.openOutputStream(target.uri)?.use { out ->
            File(path).inputStream().use { it.copyTo(out) }
        }
        return StorageDocument(target.uri, false, File(path).length(), File(path).lastModified())
    }
}
