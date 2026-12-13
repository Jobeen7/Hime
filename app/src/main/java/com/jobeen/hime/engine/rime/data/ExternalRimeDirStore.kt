// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.engine.rime.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import com.jobeen.hime.base.util.appContext
import com.jobeen.hime.skin.diag.DiagLog
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import timber.log.Timber

/**
 * F21 外部 Rime 工作目录（Android 接线层）：
 * [ExternalRimeDir] 只有纯文件校验与事务切换偏好值——调用方（设置页）
 * 在此接线：SAF 目录选择（`ACTION_OPEN_DOCUMENT_TREE` 取持久授权）、
 * 树 Uri → 本机路径解析、写入探针校验（权限校验的地面真值）、
 * 切换时跨进程锁（[CrossProcessUserDataLock]，防部署撞切换）与
 * 切换后复位 [DataManager] 迁移守卫（新根首访重跑方案目录迁移）。
 *
 * 权限口径（2026-10-06 审查已删 `MANAGE_EXTERNAL_STORAGE`，不再引回）：
 * 共享存储目录的原始 File 写入在 Android 11+ 受作用域存储限制，
 * SAF 授权本身不扩展 File 写权限——能否写入以 [probeWritable] 实测
 * 为准，测不过即拒绝切换并明示原因，不静默落到坏目录。
 * 偏好用同步 commit 写盘（:ime 进程下次启动重读即见新值；进程内
 * SharedPreferences 缓存不跨进程，切换后须重启输入法才生效，见设置页提示）。
 */
object ExternalRimeDirStore {
    const val PREFS_NAME = "external_rime_dir"
    const val KEY_ROOT_PATH = "external_root_path"
    const val KEY_ROOT_URI = "external_root_uri"

    /** SAF 外部存储文档根（主存储卷的本机路径；单测可覆写）。 */
    const val PRIMARY_BASE = "/storage/emulated/0"

    private const val TREE_AUTHORITY = "com.android.externalstorage.documents"

    /** 校验失败原因（UI 映射为文案；纯枚举，可 JVM 单测）。 */
    enum class InvalidReason { NOT_DIRECTORY, NOT_WRITABLE, PROBE_FAILED }

    /** 目录校验结果。 */
    sealed class Validation {
        object Ok : Validation()
        data class Invalid(val reason: InvalidReason) : Validation()
    }

    /** 切换结果：失败即已回滚（[Failed.rolledBack]）或未动任何状态。 */
    sealed class SwitchResult {
        object Success : SwitchResult()
        data class Invalid(val reason: InvalidReason) : SwitchResult()
        object Busy : SwitchResult()
        data class Failed(val rolledBack: Boolean) : SwitchResult()
    }

    // ---- 纯逻辑（无 Android API，可 JVM 单测） ----

    /**
     * 百分号解码（`%XX` 按 UTF-8 字节还原；`+` 保持原样，
     * 与 `URLDecoder`（`+`→空格）不同——目录名含 `+` 时不被改写）。
     */
    fun decodePercent(s: String): String {
        if ('%' !in s) return s
        val bytes = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '%' && i + 2 < s.length) {
                val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                if (v != null) {
                    bytes.write(v)
                    i += 3
                    continue
                }
            }
            // 非 ASCII 字符按 UTF-8 编码后写入，与 %XX 字节同一码流。
            val encoded = c.toString().toByteArray(Charsets.UTF_8)
            bytes.write(encoded)
            i++
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    /**
     * SAF 树／文档 Uri → 本机路径（主存储卷 `primary:相对路径` →
     * `$primaryBase/相对路径`；副卷 `XXXX-XXXX:相对路径` →
     * `/storage/XXXX-XXXX/相对路径`）。非外部存储文档、缺卷标、
     * 含 `..` 穿越时返回 null（调用方明示“无法解析为本地路径”）。
     */
    fun resolveTreeUriToFile(uriString: String, primaryBase: String = PRIMARY_BASE): File? {
        val prefix = "content://$TREE_AUTHORITY/"
        if (!uriString.startsWith(prefix)) return null
        val rest = uriString.removePrefix(prefix)
        val docId = when {
            rest.startsWith("tree/") -> decodePercent(rest.removePrefix("tree/").substringBefore('/'))
            rest.startsWith("document/") -> decodePercent(rest.removePrefix("document/").substringBefore('/'))
            else -> return null
        }
        if (docId.isBlank()) return null
        val colon = docId.indexOf(':')
        if (colon < 0) return null
        val volume = docId.substring(0, colon)
        val rel = docId.substring(colon + 1)
        if (volume.isBlank()) return null
        if (rel.split('/').any { it == ".." }) return null
        val base = if (volume == "primary") {
            primaryBase
        } else {
            if (!volume.matches(Regex("[A-Za-z0-9-]+"))) return null
            "/storage/$volume"
        }
        return if (rel.isEmpty()) File(base) else File(base, rel)
    }

