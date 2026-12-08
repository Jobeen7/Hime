// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import com.jobeen.hime.base.util.InputFieldPolicy
import com.jobeen.hime.data.clipboard.sync.ClipAttachmentTransfer
import com.jobeen.hime.data.manager.ClipboardManager as HimeClipboardManager
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * §3.2-13 富媒体剪贴板粘贴：面板图片／文件条目经真实连接提交。
 *
 * 不变量（见 [ImeInputConnection.commitContent] KDoc）：桥接态的虚拟连接
 * 恒返回 false、不取授权；富媒体只能走系统真实连接
 * （[ImeInputMethodService.currentInputConnection]），提交器拿到的连接
 * lambda 必须绑真实连接，绝不绑 `activeInputConnection()`（桥接态会翻
 * 转为虚拟连接）。桥接态由调用方与提交前复核两道门禁。
 *
 * 与来源流程的两处有意偏离（面板条目是历史记录，不是实时剪贴）：
 * - 不做复制后胶囊与异步 MIME 查询：MIME 须能从条目 `localUri` 扩展名
 *   同步推断，推不出时直接回落旧行为（文本提交），不猜、不等。
 * - `commitContent` 失败的 paste 回落，只在该条目就是系统剪贴板当前
 *   首条时才做；历史条目回落 paste 会把当前剪贴板里的无关内容贴进
 *   编辑器，故失败时静默结束（不报成功）。
 */
object ClipMediaMime {

    /** `image/jpg` 是 `image/jpeg` 的同义写法，匹配前统一归一化。 */
    fun normalize(mimeType: String?): String? {
        val normalized = mimeType?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return null
        return if (normalized == "image/jpg") "image/jpeg" else normalized
    }

    fun isRichMedia(mimeType: String?): Boolean {
        val normalized = normalize(mimeType) ?: return false
        return normalized.startsWith("image/") ||
            normalized.startsWith("video/") ||
            normalized.startsWith("audio/")
    }

    /**
     * MIME 匹配（纯函数）：精确相等、`type/*` 通配、`*/*` 通配均支持，
     * 声明与实际任一侧为通配都算匹配（双向通配）。
     */
    fun matches(declared: String?, actual: String?): Boolean {
        val d = normalize(declared) ?: return false
        val a = normalize(actual) ?: return false
        if (d == "*/*" || a == "*/*") return true
        if (d == a) return true
        if (d.endsWith("/*")) return a.substringBefore('/') == d.substringBefore('/')
        if (a.endsWith("/*")) return d.substringBefore('/') == a.substringBefore('/')
        return false
    }

    /** 声明里第一个匹配实际 MIME 的值，无匹配返回 null。 */
    fun firstAccepted(declared: Array<String>?, actual: String?): String? {
        if (actual == null) return null
        return declared?.firstOrNull { matches(it, actual) }
    }

    /**
     * MIME 具体化（纯函数）：声明是具体值直接用；否则用解析器实测值；
     * 仍拿不到则按大类兜底（兜底是猜测，严格校验的宿主可能拒收）。
     */
    fun resolveConcreteMime(declaredMime: String?, resolverMime: String?): String? {
        val declared = normalize(declaredMime)
        if (declared != null && !declared.endsWith("/*")) return declared
        val resolved = normalize(resolverMime)
        if (resolved != null && !resolved.endsWith("/*") && isRichMedia(resolved)) return resolved
        return when ((declared ?: resolved)?.substringBefore('/')) {
            "video" -> "video/mp4"
            "audio" -> "audio/mpeg"
            "image" -> "image/png"
            else -> null
        }
    }

    /** 按 MIME 取暂存文件后缀（只覆盖富媒体与常见文档，其余落 `bin`）。 */
    fun extensionForMime(mimeType: String?): String = when (normalize(mimeType)) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        "image/heic", "image/heif" -> "heic"
        "video/mp4" -> "mp4"
        "video/webm" -> "webm"
        "video/quicktime" -> "mov"
        "audio/mpeg" -> "mp3"
        "audio/mp4" -> "m4a"
        "audio/wav" -> "wav"
        "application/pdf" -> "pdf"
        else -> "bin"
    }

    private fun mimeForExtension(extension: String): String? = when (extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "heic", "heif" -> "image/heic"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/wav"
        "pdf" -> "application/pdf"
        else -> null
    }

    /**
     * 从剪贴板条目推断 MIME（纯函数）：只看 IMAGE/FILE 条目的
     * `localUri` 扩展名；`content://` URI 与无扩展名返回 null（调用方
     * 回落旧行为，不猜）。
     */
    fun mimeForEntry(kind: String, localUri: String): String? {
        if (kind != "IMAGE" && kind != "FILE") return null
        if (localUri.isBlank() || localUri.startsWith("content:")) return null
        val lastSegment = localUri.substringAfterLast('/').substringAfterLast('\\')
        val extension = lastSegment.substringAfterLast('.', "")
        if (extension.isEmpty() || extension == lastSegment) return null
        return mimeForExtension(extension)
    }
}

