// SPDX-License-Identifier: Apache-2.0

package com.jobeen.hime.input.neural

import android.content.Context
import androidx.core.content.edit
import com.jobeen.hime.data.merge.ModelFetch
import com.jobeen.hime.engine.rime.data.DataManager
import com.jobeen.hime.engine.rime.data.userdict.copyToWithLimit
import java.io.File
import java.io.InputStream

/**
 * 长句重排模型包（E07，Hime 原生实现）。
 *
 * 机制参照开源实现的模型包做法（归属见 THIRD_PARTY_NOTICES.md
 * “长句重排”一节），代码与命名均为 Hime 自有；模型文件本身不随
 * 包分发、不进仓库，只走用户自带导入。
 *
 * 模型分两种，按文件头自动分辨：
 * - 自训模型：文件 `nnlm.bin`，头 4 字节为 `WTNN`；
 * - 外部模型：文件 `nnlm_external.bin`，外部长句模型格式
 *   （首字节版本 1 + 小端长度 + 体内 `TFL` 标识）。
 *
 * 存放目录固定为共享数据目录下的 `nnlm/`（与引擎用户数据目录
 * 一致），导入、删除、偏好全部只读写该目录与本对象偏好。
 *
 * 注意：阈值偏好（参照实现里的 cutoff）没有移植——lua 重排与
 * 原生 filter 两处消费方都不读它，加一个无人消费的设置项只会
 * 误导用户；如后续原生打分模块需要，再随模块一起补。
 *
 * 打分运行环境尚未接入：[SCORER_AVAILABLE] 为 false 时，导入的
 * 模型只被保管、不参与打分，候选顺序保持原样；设置页据此诚实
 * 显示“已导入，等待打分模块接入”，不冒充可用。原生打分模块
 * 落地时把该常量翻为 true 并提供 [NeuralRerankOrder.Scorer]
 * 的实现，导入的模型即按重排逻辑生效。
 */
object NeuralRerankModelPack {

    /** 打分运行环境是否已接入（原生打分模块落地时翻为 true）。 */
    const val SCORER_AVAILABLE: Boolean = false

    const val FILE_NAME: String = "nnlm.bin"
    const val EXTERNAL_FILE_NAME: String = "nnlm_external.bin"

    private const val DIR_NAME: String = "nnlm"
    private const val PREFS_NAME: String = "neural_rerank"
    private const val KEY_ENABLED: String = "enabled"
    private const val KEY_MAX_SENTENCES: String = "max_sentences"
    private const val KEY_MIN_CHARS: String = "min_chars"
    private const val KEY_MARGIN: String = "margin"
    private const val KEY_CONTEXT_CHARS: String = "context_chars"
    private const val KEY_MODEL_KIND: String = "model_kind"

    /** 整句候选条数默认值（只在前 N 个候选里挑）。 */
    const val DEFAULT_MAX_SENTENCES: Int = 6

    /** 门槛字数默认值：首条少于 K 个汉字就不重排。 */
    const val DEFAULT_MIN_CHARS: Int = 3

    /** 换位门槛默认值（单位 nats）：领先不到它就不换位。 */
    const val DEFAULT_MARGIN: Int = 8

    /** 读取上文的档位（字）：0 = 不读。 */
    val CONTEXT_CHARS: List<Int> = listOf(0, 8, 16, 24)

    /** 默认读光标前 24 个字。 */
    const val DEFAULT_CONTEXT_CHARS: Int = 24

    /** 模型选择：`auto`（优先自训）/ `wtnn`（只用自训）/ `external`（只用外部）。 */
    val MODEL_KINDS: List<String> = listOf("auto", "wtnn", "external")

    enum class ModelKind { WTNN, EXTERNAL }

    /** 已装模型：种类 + 文件大小（字节），供设置页如实展示。 */
    data class InstalledModel(val kind: ModelKind, val sizeBytes: Long)

    data class Settings(
        val enabled: Boolean = false,
        val maxSentences: Int = DEFAULT_MAX_SENTENCES,
        val minChars: Int = DEFAULT_MIN_CHARS,
        val margin: Int = DEFAULT_MARGIN,
        val contextChars: Int = DEFAULT_CONTEXT_CHARS,
        val modelKind: String = "auto",
    )

    fun coerceMaxSentences(value: Int): Int = value.coerceIn(2, 15)

    fun coerceMinChars(value: Int): Int = value.coerceIn(2, 15)

    fun coerceMargin(value: Int): Int = value.coerceIn(0, 20)

    fun coerceContextChars(value: Int): Int =
        if (value in CONTEXT_CHARS) value else DEFAULT_CONTEXT_CHARS

    fun coerceModelKind(value: String): String =
        if (value in MODEL_KINDS) value else "auto"

    /** 模型目录：共享数据目录下的 `nnlm/`。 */
    fun modelDir(sharedDataDir: File): File = File(sharedDataDir, DIR_NAME)

    fun modelDir(context: Context): File = modelDir(DataManager.sharedDataDir)

    fun wtnnFile(dir: File): File = File(dir, FILE_NAME)

    fun externalFile(dir: File): File = File(dir, EXTERNAL_FILE_NAME)

    fun isInstalled(dir: File): Boolean = wtnnFile(dir).isFile

