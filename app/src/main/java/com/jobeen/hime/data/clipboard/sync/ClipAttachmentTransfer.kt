// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.data.clipboard.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.jobeen.hime.base.speech.cloud.AndroidBase64Codec
import com.jobeen.hime.base.speech.cloud.Base64Codec
import com.jobeen.hime.base.util.DigestUtil
import com.jobeen.hime.data.manager.ClipboardManager
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * F13 图片/文件附件传输（B5a，最小实现）：
 * 监听到的 `content://` uri → 流式复制到 cache staging（32 MiB 硬上限，
 * 永不整读进内存）→ 按后端上传本体；接收侧流式落盘到同一目录。
 * 落盘目录在 FileProvider 的 `cache-path shared/` 之下，面板缩略图
 * 按本地文件路径解码，点行回发时经 FileProvider 重发 `ClipData.newUri`。
 * 本地历史不存图片行：监听到的图片/文件只上传，不进 Room。
 */
object ClipAttachmentTransfer {

    /** 单附件硬上限：32 MiB（七家共识值；接收先按声明 size 拒，再流式读）。 */
    const val MAX_ATTACHMENT_BYTES: Long = ClipSyncWire.MAX_TRANSFER_BYTES

    /** 本地附件缓存上限：32 个文件或 200 MiB，按旧淘汰。 */
    const val MAX_CACHED_FILES = 32
    const val MAX_CACHED_BYTES: Long = 200L * 1024 * 1024

    private const val ATTACHMENT_SUBDIR = "shared/clipboard_sync"

    /** Base64 分块大小：57 KiB（3 的倍数，编码后 76 KiB／块）。 */
    const val BASE64_CHUNK_BYTES = 57 * 1024

    data class StagedAttachment(
        val file: File,
        val fileName: String,
        val sha256Hex: String,
        val mimeType: String?,
        val sizeBytes: Long,
        val kind: ClipKind,
    )

    fun attachmentDir(cacheDir: File): File = File(cacheDir, ATTACHMENT_SUBDIR)

    /**
     * 附件目录归属校验（SF-13 纵深）：源文件 canonical 路径必须在附件
     * 目录内。canonical 化消掉 `..` 与符号链接；目录边界用分隔符卡死
     * （同名前缀目录如 shared/clipboard_sync_evil 不算在内）。
     * tryResendAttachment 与 RichMediaCommitter.stageEntry 共用此一处，
     * 不各写一份路径判定。
     */
    fun isInsideAttachmentDir(cacheDir: File, file: File): Boolean {
        val dir = runCatching { attachmentDir(cacheDir).canonicalFile }.getOrNull()
            ?: return false
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return false
        return canonical.path.startsWith(dir.path + File.separator)
    }

    fun typeForMime(mimeType: String?): ClipKind =
        if (mimeType?.startsWith("image/", ignoreCase = true) == true) ClipKind.IMAGE
        else ClipKind.FILE