/**
 * 富媒体提交门禁（纯函数，位掩码／字符串判定，JVM 可测）：
 * 只在普通文本字段、非桥接态、编辑器声明了匹配的 `contentMimeTypes`
 * 时才允许走 `commitContent`；其余一律回落旧行为。
 */
object RichMediaGate {

    fun isContentScheme(uriString: String): Boolean = uriString.startsWith("content://")

    fun allowsRichCommit(
        inputType: Int,
        imeOptions: Int,
        bridgeActive: Boolean,
        entryKind: String,
        declaredMimeTypes: Array<String>?,
        entryMime: String?,
    ): Boolean {
        if (bridgeActive) return false
        // 门 A（字段）：只认文本类；密码／数字／账号类（邮箱／网址／人名）
        // 与声明不做个性化学习的字段永不提交富媒体。
        if ((inputType and InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return false
        if (InputFieldPolicy.isPasswordField(inputType)) return false
        if (InputFieldPolicy.isAccountField(inputType)) return false
        if (InputFieldPolicy.isNoPersonalizedLearning(inputType, imeOptions)) return false
        if (entryKind != "IMAGE" && entryKind != "FILE") return false
        // 门 B（提交方式）：编辑器未声明 contentMimeTypes 时不走
        // commitContent；文本 MIME 永不走富媒体提交。
        val mime = ClipMediaMime.normalize(entryMime) ?: return false
        if (mime.startsWith("text/")) return false
        if (declaredMimeTypes.isNullOrEmpty()) return false
        return declaredMimeTypes.any { ClipMediaMime.matches(it, mime) }
    }
}

/**
 * 富媒体暂存（纯文件 IO，JVM 可测）：把源流复制到自家 FileProvider
 * 缓存目录 `cacheDir/rich_paste/`（与同步附件 `shared/clipboard_sync`
 * 分开，见 `res/xml/file_paths.xml`），单文件 20 MB 上限、0 字节
 * 拒收、只保留最近 3 个文件；超限／空流／异常不留残文件。
 */
object RichMediaStaging {

    const val MAX_MEDIA_BYTES: Long = 20L * 1024 * 1024
    const val KEEP_RECENT_FILES = 3
    const val SUBDIR = "rich_paste"

    fun stagingDir(cacheDir: File): File = File(cacheDir, SUBDIR)

    /** 流式暂存：失败返回 null 且不留文件；文件名带时间戳＋随机后缀防同毫秒覆盖。 */
    fun stage(input: InputStream, mimeType: String?, cacheDir: File): File? {
        val dir = stagingDir(cacheDir).apply { mkdirs() }
        val tmp = runCatching { File.createTempFile("paste-", ".tmp", dir) }.getOrNull()
            ?: return null
        try {
            val size = tmp.outputStream().use { ClipAttachmentTransfer.copyBounded(input, it, MAX_MEDIA_BYTES) }
            if (size == 0L) {
                tmp.delete()
                return null
            }
            val dest = File(dir, "paste_${System.currentTimeMillis()}_${UUID.randomUUID().toString().replace("-", "").take(8)}.${ClipMediaMime.extensionForMime(mimeType)}")
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                return null
            }
            prune(dir)
            return dest
        } catch (e: Exception) {
            tmp.delete()
            return null
        }
    }

    /** 只保留最近 3 个暂存文件（按最后修改时间降序裁剪）。 */
    fun prune(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() } ?: return
        files.drop(KEEP_RECENT_FILES).forEach { it.delete() }
    }
}

/**
 * 富媒体提交器：面板图片／文件条目 → 真实编辑器 `commitContent`。
 *
 * 只依赖四个注入（context／scope／取真实连接／取当前编辑器信息）＋桥接
 * 态查询；异步链：主线程快照期望编辑器 → IO 线程解析 MIME 并暂存 →
 * 回主线程重取连接与编辑器信息，`packageName` 变了直接丢弃（编辑器已
 * 切换）、不提交、不回落、不留授权。
 */