    /** 写入探针：目录内建临时文件、写读回删，全程任一步失败即 false。 */
    fun probeWritable(dir: File): Boolean {
        if (!dir.isDirectory || !dir.canWrite()) return false
        var probe: File? = null
        return try {
            probe = File.createTempFile(".hime-probe-", ".tmp", dir)
            probe.writeText("probe")
            if (probe.readText() != "probe") return false
            true
        } catch (_: Exception) {
            false
        } finally {
            runCatching { probe?.delete() }
        }
    }

    /** 切换前校验：是目录 → 可写标志 → 写入探针（地面真值）。 */
    fun validateRoot(dir: File): Validation {
        if (!dir.exists() || !dir.isDirectory) return Validation.Invalid(InvalidReason.NOT_DIRECTORY)
        if (!dir.canWrite()) return Validation.Invalid(InvalidReason.NOT_WRITABLE)
        if (!probeWritable(dir)) return Validation.Invalid(InvalidReason.PROBE_FAILED)
        return Validation.Ok
    }

    /**
     * 事务切换纯核（供单测与 Android 入口共用）：
     * 校验 → 取锁（忙即 [SwitchResult.Busy]，不动状态）→ [ExternalRimeDir]
     * 偏好事务切换（写后复验，失败回滚）→ 提交后回调 [onCommitted]；
     * 锁在 finally 释放。调用方在 [onCommitted] 里复位 [DataManager] 守卫。
     */
    fun switchRoot(
        dir: File,
        readCurrent: () -> String?,
        writeNext: (String?) -> Unit,
        tryLock: () -> CrossProcessUserDataLock.AcquireResult,
        releaseLock: () -> Unit,
        onCommitted: () -> Unit,
    ): SwitchResult {
        val validation = validateRoot(dir)
        if (validation is Validation.Invalid) return SwitchResult.Invalid(validation.reason)
        return when (tryLock()) {
            CrossProcessUserDataLock.AcquireResult.BUSY -> SwitchResult.Busy
            CrossProcessUserDataLock.AcquireResult.FAILED -> SwitchResult.Failed(false)
            CrossProcessUserDataLock.AcquireResult.ACQUIRED -> {
                try {
                    val ok = ExternalRimeDir.switchTransactional(dir, readCurrent, writeNext)
                    if (!ok) return SwitchResult.Failed(true)
                    onCommitted()
                    SwitchResult.Success
                } finally {
                    releaseLock()
                }
            }
        }
    }

    // ---- Android 偏好与权限 ----

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 已配置的外部根路径（null＝内置目录）；非法空白值按未配置处理。 */
    fun configuredRootPath(context: Context = appContext): String? =
        prefs(context).getString(KEY_ROOT_PATH, null)?.takeIf { it.isNotBlank() }

    /** 已配置的外部根 SAF 树 Uri（持久授权凭证；null＝未走 SAF 选择）。 */
    fun configuredRootUri(context: Context = appContext): String? =
        prefs(context).getString(KEY_ROOT_URI, null)?.takeIf { it.isNotBlank() }

    fun configuredRootFile(context: Context = appContext): File? =
        configuredRootPath(context)?.let { runCatching { File(it) }.getOrNull() }

    /**
     * 生效根：已配置外部根仍可用时用它，否则回落内置根。
     * 只做轻量 [ExternalRimeDir.isUsableRoot] 判定（存在＋目录＋可写标志），
     * 不跑写入探针——[DataManager.schemeDirsRoot] 每次访问都调，不宜建临时文件。
     * S27：回落不再静默——首次回落记日志（[noteFallbackOnce]，每进程一次），
     * 设置页另有警告卡与进页提示（见 ExternalRimeDirScreen）。
     */
    fun effectiveRootFile(context: Context = appContext, builtinRoot: File): File {
        val external = configuredRootFile(context)
        val uri = configuredRootUri(context)
        if (external != null && !shouldUseExternalRoot(
                hasSafUri = uri != null,
                hasPersistedPermission = uri == null || hasPersistedPermission(context, uri),
                usable = ExternalRimeDir.isUsableRoot(external),
            )
        ) {
            noteFallbackOnce()
            return builtinRoot
        }
        return external ?: builtinRoot
    }

    /** SAF 授权被撤销即不再信任该根（纯函数）。 */
    internal fun shouldUseExternalRoot(
        hasSafUri: Boolean,
        hasPersistedPermission: Boolean,
        usable: Boolean,
    ): Boolean = usable && (!hasSafUri || hasPersistedPermission)

