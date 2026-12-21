// SPDX-License-Identifier: Apache-2.0
package com.jobeen.hime.base.speech

import android.content.Context
import com.jobeen.hime.data.App
import java.io.File

/** 离线识别语言（与编目条目 languages 字段同口径：zh/en/ja/yue/ko）。 */
enum class AsrLanguage(val id: String, val displayName: String) {
    CHINESE("zh", "中文"),
    ENGLISH("en", "英文"),
    JAPANESE("ja", "日语"),
    CANTONESE("yue", "粤语"),
    KOREAN("ko", "韩语"),
}

/** 键值存储的最小口径（生产走 SharedPreferences，单测走内存实现）。 */
interface AsrPrefs {
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
    fun getBoolean(key: String, default: Boolean): Boolean
    fun putBoolean(key: String, value: Boolean)
    fun contains(key: String): Boolean
}

internal class SharedPreferencesAsrPrefs(context: Context, name: String) : AsrPrefs {
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        prefs.getBoolean(key, default)

    override fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    override fun contains(key: String): Boolean = prefs.contains(key)
}

/**
 * F11 离线模型存储：每编目模型一个目录 + 选择偏好。
 *
 * 目录：
 * - 编目模型：`<modelDir>/speech-models/<模型 id>/`（modelDir 即
 *   [App.modelDir]；测试传临时目录）。
 * - 既有单模型：[App.speechModelDir]（legacy 目录）不动——它是
 *   已装用户的当前模型；未选编目模型时仍以它为活动目录。
 *
 * 选择分两层：全局 `selected_model`（服务启动时活动目录的依据）
 * 与分语言 `selected_model_<lang>`（切换流按语言解析的依据）；
 * 旧全局选择在分语言未存时作只读回退。
 */
/** 编目模型在盘校验结果（Check 模式：只认状态＋磁盘实测）。 */
enum class AsrModelCheck {
    /** 文件布局完整且非空，可列为已安装。 */
    READY,

    /** 未下载（未知 id／目录或文件缺失／布局未核对）。 */
    MISSING,

    /** 文件在但损坏（空文件／已记损坏标记）：不列为已安装。 */
    INTEGRITY_ERROR,
}