class RichMediaCommitter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val currentConnection: () -> InputConnection?,
    private val currentEditorInfo: () -> EditorInfo?,
    private val isBridgeActive: () -> Boolean = { false },
) {

    /**
     * 尝试提交。返回 true＝已启动异步提交（调用方可按已粘贴收起面板）；
     * 返回 false＝门禁未过或无可用源，调用方按旧行为继续。
     * 完成情况经 [onFinished] 回调（主线程，true＝已落入编辑器）。
     */
    fun commit(
        entry: HimeClipboardManager.Entry,
        onFinished: (Boolean) -> Unit = {},
    ): Boolean {
        val info = currentEditorInfo() ?: return false
        if (currentConnection() == null) return false
        if (isBridgeActive()) return false
        val declared = EditorInfoCompat.getContentMimeTypes(info)
        val entryMime = ClipMediaMime.mimeForEntry(entry.kind, entry.localUri)
        // 扩展名推不出 MIME 的 content:// 条目不在此路覆盖（见文件头注释）。
        if (entryMime == null) return false
        if (!RichMediaGate.allowsRichCommit(
                info.inputType, info.imeOptions, false, entry.kind, declared, entryMime,
            )
        ) return false
        val expectedPackage = info.packageName
        val allowPasteFallback = isLiveClipboardEntry(entry)
        scope.launch {
            val concreteMime = withContext(Dispatchers.IO) {
                ClipMediaMime.resolveConcreteMime(
                    ClipMediaMime.firstAccepted(declared, entryMime), entryMime,
                )
            } ?: run {
                withContext(Dispatchers.Main) { onFinished(false) }
                return@launch
            }
            val staged = withContext(Dispatchers.IO) {
                stageEntry(entry, concreteMime)
            }
            withContext(Dispatchers.Main) {
                if (staged == null) {
                    onFinished(false)
                    return@withContext
                }
                val freshConnection = currentConnection()
                val freshInfo = currentEditorInfo()
                // 编辑器切换中途丢弃：删暂存文件，不提交、不回落、不留授权。
                if (freshConnection == null || freshInfo == null ||
                    freshInfo.packageName != expectedPackage || isBridgeActive()
                ) {
                    runCatching { staged.file.delete() }
                    onFinished(false)
                    return@withContext
                }
                val committed = runCatching {
                    val contentInfo = InputContentInfoCompat(
                        staged.uri,
                        ClipDescription(entry.text.ifBlank { staged.uri.lastPathSegment ?: "image" }, arrayOf(concreteMime)),
                        null,
                    )
                    InputConnectionCompat.commitContent(
                        freshConnection,
                        freshInfo,
                        contentInfo,
                        InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                        null,
                    )
                }.getOrDefault(false)
                if (committed) {
                    onFinished(true)
                } else if (allowPasteFallback) {
                    // 仅当该条目就是系统剪贴板当前首条时回落 paste；
                    // 历史条目不回落（会误贴当前剪贴板里的无关内容）。
                    val pasted = runCatching {
                        freshConnection.performContextMenuAction(android.R.id.paste)
                    }.getOrDefault(false)
                    onFinished(pasted)
                } else {
                    onFinished(false)
                }
            }
        }
        // 提交用暂存完成后的重取值，防悬空连接。
        return true
    }

    /** 暂存结果：文件本体（丢弃时删除）与对外授权的 FileProvider URI。 */
    private data class StagedRef(val file: File, val uri: Uri)

    /** 该条目是否就是系统剪贴板当前首条（paste 回落的安全前提）。 */
    private fun isLiveClipboardEntry(entry: HimeClipboardManager.Entry): Boolean {
        if (!RichMediaGate.isContentScheme(entry.localUri)) return false
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        val firstUri = runCatching { clipboard.primaryClip?.getItemAt(0)?.uri?.toString() }.getOrNull()
        return firstUri != null && firstUri == entry.localUri
    }

    /** IO 线程：源流复制到自家缓存并转 FileProvider URI；失败返回 null。 */
    private fun stageEntry(entry: HimeClipboardManager.Entry, mimeType: String): StagedRef? {
        val cacheDir = context.cacheDir ?: return null
        val staged: File? = when {
            RichMediaGate.isContentScheme(entry.localUri) -> {
                val uri = Uri.parse(entry.localUri)
                val input = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
                    ?: return null
                input.use { RichMediaStaging.stage(it, mimeType, cacheDir) }
            }
            else -> {
                val file = File(entry.localUri)
                if (!file.isFile) return null
                runCatching { file.inputStream().use { RichMediaStaging.stage(it, mimeType, cacheDir) } }.getOrNull()
            }
        }
        val file = staged ?: return null
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull() ?: return null
        return StagedRef(file, uri)
    }
}