    private val fallbackLogged = AtomicBoolean(false)

    /**
     * S27 回落显性记账（每进程只记一次）：已配外部根不可用、生效根
     * 回落内置时记 Timber + DiagLog WARN（进导出诊断日志缓冲）。
     * 只记操作与阶段，不记目录路径。返回 true = 本次调用记了日志。
     */
    fun noteFallbackOnce(): Boolean {
        if (!fallbackLogged.compareAndSet(false, true)) return false
        Timber.w("external-rime-dir: configured root unusable, fell back to built-in")
        DiagLog.w(
            "external-rime-dir", "fallback_to_builtin",
            mapOf("op" to "external_root", "stage" to "fallback"),
        )
        return true
    }

    /** 仅单元测试：复位回落记账，供单测内反复验证。 */
    internal fun resetFallbackNoteForTest() {
        fallbackLogged.set(false)
    }

    /** 该 SAF 树 Uri 的持久读写授权是否仍在（被用户在系统里撤销即 false）。 */
    fun hasPersistedPermission(context: Context, uriString: String): Boolean {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return runCatching {
            context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        }.getOrDefault(false)
    }

    /** 为 SAF 树 Uri 取持久读写授权（用户刚选完目录时调；失败返回 false）。 */
    fun takePersistablePermission(context: Context, uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            true
        }.onFailure {
            Timber.w(it, "external-rime-dir: takePersistableUriPermission failed")
        }.getOrDefault(false)
    }

    /** 写偏好（路径＋SAF Uri 同一 edit 同步 commit；null 路径即清掉外部配置）。 */
    private fun saveRoot(context: Context, path: String?, uriString: String?): Boolean {
        val editor = prefs(context).edit()
        if (path == null) {
            editor.remove(KEY_ROOT_PATH).remove(KEY_ROOT_URI)
        } else {
            editor.putString(KEY_ROOT_PATH, path)
            if (uriString == null) editor.remove(KEY_ROOT_URI) else editor.putString(KEY_ROOT_URI, uriString)
        }
        return editor.commit()
    }

    /**
     * 切换到外部目录（Android 入口）：校验 → 锁当前 userDataDir →
     * 偏好事务切换 → 复位 [DataManager] 迁移守卫。调用方在 IO 线程调。
     */
    fun switchTo(context: Context, dir: File, uriString: String? = null): SwitchResult {
        val lockDir = runCatching { DataManager.userDataDir }.getOrNull()
            ?: return SwitchResult.Failed(false)
        val previousUri = configuredRootUri(context)
        val result = switchRoot(
            dir = dir,
            readCurrent = { configuredRootPath(context) },
            writeNext = {
                val uriForPath = if (it == null) null else if (it == dir.canonicalPath) uriString else previousUri
                if (!saveRoot(context, it, uriForPath)) {
                    throw IllegalStateException("external root preference commit failed")
                }
            },
            tryLock = { CrossProcessUserDataLock.tryAcquire(lockDir) },
            releaseLock = { CrossProcessUserDataLock.release() },
            onCommitted = { DataManager.onExternalRootChanged() },
        )
        if (result is SwitchResult.Success) {
            if (previousUri != null && previousUri != uriString) {
                releasePersistablePermission(context, previousUri)
            }
        } else if (uriString != null && uriString != previousUri) {
            // 切换未成功：刚取的持久授权不保留。
            releasePersistablePermission(context, uriString)
        }
        return result
    }

    fun releasePersistablePermission(context: Context, uriString: String) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    /**
     * 恢复内置目录：不校验目标（内置根恒可用），只取锁、清偏好、
     * 复位迁移守卫；锁忙时返回 [SwitchResult.Busy]，不动状态。
     */
    fun restoreBuiltin(context: Context): SwitchResult {
        val lockDir = runCatching { DataManager.userDataDir }.getOrNull()
            ?: return SwitchResult.Failed(false)
        return when (CrossProcessUserDataLock.tryAcquire(lockDir)) {
            CrossProcessUserDataLock.AcquireResult.BUSY -> SwitchResult.Busy
            CrossProcessUserDataLock.AcquireResult.FAILED -> SwitchResult.Failed(false)
            CrossProcessUserDataLock.AcquireResult.ACQUIRED -> {
                try {
                    val previousUri = configuredRootUri(context)
                    if (!saveRoot(context, null, null)) return SwitchResult.Failed(true)
                    if (previousUri != null) releasePersistablePermission(context, previousUri)
                    DataManager.onExternalRootChanged()
                    SwitchResult.Success
                } finally {
                    CrossProcessUserDataLock.release()
                }
            }
        }
    }
}