class AsrModelStore(
    private val modelRoot: File,
    private val legacyDir: File,
    private val prefs: AsrPrefs,
) {
    companion object {
        const val PREFS_NAME = "asr_model"
        const val STORE_DIR_NAME = "speech-models"
        const val KEY_SELECTED_MODEL = "selected_model"

        fun selectedModelKey(language: AsrLanguage): String = "selected_model_${language.id}"

        fun refinementKey(language: AsrLanguage): String = "refinement_${language.id}"

        /** 损坏标记键（D4 第二层）。 */
        fun corruptedKey(id: String): String = "corrupted_model_$id"

        /** 已验证下载标记键：值是下载时核对过摘要的资产名。 */
        fun verifiedKey(id: String): String = "verified_model_$id"

        fun forApp(context: Context): AsrModelStore = AsrModelStore(
            modelRoot = App.modelDir,
            legacyDir = App.speechModelDir,
            prefs = SharedPreferencesAsrPrefs(context, PREFS_NAME),
        )
    }

    fun modelDirFor(id: String): File = File(File(modelRoot, STORE_DIR_NAME), id)

    /**
     * 该编目模型是否已完整下载（按其架构的文件布局判定）。
     * 只认 [checkModel] == READY：损坏标记与空文件都不算就绪。
     * （checkModel 内用 V1 的按条目定位 locate(dir, entry)，
     * 保留 streaming 区分与全部 8 架构布局。）
     */
    fun isReady(id: String): Boolean = checkModel(id) == AsrModelCheck.READY

    /** 既有单模型（legacy 目录）是否就绪。 */
    fun isLegacyReady(): Boolean = findSpeechModelFiles(legacyDir) != null

    /**
     * Check 模式校验（状态＋磁盘实校验，不只认偏好记录）：
     * 已记损坏 → INTEGRITY_ERROR；未知 id／布局缺失 → MISSING；
     * 任一应有文件不存在或为空 → INTEGRITY_ERROR（空文件是
     * 中断下载最常见的残留）；其余 READY。
     * 诚实上限：编目无逐文件摘要，内容被截断但非空的损坏仍会
     * 漏网（与只验大小的同类实现同一上限），只能拦住空文件与
     * 缺失文件——不要把 READY 当成逐字节校验。
     */
    fun checkModel(id: String): AsrModelCheck {
        if (isMarkedCorrupted(id)) return AsrModelCheck.INTEGRITY_ERROR
        val entry = OfflineAsrModelCatalog.modelById(id) ?: return AsrModelCheck.MISSING
        // 按条目定位（V1）：保留 streaming 区分与全部 8 架构布局。
        val files = CatalogModelFiles.locate(modelDirFor(id), entry)
            ?: return AsrModelCheck.MISSING
        // 只认经摘要校验的下载：布局齐全但无已验证标记的在盘
        // 文件（预置/植入/旧版本遗留）不算就绪，须重下校验包。
        if (!isVerifiedDownload(id)) return AsrModelCheck.INTEGRITY_ERROR
        // 空文件是不完整下载残留；定位结果含分词目录（FunASR/Qwen3）
        // 时按目录判空，不拿 !isFile 误判目录为损坏。
        return if (files.any { isLocatedEntryDamaged(it) }) {
            AsrModelCheck.INTEGRITY_ERROR
        } else {
            AsrModelCheck.READY
        }
    }

    private fun isLocatedEntryDamaged(it: File): Boolean = when {
        it.isFile -> it.length() == 0L
        it.isDirectory -> it.listFiles().isNullOrEmpty()
        else -> true
    }

    /** 已完整下载的编目模型 id（校验失败项一律剔除，不冒充已安装）。 */
    fun installedIds(): List<String> =
        OfflineAsrModelCatalog.MODELS.map { it.id }.filter { isReady(it) }

    /**
     * 损坏标记（第二层）：磁盘校验失败或引擎加载失败时记下，
     * 该模型不再列为已安装／不可选，直到重下成功或卸载清掉。
     * 标记只是记录——[checkModel] 每次仍重验磁盘，不拿标记
     * 代替实测。
     */
    fun markModelCorrupted(id: String) {
        prefs.putBoolean(corruptedKey(id), true)
    }

    /** 清掉损坏标记（重下成功／卸载时调用）。 */
    fun clearCorrupted(id: String) {
        prefs.putBoolean(corruptedKey(id), false)
    }

    /** 该模型是否记了损坏标记。 */
    fun isMarkedCorrupted(id: String): Boolean =
        prefs.getBoolean(corruptedKey(id), false)

    /** 记下该模型已通过摘要校验下载（资产名与编目一致才算）。 */
    fun markVerifiedDownload(id: String) {
        val entry = OfflineAsrModelCatalog.modelById(id) ?: return
        prefs.putString(verifiedKey(id), entry.archiveName)
    }

    fun isVerifiedDownload(id: String): Boolean {
        val entry = OfflineAsrModelCatalog.modelById(id) ?: return false
        return prefs.getString(verifiedKey(id)) == entry.archiveName
    }

    fun clearVerifiedDownload(id: String) {
        prefs.putString(verifiedKey(id), null)
    }

    /** 全部记了损坏标记的编目模型 id。 */
    fun corruptedIds(): List<String> =
        OfflineAsrModelCatalog.MODELS.map { it.id }.filter { isMarkedCorrupted(it) }

    /**
     * 孤儿清理（第二层）：删模型根下不在编目里的子目录与残留
     * 的 .tmp／.old／.part 临时项（中断的下载／替换残留），
     * 返回删掉的名字。编目内模型目录与未知零散文件一律不动。
     */
    fun cleanupOrphansAndPartFiles(): List<String> {
        val root = File(modelRoot, STORE_DIR_NAME)
        if (!root.isDirectory) return emptyList()
        val known = OfflineAsrModelCatalog.MODELS.map { it.id }.toSet()
        val removed = mutableListOf<String>()
        root.listFiles().orEmpty().forEach { child ->
            val name = child.name
            val leftover = name.endsWith(".tmp") || name.endsWith(".old") ||
                name.endsWith(".part")
            if (leftover || (child.isDirectory && name !in known)) {
                val gone = runCatching {
                    deleteWithoutFollowingSymlinks(child)
                    !child.exists() &&
                        !(java.io.File(child.absoluteFile.parentFile?.canonicalFile, child.name).path != child.canonicalPath)
                }.getOrDefault(false)
                if (gone) removed += name
            }
        }
        return removed
    }

    fun getSelectedModelId(): String? = prefs.getString(KEY_SELECTED_MODEL)

    fun setSelectedModelId(id: String?) {
        prefs.putString(KEY_SELECTED_MODEL, id)
    }

    fun getSelectedModelId(language: AsrLanguage): String? =
        prefs.getString(selectedModelKey(language)) ?: getSelectedModelId()

    fun setSelectedModelId(language: AsrLanguage, id: String) {
        prefs.putString(selectedModelKey(language), id)
    }

    fun isRefinementEnabled(language: AsrLanguage): Boolean =
        prefs.getBoolean(refinementKey(language), false)

    fun setRefinementEnabled(language: AsrLanguage, enabled: Boolean) {
        prefs.putBoolean(refinementKey(language), enabled)
    }

    /**
     * 卸载编目模型：删整个模型目录，同时清掉损坏标记。legacy 目录不在此列（它是既有
     * 单模型下载流的安装目标，由原下载流重下覆盖，不单独卸载）。
     */
    fun uninstall(id: String): Boolean {
        val dir = modelDirFor(id)
        if (!dir.exists() && !(java.io.File(dir.absoluteFile.parentFile?.canonicalFile, dir.name).path != dir.canonicalPath)) {
            return false
        }
        return runCatching {
            deleteWithoutFollowingSymlinks(dir)
            !dir.exists() && !(java.io.File(dir.absoluteFile.parentFile?.canonicalFile, dir.name).path != dir.canonicalPath)
        }.getOrDefault(false).also { removed ->
            if (removed) {
                clearCorrupted(id)
                clearVerifiedDownload(id)
            }
        }
    }
}

/**
 * 不跟随符号链接的递归删除：链接本身只删链接、绝不进目标
 * 目录。deleteRecursively 会跟随目录链接，植入的链接能把
 * 清理/卸载变成删模型根之外的文件。
 */
internal fun deleteWithoutFollowingSymlinks(file: File) {
    if ((java.io.File(file.absoluteFile.parentFile?.canonicalFile, file.name).path != file.canonicalPath)) {
        file.delete()
        return
    }
    if (file.isDirectory) {
        file.listFiles()?.forEach { deleteWithoutFollowingSymlinks(it) }
    }
    file.delete()
}