    fun extensionForMime(mimeType: String?): String = when (mimeType?.lowercase()) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        "image/heic", "image/heif" -> "heic"
        "text/plain" -> "txt"
        "application/pdf" -> "pdf"
        "application/zip" -> "zip"
        else -> "bin"
    }

    /** 文件名＝内容 SHA-256 ＋按 MIME 的后缀（稳定、可去重、不含原文件名）。 */
    fun fileNameFor(sha256Hex: String, mimeType: String?): String =
        "$sha256Hex.${extensionForMime(mimeType)}"

    fun isSha256Hex(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    /**
     * 分块 Base64 编码：每次读满 [BASE64_CHUNK_BYTES]（57 KiB，3 的倍数）
     * 再编码，[emit] 逐段收编码文本；不整读文件进内存（峰值约 76 KiB／块）。
     * 末块不足 57 KiB 时由编码器正常补 `=`，中间块恒为 3 的倍数、不补位。
     * minSdk 24 无 java.util.Base64，编解码必经 [Base64Codec]（见其 KDoc）。
     */
    fun encodeBase64Chunked(
        file: File,
        codec: Base64Codec = AndroidBase64Codec,
        emit: (String) -> Unit,
    ) {
        file.inputStream().buffered().use { input ->
            val buf = ByteArray(BASE64_CHUNK_BYTES)
            var filled = 0
            while (true) {
                val n = input.read(buf, filled, buf.size - filled)
                if (n < 0) break
                filled += n
                if (filled == buf.size) {
                    emit(codec.encodeToString(buf))
                    filled = 0
                }
            }
            if (filled > 0) emit(codec.encodeToString(buf.copyOf(filled)))
        }
    }

    /** 文件 → Base64 字符串（分块流式编码，不整读文件；结果串本身不可免）。 */
    fun base64EncodeFile(file: File, codec: Base64Codec = AndroidBase64Codec): String {
        val out = StringBuilder(((file.length() + 2) / 3 * 4).toInt().coerceAtLeast(0))
        encodeBase64Chunked(file, codec) { out.append(it) }
        return out.toString()
    }

    /**
     * 接收侧按内容哈希命名（与上传侧 [fileNameFor] 同口径，扩展名取服务端
     * 原名）：两份不同附件同名时不再互相覆盖，旧历史行的 localUri 不会
     * 指向新文件内容；同内容重复下载落同一文件、可去重。
     */
    fun receivedFileForName(cacheDir: File, dataName: String, sha256Hex: String): File {
        val ext = dataName.substringAfterLast('/').substringAfterLast('\\')
            .substringAfterLast('.', "")
            .lowercase()
            .takeIf { it.isNotEmpty() && it.length <= 10 && it.all { c -> c.isLetterOrDigit() } }
            ?: "bin"
        return File(attachmentDir(cacheDir).apply { mkdirs() }, "$sha256Hex.$ext")
    }

    /** 有界流式复制：超 [maxBytes] 即抛错，不让失控内容撑爆进程。 */
    @Throws(IOException::class)
    fun copyBounded(input: InputStream, output: OutputStream, maxBytes: Long): Long {
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > maxBytes) throw IOException("Attachment exceeds limit: $total > $maxBytes")
            output.write(buf, 0, n)
        }
        output.flush()
        return total
    }

    /** 流式 staging：先落临时文件再按内容哈希改名，失败不留残文件。 */
    @Throws(IOException::class)
    fun stageStream(input: InputStream, mimeType: String?, cacheDir: File): StagedAttachment {
        val dir = attachmentDir(cacheDir).apply { mkdirs() }
        val tmp = File.createTempFile("stage-", ".tmp", dir)
        try {
            val size = tmp.outputStream().use { copyBounded(input, it, MAX_ATTACHMENT_BYTES) }
            val hash = DigestUtil.sha256Hex(tmp)
            val name = fileNameFor(hash, mimeType)
            val dest = File(dir, name)
            if (dest.exists()) {
                tmp.delete()
            } else if (!tmp.renameTo(dest)) {
                tmp.delete()
                throw IOException("Failed to stage attachment")
            }
            pruneAttachments(dir)
            return StagedAttachment(dest, name, hash, mimeType, size, typeForMime(mimeType))
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** 从系统剪贴板 uri 取本体：只收 `content` scheme；自家 FileProvider 的 uri 不外传。 */
    fun stageContentUri(resolver: ContentResolver, uri: Uri, cacheDir: File): StagedAttachment? {
        if (uri.scheme != "content") return null
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
        val input = runCatching { resolver.openInputStream(uri) }.getOrNull() ?: return null
        return runCatching {
            input.use { stageStream(it, mime, cacheDir) }
        }.getOrNull()
    }

    /** 自家 FileProvider 的 uri（本应用分享/复制出去的）不回传，避免自循环外泄。 */
    fun isOwnFileProviderUri(context: Context, uri: Uri): Boolean =
        uri.scheme == "content" && uri.authority == "${context.packageName}.fileprovider"

    /** 服务端给的文件名只取最后一段，防 `../` 穿目录；无后缀时按类型补。 */
    fun attachmentFileForName(cacheDir: File, dataName: String): File {
        val base = dataName.substringAfterLast('/').substringAfterLast('\\')
            .takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "attachment.bin"
        return File(attachmentDir(cacheDir).apply { mkdirs() }, base)
    }

    /** 按旧淘汰：超 32 个文件或 200 MiB 时从最旧的删。 */
    fun pruneAttachments(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        var count = files.size
        for (file in files) {
            if (count <= MAX_CACHED_FILES && total <= MAX_CACHED_BYTES) break
            val len = file.length()
            if (file.delete()) {
                count--
                total -= len
            }
        }
    }

    /**
     * 点行回发：IMAGE/FILE 行且本地附件文件还在时，经 FileProvider
     * 重发 `ClipData.newUri` 到系统剪贴板（目标应用粘贴得本体）；
     * 否则返回 false，由调用方按旧行为提交文本。
     */
    fun tryResendAttachment(context: Context, entry: ClipboardManager.Entry): Boolean {
        if (entry.kind != ClipKind.IMAGE.name && entry.kind != ClipKind.FILE.name) return false
        val path = entry.localUri
        if (path.isBlank() || path.startsWith("content:")) return false
        val file = File(path)
        if (!file.isFile || !file.exists()) return false
        // 只认自家附件目录下的文件，不替任意路径背书。
        if (!isInsideAttachmentDir(context.cacheDir, file)) return false
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return false
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as? android.content.ClipboardManager ?: return false
        cm.setPrimaryClip(
            android.content.ClipData.newUri(context.contentResolver, entry.text.ifBlank { file.name }, uri),
        )
        return true
    }
}
