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

        fun forApp(context: Context): AsrModelStore = AsrModelStore(
            modelRoot = App.modelDir,
            legacyDir = App.speechModelDir,
            prefs = SharedPreferencesAsrPrefs(context, PREFS_NAME),
        )
    }

    fun modelDirFor(id: String): File = File(File(modelRoot, STORE_DIR_NAME), id)

    /** 该编目模型是否已完整下载（按其架构的文件布局判定）。 */
    fun isReady(id: String): Boolean {
        val entry = OfflineAsrModelCatalog.modelById(id) ?: return false
        return CatalogModelFiles.locate(modelDirFor(id), entry.arch) != null
    }

    /** 既有单模型（legacy 目录）是否就绪。 */
    fun isLegacyReady(): Boolean = findSpeechModelFiles(legacyDir) != null

    /** 已完整下载的编目模型 id。 */
    fun installedIds(): List<String> =
        OfflineAsrModelCatalog.MODELS.map { it.id }.filter { isReady(it) }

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
     * 卸载编目模型：删整个模型目录。legacy 目录不在此列（它是既有
     * 单模型下载流的安装目标，由原下载流重下覆盖，不单独卸载）。
     */
    fun uninstall(id: String): Boolean {
        val dir = modelDirFor(id)
        if (!dir.exists()) return false
        return runCatching {
            dir.deleteRecursively()
            !dir.exists()
        }.getOrDefault(false)
    }
}