    fun isExternalInstalled(dir: File): Boolean = externalFile(dir).isFile

    fun anyInstalled(dir: File): Boolean = isInstalled(dir) || isExternalInstalled(dir)

    fun anyInstalled(context: Context): Boolean = anyInstalled(modelDir(context))

    /** 已装模型列表（自训在前），空表即未导入模型。 */
    fun installedModels(dir: File): List<InstalledModel> = buildList {
        wtnnFile(dir).takeIf { it.isFile }?.let { add(InstalledModel(ModelKind.WTNN, it.length())) }
        externalFile(dir).takeIf { it.isFile }?.let { add(InstalledModel(ModelKind.EXTERNAL, it.length())) }
    }

    /**
     * 按文件头分辨模型种类：自训 `WTNN` 魔数，或外部格式
     * （首字节版本 1 + 小端长度 + 体内 `TFL` 标识）。
     */
    fun detectKind(file: File): ModelKind? {
        if (!file.isFile) return null
        if (isWtnnFile(file)) return ModelKind.WTNN
        if (isExternalFile(file)) return ModelKind.EXTERNAL
        return null
    }

    /**
     * 从输入流导入模型：先落临时文件、按文件头分辨种类，再原子
     * 落到对应文件名；无法识别时删临时文件并抛
     * [IllegalArgumentException]，不留半成品。拷贝带上限
     * （[ModelFetch.MAX_MODEL_BYTES]）：超限立即抛错并删临时文件，
     * 不等拷完才发现文件不对——误选超大文件不再把内部存储写满。
     * 临时文件一律唯一名（G4-P3-3）：固定名 import.tmp 下并发导入
     * 互踩同一文件；try/finally 全程兜底删 tmp（含 rename 回退分支
     * 拷盘抛错），任何出口都不留临时文件。
     */
    fun installFromStream(dir: File, stream: InputStream): ModelKind {
        dir.mkdirs()
        val tmp = File(dir, "import-${Thread.currentThread().id}-${System.nanoTime()}.tmp")
        try {
            stream.use { src ->
                tmp.outputStream().use { dst ->
                    src.copyToWithLimit(dst, ModelFetch.MAX_MODEL_BYTES.toLong())
                }
            }
            val kind = detectKind(tmp)
                ?: throw IllegalArgumentException("unrecognized neural rerank model file")
            val dest = when (kind) {
                ModelKind.WTNN -> wtnnFile(dir)
                ModelKind.EXTERNAL -> externalFile(dir)
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
            }
            return kind
        } finally {
            tmp.delete()
        }
    }

    /** 删除已装模型（不存在时返回 true，不报错）。 */
    fun delete(dir: File, kind: ModelKind): Boolean {
        val f = when (kind) {
            ModelKind.WTNN -> wtnnFile(dir)
            ModelKind.EXTERNAL -> externalFile(dir)
        }
        return !f.exists() || f.delete()
    }

    fun loadSettings(context: Context): Settings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return Settings(
            enabled = prefs.getBoolean(KEY_ENABLED, false),
            maxSentences = coerceMaxSentences(prefs.getInt(KEY_MAX_SENTENCES, DEFAULT_MAX_SENTENCES)),
            minChars = coerceMinChars(prefs.getInt(KEY_MIN_CHARS, DEFAULT_MIN_CHARS)),
            margin = coerceMargin(prefs.getInt(KEY_MARGIN, DEFAULT_MARGIN)),
            contextChars = coerceContextChars(prefs.getInt(KEY_CONTEXT_CHARS, DEFAULT_CONTEXT_CHARS)),
            modelKind = coerceModelKind(prefs.getString(KEY_MODEL_KIND, "auto") ?: "auto"),
        )
    }

    fun enabled(context: Context): Boolean = loadSettings(context).enabled

    fun setEnabled(context: Context, value: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_ENABLED, value) }
    }

    fun setMaxSentences(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_MAX_SENTENCES, coerceMaxSentences(value)) }
    }

    fun setMinChars(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_MIN_CHARS, coerceMinChars(value)) }
    }

    fun setMargin(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_MARGIN, coerceMargin(value)) }
    }

    fun setContextChars(context: Context, value: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(KEY_CONTEXT_CHARS, coerceContextChars(value)) }
    }

    fun setModelKind(context: Context, value: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_MODEL_KIND, coerceModelKind(value)) }
    }

    private fun isWtnnFile(file: File): Boolean {
        if (!file.isFile || file.length() < 12) return false
        val head = ByteArray(4)
        file.inputStream().use { it.read(head) }
        return String(head, Charsets.US_ASCII) == "WTNN"
    }

    private fun isExternalFile(file: File): Boolean {
        if (!file.isFile || file.length() < 16) return false
        val head = ByteArray(16)
        file.inputStream().use { it.read(head) }
        if (head[0].toInt() != 1) return false
        val len =
            (head[1].toInt() and 0xFF) or
                ((head[2].toInt() and 0xFF) shl 8) or
                ((head[3].toInt() and 0xFF) shl 16) or
                ((head[4].toInt() and 0xFF) shl 24)
        if (len <= 0 || 5L + len > file.length()) return false
        // 模型体偏移 4 处的标识符 "TFL"
        return String(head, 9, 3, Charsets.US_ASCII) == "TFL"
    }
}
